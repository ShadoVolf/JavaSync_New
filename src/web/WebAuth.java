package web;

import javasync2.OptionsSync;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Авторизация web-интерфейса по таблице пользователей MySQL (по образцу
 * RocketBot / auth_service.py), Java 1.6.
 *
 * Режимы входа (выбирается автоматически):
 *   * MySQL — в Sync.config заданы WebAuthHost/WebAuthDatabase/WebAuthUser
 *     (пароль WebAuthPassword). Логин и пароль проверяются по таблице
 *     пользователей (по умолчанию «пользователи»; если её нет — «users»).
 *     Доступ даётся:
 *       - пользователям с ролью «Администратор»: поле Role таблицы
 *         пользователей содержит id из users_roles_id, у которого
 *         name = «Администратор»;
 *       - пользователям любой другой роли, у которой в users_roles_data
 *         есть включённое право JavaSync_Web (строка name = «JavaSync_Web»
 *         и Status = 1) — роль оператора (только просмотр).
 *   * локальные пользователи — если БД не настроена или недоступна
 *     (нет драйвера/таблиц/колонок): admin/operator, как раньше.
 *
 * Пароли в таблице: открытым текстом, либо hex-хеш (MD5/SHA-1/SHA-256 —
 * 32/40/64 символа). Пустой пароль в БД не даёт войти.
 *
 * Ограничение перебора: не более 8 попыток входа в минуту с одного IP
 * (как в RocketBot).
 *
 * JDBC-драйвер com.mysql.jdbc.Driver ищется сначала в classpath, затем в
 * каталоге lib/MySQL рядом с программой (достаточно положить туда
 * mysql-connector-java-5.1.x.jar). Без драйвера — локальный режим.
 *
 * @author dima
 */
public class WebAuth {

    // ------------------------------------------------------------- настройки
    public static final String CFG_ENABLED = "WebAuthEnabled";
    public static final String CFG_HOST = "WebAuthHost";
    public static final String CFG_PORT = "WebAuthPort";
    public static final String CFG_DATABASE = "WebAuthDatabase";
    public static final String CFG_USER = "WebAuthUser";
    public static final String CFG_PASSWORD = "WebAuthPassword";
    public static final String CFG_USERS_TABLE = "WebAuthUsersTable";
    public static final String CFG_ROLES_TABLE = "WebAuthRolesTable";
    public static final String CFG_ROLES_DATA_TABLE = "WebAuthRolesDataTable";
    public static final String CFG_ADMIN_ROLE = "WebAuthAdminRole";
    public static final String CFG_FEATURE = "WebAuthFeature";

    /** Общий хост MySQL из Sync.config (как в шаблоне): если WebAuthHost не
     *  задан, авторизация берёт его же — отдельная настройка не нужна. */
    public static final String FALLBACK_HOST = "MySql_Server_Main";
    public static final String FALLBACK_PORT = "MySql_Server_Main_Port";

    /** Авторизация ЧЕРЕЗ СЕРВЕР приложений: клиент присылает логин/пароль
     *  сервлету WebAuthCheck (/Main/WebAuthCheck), все таблицы читает сервер.
     *  При недоступности сервера — откат к прямой MySQL, затем локальным. */
    public static final String CFG_VIA_SERVER = "WebAuthViaServer";
    public static final String CFG_SERVER_HOST = "WebAuthServerHost";
    public static final String CFG_SERVER_PORT = "WebAuthServerPort";
    public static final String CFG_SERVER_PATH = "WebAuthServerPath";
    /** Хост/порт сервера по умолчанию — общий сервер приложений из Sync.config. */
    public static final String FALLBACK_SERVER_HOST = "Application_Server_Main";
    public static final String FALLBACK_SERVER_PORT = "Application_Server_Main_Port";
    public static final String DEFAULT_SERVER_PATH = "/Main/WebAuthCheck";

    /** Значения по умолчанию (как в RocketBot). */
    public static final String DEFAULT_USERS_TABLE = "пользователи";
    public static final String DEFAULT_USERS_TABLE_2 = "users";
    public static final String DEFAULT_ROLES_TABLE = "users_roles_id";
    public static final String DEFAULT_ROLES_DATA_TABLE = "users_roles_data";
    public static final String DEFAULT_ADMIN_ROLE = "Администратор";
    public static final String DEFAULT_FEATURE = "JavaSync_Web";
    public static final int DEFAULT_PORT = 3306;

    /** Не более стольких попыток входа в минуту с одного IP. */
    private static final int MAX_ATTEMPTS_PER_MINUTE = 8;

    /** Кандидаты колонок таблицы пользователей (как в RocketBot). */
    static final String[] LOGIN_CANDIDATES = {"login", "логин", "username", "user", "name", "имя", "email", "почта"};
    static final String[] PASSWORD_CANDIDATES = {"password", "пароль", "pass", "passwd", "pwd"};
    static final String[] ROLE_CANDIDATES = {"Role", "роль", "role", "role_id", "id_role", "users_roles_id"};

    /** Таймауты MySQL (мс): не подвешивать страницу входа при недоступной БД. */
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int SOCKET_TIMEOUT_MS = 10000;

    /** После неудачного обращения к БД не пробуем снова столько мс. */
    private static final long DB_RETRY_MS = 60000;

    /**--------------------------------------------------------------- результат */
    public static class AuthResult {

        public final boolean ok;
        /** true — роль «Администратор» (или локальный admin). */
        public final boolean admin;
        /** "db" | "local" — как проверяли пароль. */
        public final String mode;
        /** Имя роли (для отображения). */
        public final String role;
        /** Причина отказа (для страницы входа). */
        public final String error;

        AuthResult(boolean ok, boolean admin, String mode, String role, String error) {
            this.ok = ok;
            this.admin = admin;
            this.mode = mode;
            this.role = role;
            this.error = error;
        }

        static AuthResult deny(String mode, String error) {
            return new AuthResult(false, false, mode, null, error);
        }
    }

    private WebAuth() {
    }

    // ------------------------------------------------------------- точка входа

    /**
     * Проверяет логин/пароль: лимит попыток по IP, затем MySQL, при
     * недоступности БД — локальные пользователи (фолбэк как в RocketBot).
     */
    public static AuthResult login(String user, String pass, String ip) {
        if (user == null || pass == null || pass.length() == 0) {
            WebLog.detail("AUTH", "Отказ ещё до проверки: "
                    + (user == null ? "логин не передан" : "пароль пустой/не передан"));
            return AuthResult.deny("local", "Неверный логин или пароль");
        }
        // нормализация логина: неразрывные пробелы -> обычные, схлопывание
        // последовательных пробелов, обрезка краёв (логин вида «Прокофьев Д.В.»
        // сохраняет внутренний пробел)
        String normUser = normalizeLogin(user);
        if (normUser.length() == 0) {
            WebLog.detail("AUTH", "Отказ ещё до проверки: логин из одних пробелов");
            return AuthResult.deny("local", "Неверный логин или пароль");
        }
        WebLog.detail("AUTH", "Проверка логина: введён " + WebLog.dump(user)
                + " -> нормализован " + WebLog.dump(normUser)
                + " (ключ сравнения " + WebLog.dump(loginKey(normUser)) + ")");
        if (!loginAllowed(ip)) {
            WebLog.detail("AUTH", "Отказ: превышен лимит попыток входа с IP " + ip
                    + " (не более " + MAX_ATTEMPTS_PER_MINUTE + " в минуту)");
            return AuthResult.deny(currentMode(), "Слишком много попыток входа, подождите минуту");
        }
        // --- 1. авторизация ЧЕРЕЗ СЕРВЕР приложений (WebAuthCheck) ---
        if (viaServerEnabled()) {
            AuthResult viaServer = null;
            try {
                viaServer = authViaServer(normUser, pass);
            } catch (Exception ex) {
                WebLog.detail("ERROR", "Проверка через сервер не удалась: " + ex);
            }
            if (viaServer != null) {
                return viaServer;
            }
            WebLog.detail("AUTH", "Проверка через сервер не выполнена — откат к прямой MySQL/локальным");
        } else {
            WebLog.detail("AUTH", "Проверка через сервер выключена (" + CFG_VIA_SERVER + ":0)");
        }
        // --- 2. прямая MySQL ---
        if (dbConfigured()) {
            try {
                WebLog.detail("AUTH", "Проверка по БД: " + dbDescribe());
                AuthResult r = authByDb(normUser, pass);
                if (r != null) {
                    return r;
                }
                // r == null: схема авторизации в БД не готова — фолбэк ниже
            } catch (Exception ex) {
                WebLog.detail("ERROR", "Проверка по БД не удалась: " + ex);
                noteDbFailure(ex);
            }
        } else {
            WebLog.detail("AUTH", "БД авторизации не настроена (" + missingAuthKeys()
                    + ") — проверка по локальным пользователям admin/operator");
        }
        AuthResult local = authLocal(normUser, pass);
        if (!local.ok && !dbConfigured()) {
            // чтобы вместо «неправильный логин» сразу было видно, почему реальный
            // логин не мог пройти: БД авторизации просто не настроена
            return AuthResult.deny("local", local.error
                    + " (" + missingAuthKeys()
                    + " — работают только локальные admin/operator)");
        }
        if (!local.ok && dbConfigured() && dbRecentlyFailed()) {
            // пользователь узнаёт, что БД недоступна и вход шёл по локальным,
            // а не что его «логин неправильный»
            return AuthResult.deny("local", "Неверный логин или пароль; авторизация по БД сейчас"
                    + " недоступна (" + shortDbFailReason() + "), работает локальный вход admin/operator"
                    + " — подробности в консоли программы");
        }
        return local;
    }

    /** Режим, который будет использован следующим входом (для страницы /login). */
    public static String currentMode() {
        if (viaServerEnabled() && serverHost(OptionsSync.getConfig()).length() > 0) {
            return "server";
        }
        return dbConfigured() && dbRecentlyFailed() ? "local" : (dbConfigured() ? "db" : "local");
    }

    /** Человекочитаемое название режима для страницы входа. */
    public static String modeTitle() {
        if (viaServerEnabled() && serverHost(OptionsSync.getConfig()).length() > 0) {
            return "Через сервер приложений (" + serverHost(OptionsSync.getConfig())
                    + ":" + serverPort(OptionsSync.getConfig()) + ")";
        }
        if (dbConfigured()) {
            if (dbRecentlyFailed()) {
                return "Таблица «пользователи» (MySQL сейчас недоступна — локальный вход)";
            }
            return "Таблица «пользователи» MySQL";
        }
        return "Локальные пользователи";
    }

    /** Имя права для входа операторов (настраивается WebAuthFeature). */
    public static String featureName() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf != null && conf.get(CFG_FEATURE) != null) {
            String v = String.valueOf(conf.get(CFG_FEATURE)).trim();
            if (v.length() > 0) {
                return v;
            }
        }
        return DEFAULT_FEATURE;
    }

    /**
     * Что именно не настроено для авторизации по БД — для честного сообщения
     * в консоли и на странице входа. Пустая строка — всё на месте (dbConfigured()).
     */
    static String missingAuthKeys() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return "Sync.config не загружен (конфигурация пуста)";
        }
        String enabled = str(conf.get(CFG_ENABLED), "1").trim();
        if ("0".equals(enabled)) {
            return CFG_ENABLED + ":0 — авторизация по БД выключена";
        }
        StringBuffer miss = new StringBuffer();
        if (authHost(conf).length() == 0) {
            miss.append(CFG_HOST).append(", ");
        }
        if (str(conf.get(CFG_DATABASE), "").trim().length() == 0) {
            miss.append(CFG_DATABASE).append(", ");
        }
        if (str(conf.get(CFG_USER), "").trim().length() == 0) {
            miss.append(CFG_USER).append(", ");
        }
        if (miss.length() == 0) {
            return "";
        }
        return "в Sync.config нет ключей "
                + miss.substring(0, miss.length() - 2);
    }

    /** Настроена ли БД авторизации в Sync.config. */
    public static boolean dbConfigured() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return false;
        }
        String enabled = str(conf.get(CFG_ENABLED), "1").trim();
        if ("0".equals(enabled)) {
            return false;
        }
        String host = authHost(conf);
        String db = str(conf.get(CFG_DATABASE), "").trim();
        String user = str(conf.get(CFG_USER), "").trim();
        return host.length() > 0 && db.length() > 0 && user.length() > 0;
    }

    // -------------------------------------- авторизация через сервер приложений

    /**
     * Включена ли авторизация через сервер приложений (WebAuthViaServer,
     * по умолчанию 1). Без конфига — выключена (сервер не описан).
     */
    static boolean viaServerEnabled() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return false;
        }
        return !"0".equals(str(conf.get(CFG_VIA_SERVER), "1").trim());
    }

    /**
     * Хост сервера авторизации: WebAuthServerHost, при отсутствии — активный
     * сервер приложений клиента (OptionsSync.getServer()), при отсутствии —
     * общий Application_Server_Main из Sync.config.
     */
    static String serverHost(LinkedHashMap conf) {
        if (conf != null) {
            String h = str(conf.get(CFG_SERVER_HOST), "").trim();
            if (h.length() > 0) {
                return h;
            }
        }
        HashMap srv = OptionsSync.getServer();
        if (srv != null && srv.get("IP") != null) {
            String h = String.valueOf(srv.get("IP")).trim();
            if (h.length() > 0) {
                return h;
            }
        }
        if (conf != null) {
            String h = str(conf.get(FALLBACK_SERVER_HOST), "").trim();
            if (h.length() > 0) {
                return h;
            }
        }
        return "";
    }

    /** Порт сервера авторизации: WebAuthServerPort, активный сервер,
     *  Application_Server_Main_Port, по умолчанию 8080. */
    static int serverPort(LinkedHashMap conf) {
        String p = null;
        if (conf != null) {
            p = str(conf.get(CFG_SERVER_PORT), "").trim();
        }
        if (p == null || p.length() == 0 || !p.matches("[0-9]+")) {
            HashMap srv = OptionsSync.getServer();
            p = srv != null && srv.get("Port") != null ? String.valueOf(srv.get("Port")).trim() : "";
        }
        if (p == null || p.length() == 0 || !p.matches("[0-9]+")) {
            if (conf != null) {
                p = str(conf.get(FALLBACK_SERVER_PORT), "").trim();
            }
        }
        if (p != null && p.matches("[0-9]+")) {
            return Integer.parseInt(p);
        }
        return 8080;
    }

    /** Путь сервлета проверки (WebAuthServerPath, по умолчанию /Main/WebAuthCheck). */
    static String serverPath(LinkedHashMap conf) {
        if (conf != null) {
            String p = str(conf.get(CFG_SERVER_PATH), "").trim();
            if (p.length() > 0) {
                return p.startsWith("/") ? p : "/" + p;
            }
        }
        return DEFAULT_SERVER_PATH;
    }

    /** Человекочитаемое описание сервера авторизации для лога. */
    static String serverDescribe() {
        LinkedHashMap conf = OptionsSync.getConfig();
        return "http://" + serverHost(conf) + ":" + serverPort(conf)
                + serverPath(conf);
    }

    /**
     * Авторизация через сервер приложений: POST user/password/serial на
     * WebAuthCheck, ответ «ключ=значение&…» -> AuthResult. null — транспортная
     * ошибка или result=error (тогда вход продолжается по прямой MySQL/локальным).
     */
    static AuthResult authViaServer(String normUser, String pass) {
        LinkedHashMap conf = OptionsSync.getConfig();
        String host = serverHost(conf);
        if (host.length() == 0) {
            WebLog.detail("AUTH", "Сервер авторизации не задан (" + CFG_SERVER_HOST + "/"
                    + FALLBACK_SERVER_HOST + ") — проверка через сервер пропущена");
            return null;
        }
        int port = serverPort(conf);
        String path = serverPath(conf);
        String serial = WebServer.STATUS.serial == null ? "" : WebServer.STATUS.serial;
        WebLog.detail("AUTH", "Проверка через сервер: http://" + host + ":" + port + path
                + ", логин=" + WebLog.dump(normUser) + ", пароль: символов " + pass.length());
        HttpURLConnection con = null;
        try {
            URL url = new URL("http", host, port, path);
            con = (HttpURLConnection) url.openConnection();
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setDoInput(true);
            con.setUseCaches(false);
            con.setConnectTimeout(CONNECT_TIMEOUT_MS);
            con.setReadTimeout(SOCKET_TIMEOUT_MS);
            StringBuffer body = new StringBuffer();
            body.append("user=").append(URLEncoder.encode(normUser, "UTF-8"));
            body.append("&password=").append(URLEncoder.encode(pass, "UTF-8"));
            if (serial.length() > 0) {
                body.append("&serial=").append(URLEncoder.encode(serial, "UTF-8"));
            }
            con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            OutputStream os = con.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = con.getResponseCode();
            WebLog.detail("AUTH", "Ответ сервера: HTTP " + code);
            if (code != 200) {
                return null;
            }
            InputStream is = con.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = is.read(b)) > 0) {
                buf.write(b, 0, n);
            }
            is.close();
            String resp = new String(buf.toByteArray(), "UTF-8");
            WebLog.detail("AUTH", "Ответ WebAuthCheck: " + WebLog.dump(resp));
            Map<String, String> m = WebServer.parseForm(resp);
            String result = m.get("result");
            if ("ok".equals(result)) {
                boolean admin = "1".equals(m.get("admin"));
                String role = m.get("role");
                WebLog.detail("AUTH", "Сервер подтвердил вход: роль «"
                        + (role == null ? "" : role) + "», admin=" + (admin ? "1" : "0"));
                return new AuthResult(true, admin, "server", role == null ? "" : role, null);
            }
            if ("deny".equals(result)) {
                String reason = m.get("reason");
                WebLog.detail("AUTH", "Сервер отклонил вход: " + reason);
                return AuthResult.deny("server", reason == null || reason.length() == 0
                        ? "Неверный логин или пароль" : reason);
            }
            WebLog.detail("AUTH", "Сервер вернул result=" + WebLog.dump(result)
                    + " — откат к проверке по прямой MySQL/локальным");
            return null;
        } catch (Exception ex) {
            WebLog.detail("ERROR", "Сервер авторизации недоступен (" + host + ":" + port
                    + "): " + ex);
            return null;
        } finally {
            if (con != null) {
                con.disconnect();
            }
        }
    }

    // ------------------------------------------------- хост БД авторизации

    /**
     * Хост MySQL авторизации: WebAuthHost, при отсутствии — общий
     * MySql_Server_Main из Sync.config (тот же сервер MySQL, что и у других
     * программ: RocketBot и т.д.). Пустая строка — не задан.
     */
    static String authHost(LinkedHashMap conf) {
        String h = conf == null ? "" : str(conf.get(CFG_HOST), "").trim();
        if (h.length() > 0) {
            return h;
        }
        return conf == null ? "" : str(conf.get(FALLBACK_HOST), "").trim();
    }

    /** Порт MySQL авторизации: WebAuthPort, при отсутствии — MySql_Server_Main_Port, иначе 3306. */
    static int authPort(LinkedHashMap conf) {
        String p = conf == null ? "" : str(conf.get(CFG_PORT), "").trim();
        if (p.length() > 0) {
            int v = parse(p, -1);
            if (v > 0) {
                return v;
            }
        }
        String fp = conf == null ? "" : str(conf.get(FALLBACK_PORT), "").trim();
        return parse(fp, DEFAULT_PORT);
    }

    /** Откуда взят хост БД (для консольного лога): "WebAuthHost" | "MySql_Server_Main" | "не задан". */
    static String authHostSource(LinkedHashMap conf) {
        if (conf == null) {
            return "не задан";
        }
        String h = str(conf.get(CFG_HOST), "").trim();
        if (h.length() > 0) {
            return CFG_HOST;
        }
        return str(conf.get(FALLBACK_HOST), "").trim().length() > 0 ? FALLBACK_HOST : "не задан";
    }

    /** Краткое описание проверки по БД для консольного лога. */
    private static String dbDescribe() {
        LinkedHashMap conf = OptionsSync.getConfig();
        return authHost(conf) + ":" + authPort(conf) + "/" + str(conf.get(CFG_DATABASE), "").trim()
                + ", пользователь БД: " + str(conf.get(CFG_USER), "").trim()
                + ", хост из " + authHostSource(conf);
    }

    // ------------------------------------------------------------- лимит попыток

    /** ip -> список времен попыток (мс). */
    private static final Map ATTEMPTS = new HashMap();

    /** Не более MAX_ATTEMPTS_PER_MINUTE попыток за минуту с одного IP. */
    static synchronized boolean loginAllowed(String ip) {
        long now = System.currentTimeMillis();
        String key = ip == null ? "unknown" : ip;
        List list = (List) ATTEMPTS.get(key);
        if (list == null) {
            list = new ArrayList();
            ATTEMPTS.put(key, list);
        }
        // чистим устаревшие
        for (Iterator it = list.iterator(); it.hasNext();) {
            Long t = (Long) it.next();
            if (now - t.longValue() >= 60000L) {
                it.remove();
            }
        }
        if (ATTEMPTS.size() > 1000) {
            ATTEMPTS.clear(); // защита от роста карты
        }
        if (list.size() >= MAX_ATTEMPTS_PER_MINUTE) {
            return false;
        }
        list.add(Long.valueOf(now));
        return true;
    }

    // ------------------------------------------------------------- локальные

    /** Локальные пользователи (фолбэк при недоступности БД, как раньше). */
    private static final String[][] LOCAL_USERS = {
        {"admin", "admin", "1"}, // логин, пароль, is_admin
        {"operator", "operator", "0"}
    };

    private static AuthResult authLocal(String user, String pass) {
        for (int i = 0; i < LOCAL_USERS.length; i++) {
            if (LOCAL_USERS[i][0].equals(user) && LOCAL_USERS[i][1].equals(pass)) {
                boolean adm = "1".equals(LOCAL_USERS[i][2]);
                WebLog.detail("AUTH", "Локальный вход выполнен: " + LOCAL_USERS[i][0]);
                return new AuthResult(true, adm, "local",
                        adm ? "Локальный администратор" : "Локальный оператор", null);
            }
        }
        WebLog.detail("AUTH", "Локальный вход не подошёл: логин " + WebLog.dump(user)
                + " не является локальным (admin/operator)");
        return AuthResult.deny("local", "Неверный логин или пароль");
    }

    // ------------------------------------------------------------- MySQL

    /** Время последней неудачи БД (0 — БД в порядке). */
    private static volatile long dbFailUntil = 0;
    private static volatile String dbFailReason = "";

    private static boolean dbRecentlyFailed() {
        return System.currentTimeMillis() < dbFailUntil;
    }

    private static void noteDbFailure(Throwable ex) {
        dbFailUntil = System.currentTimeMillis() + DB_RETRY_MS;
        dbFailReason = String.valueOf(ex);
        WebLog.detail("ERROR", "WebAuth: MySQL недоступна (" + ex.getClass().getSimpleName()
                + ") — вход по локальным пользователям");
        WebServer.STATUS.log("SERVER", "WebAuth: MySQL недоступна (" + ex.getClass().getSimpleName()
                + ") — вход по локальным пользователям");
    }

    /** Короткая причина недоступности БД (для страницы входа). */
    private static String shortDbFailReason() {
        String r = dbFailReason == null ? "" : dbFailReason;
        int p = r.indexOf(": ");
        if (p > 0) {
            r = r.substring(p + 2);
        }
        return r.length() > 120 ? r.substring(0, 120) + "…" : r;
    }

    static String dbFailReason() {
        return dbFailReason;
    }

    /**
     * Проверка логина/пароля по таблице пользователей.
     *
     * @return результат; null — схема БД не готова (AuthUnavailable)
     */
    private static AuthResult authByDb(String user, String pass) throws Exception {
        DriverHandle h = mysqlDriver();
        if (h == null) {
            throw new IllegalStateException("JDBC-драйвер com.mysql.jdbc.Driver не найден "
                    + "(classpath или lib/MySQL/mysql-connector-java-*.jar)");
        }
        LinkedHashMap conf = OptionsSync.getConfig();
        String host = authHost(conf);
        int port = authPort(conf);
        String database = str(conf.get(CFG_DATABASE), "").trim();
        String dbUser = str(conf.get(CFG_USER), "").trim();
        String dbPass = str(conf.get(CFG_PASSWORD), "");
        String usersTable = str(conf.get(CFG_USERS_TABLE), DEFAULT_USERS_TABLE).trim();
        String rolesTable = str(conf.get(CFG_ROLES_TABLE), DEFAULT_ROLES_TABLE).trim();
        String rolesDataTable = str(conf.get(CFG_ROLES_DATA_TABLE), DEFAULT_ROLES_DATA_TABLE).trim();
        String adminRole = str(conf.get(CFG_ADMIN_ROLE), DEFAULT_ADMIN_ROLE).trim();
        String feature = str(conf.get(CFG_FEATURE), DEFAULT_FEATURE).trim();

        Connection con = null;
        try {
            String url = "jdbc:mysql://" + host + ":" + port + "/" + database
                    + "?useUnicode=true&characterEncoding=UTF-8&connectTimeout="
                    + CONNECT_TIMEOUT_MS + "&socketTimeout=" + SOCKET_TIMEOUT_MS;
            WebLog.detail("AUTH", "Подключение к MySQL: " + url + ", пользователь БД: " + dbUser);
            con = h.connect(url, dbUser, dbPass);
            WebLog.detail("AUTH", "Подключение к MySQL открыто");

            // таблица пользователей: заданная, иначе users
            List columns = tableColumns(con, usersTable);
            if (columns.isEmpty() && !DEFAULT_USERS_TABLE_2.equalsIgnoreCase(usersTable)) {
                WebLog.detail("AUTH", "Таблица «" + usersTable + "» не найдена — пробуем «"
                        + DEFAULT_USERS_TABLE_2 + "»");
                usersTable = DEFAULT_USERS_TABLE_2;
                columns = tableColumns(con, usersTable);
            }
            if (columns.isEmpty()) {
                throw new IllegalStateException("Таблица пользователей «" + usersTable + "» не найдена");
            }
            String loginCol = pickColumn(columns, LOGIN_CANDIDATES);
            String passwordCol = pickColumn(columns, PASSWORD_CANDIDATES);
            String roleCol = pickColumn(columns, ROLE_CANDIDATES);
            WebLog.detail("AUTH", "Таблица «" + usersTable + "»: колонки " + columns
                    + " -> логин: " + loginCol + ", пароль: " + passwordCol + ", роль: " + roleCol);
            if (loginCol == null || passwordCol == null) {
                throw new IllegalStateException("В таблице «" + usersTable
                        + "» не найдены колонки логина/пароля");
            }

            // строка пользователя: сначала точное совпадение (использует индекс),
            // затем сравнение без учёта пробелов/неразрывных пробелов/регистра —
            // логин может быть вида «Прокофьев Д.В.», а в БД пробелы могут
            // отличаться (НБП из Word, двойные пробелы, «Д. В.» вместо «Д.В.»)
            List all = null;
            WebLog.detail("AUTH", "SQL: SELECT «" + loginCol + "», «" + passwordCol + "», «"
                    + (roleCol == null ? "—" : roleCol) + "» FROM «" + usersTable
                    + "» WHERE «" + loginCol + "» = " + WebLog.dump(user) + " LIMIT 1");
            Map row = queryUserExact(con, usersTable, loginCol, passwordCol, roleCol, user);
            String matchNote = "точное совпадение";
            if (row == null) {
                WebLog.detail("AUTH", "Точного совпадения нет — полный обход таблицы и"
                        + " сравнение без пробелов/регистра");
                all = queryUsersAll(con, usersTable, loginCol, passwordCol, roleCol);
                row = matchUserWithoutSpaces(all, user);
                matchNote = "совпадение без учёта пробелов";
            }
            if (row == null) {
                WebLog.detail("AUTH", "Совпадений нет ни точно, ни без пробелов");
                WebServer.STATUS.log("SERVER", "WebAuth: пользователь «" + user
                        + "» не найден в таблице «" + usersTable + "» (" + describeLogins(all) + ")");
                return AuthResult.deny("db", "Неверный логин или пароль");
            }
            WebLog.detail("AUTH", "Пользователь найден (" + matchNote + "), проверка пароля"
                    + " (хранится: " + storedType(str(row.get("__password__"), null))
                    + ", введено символов: " + pass.length() + ")");
            if (!verifyPassword(str(row.get("__password__"), null), pass)) {
                WebLog.detail("AUTH", "Пароль не совпал (" + matchNote + ")");
                WebServer.STATUS.log("SERVER", "WebAuth: пользователь «" + user
                        + "» найден (" + matchNote + "), но пароль не совпал");
                return AuthResult.deny("db", "Неверный логин или пароль");
            }
            WebLog.detail("AUTH", "Пароль совпал");
            Object roleId = row.get("__role__");
            if (roleId == null || String.valueOf(roleId).trim().length() == 0) {
                // без роли нет ни «Администратора», ни права JavaSync_Web
                WebLog.detail("AUTH", "Отказ: роль не задана");
                WebServer.STATUS.log("SERVER", "WebAuth: вход «" + user + "»: пароль верный, но роль не задана "
                        + (roleCol == null ? "(в таблице нет колонки роли)" : "(поле «" + roleCol + "» пусто)"));
                return AuthResult.deny("db", roleCol == null
                        ? "Недостаточно прав: в таблице «" + usersTable + "» нет колонки роли"
                        : "Недостаточно прав: у пользователя «" + user + "» не заполнена роль");
            }
            WebLog.detail("AUTH", "Роль пользователя: " + roleId);

            // имя роли из справочника
            String roleName = resolveRoleName(con, rolesTable, roleId);
            WebLog.detail("AUTH", "Имя роли (" + rolesTable + "): "
                    + (roleName == null ? "не найдено в справочнике" : "«" + roleName + "»"));
            if (roleName != null && roleName.equalsIgnoreCase(adminRole)) {
                WebLog.detail("AUTH", "Роль «" + roleName + "» = роль администратора — доступ полный");
                return new AuthResult(true, true, "db", roleName, null);
            }
            // право JavaSync_Web у роли оператора
            boolean feat = roleHasFeature(con, rolesDataTable, roleId, feature);
            WebLog.detail("AUTH", "Право " + feature + " в «" + rolesDataTable + "» (Status=1): "
                    + (feat ? "есть" : "нет"));
            if (feat) {
                return new AuthResult(true, false, "db",
                        roleName != null ? roleName : String.valueOf(roleId), null);
            }
            return AuthResult.deny("db", "Недостаточно прав: нужна роль «" + adminRole
                    + "» или право " + feature + " (Status=1)");
        } finally {
            closeQuietly(con);
        }
    }

    /** Тип хранимого пароля для лога (значение не логируется). */
    static String storedType(String stored) {
        if (stored == null) {
            return "NULL";
        }
        String s = stored.trim();
        if (s.length() == 0) {
            return "пусто";
        }
        String h = s.toLowerCase();
        if (h.length() == 32 && isHex(h)) {
            return "hex MD5";
        }
        if (h.length() == 40 && isHex(h)) {
            return "hex SHA-1";
        }
        if (h.length() == 64 && isHex(h)) {
            return "hex SHA-256";
        }
        return "открытым текстом (" + s.length() + " символов)";
    }

    /** Колонки таблицы в текущей схеме (пустой список = таблицы нет). */
    private static List tableColumns(Connection con, String table) throws Exception {
        List out = new ArrayList();
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = con.prepareStatement("SELECT COLUMN_NAME FROM information_schema.COLUMNS "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?");
            ps.setString(1, table);
            rs = ps.executeQuery();
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        } finally {
            closeQuietly(rs);
            closeQuietly(ps);
        }
        return out;
    }

    /** Колонка по списку синонимов (регистр не важен), иначе null. */
    static String pickColumn(List columns, String[] candidates) {
        Map lower = new LinkedHashMap();
        for (Iterator it = columns.iterator(); it.hasNext();) {
            String c = String.valueOf(it.next());
            lower.put(c.toLowerCase(), c);
        }
        for (int i = 0; i < candidates.length; i++) {
            Object got = lower.get(candidates[i].toLowerCase());
            if (got != null) {
                return String.valueOf(got);
            }
        }
        return null;
    }

    /** SELECT логина/пароля/роли по точному совпадению (LIMIT 1, использует индекс). */
    private static Map queryUserExact(Connection con, String table, String loginCol,
            String passwordCol, String roleCol, String login) throws Exception {
        Map row = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            String roleExpr = roleCol == null ? "NULL" : "`" + roleCol + "`";
            ps = con.prepareStatement("SELECT `" + loginCol + "`, `" + passwordCol + "`, "
                    + roleExpr + " FROM `" + table + "` WHERE `" + loginCol + "` = ? LIMIT 1");
            ps.setString(1, login);
            rs = ps.executeQuery();
            if (rs.next()) {
                row = new HashMap();
                row.put("__password__", rs.getString(2));
                Object role = null;
                if (roleCol != null) {
                    try {
                        role = rs.getObject(3);
                    } catch (Exception ignore) {
                        role = rs.getString(3);
                    }
                }
                row.put("__role__", role);
            }
        } finally {
            closeQuietly(rs);
            closeQuietly(ps);
        }
        return row;
    }

    /**
     * SELECT всех пользователей (логин/пароль/роль) для сравнения без учёта
     * пробелов — таблица пользователей небольшая, полный обход дешёв.
     */
    private static List queryUsersAll(Connection con, String table, String loginCol,
            String passwordCol, String roleCol) throws Exception {
        List out = new ArrayList();
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            String roleExpr = roleCol == null ? "NULL" : "`" + roleCol + "`";
            ps = con.prepareStatement("SELECT `" + loginCol + "`, `" + passwordCol + "`, "
                    + roleExpr + " FROM `" + table + "`");
            rs = ps.executeQuery();
            while (rs.next()) {
                Map row = new HashMap();
                row.put("__login__", rs.getString(1));
                row.put("__password__", rs.getString(2));
                Object role = null;
                if (roleCol != null) {
                    try {
                        role = rs.getObject(3);
                    } catch (Exception ignore) {
                        role = rs.getString(3);
                    }
                }
                row.put("__role__", role);
                out.add(row);
            }
        } finally {
            closeQuietly(rs);
            closeQuietly(ps);
        }
        return out;
    }

    /** Поиск строки пользователя сравнением без пробелов/неразрывных пробелов/регистра. */
    static Map matchUserWithoutSpaces(List rows, String login) {
        String key = loginKey(login);
        if (key.length() == 0 || rows == null) {
            return null;
        }
        for (Iterator it = rows.iterator(); it.hasNext();) {
            Map r = (Map) it.next();
            Object l = r.get("__login__");
            if (l != null && loginKey(String.valueOf(l)).equals(key)) {
                return r;
            }
        }
        return null;
    }

    /** Перечисление логинов из БД для диагностики в журнале (до 5 значений). */
    private static String describeLogins(List rows) {
        if (rows == null) {
            return "";
        }
        StringBuffer b = new StringBuffer("всего строк: ").append(rows.size());
        int n = 0;
        for (Iterator it = rows.iterator(); it.hasNext() && n < 5;) {
            Map r = (Map) it.next();
            String l = normalizeLogin(str(r.get("__login__"), null));
            if (l.length() > 0) {
                b.append(n == 0 ? "; есть логины: «" : "», «").append(l);
                n++;
            }
        }
        if (n > 0) {
            b.append("»");
        }
        return b.toString();
    }

    // ------------------------------------------------- нормализация логинов

    /** Пробелы, учитываемые при сравнении логинов: обычный, неразрывный,
     *  узкий неразрывный, идеографический, табуляция и переводы строк. */
    private static boolean isSpaceLike(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n'
                || c == '\u00A0' || c == '\u202F' || c == '\u3000';
    }

    /**
     * Нормализация введённого логина: неразрывные пробелы заменяются на
     * обычные, последовательности пробелов схлопываются в одну, края
     * обрезаются. Внутренний пробел логина «Прокофьев Д.В.» сохраняется.
     */
    static String normalizeLogin(String s) {
        if (s == null) {
            return "";
        }
        StringBuffer b = new StringBuffer();
        boolean prevSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isSpaceLike(c)) {
                prevSpace = true;
            } else {
                if (prevSpace && b.length() > 0) {
                    b.append(' ');
                }
                b.append(c);
                prevSpace = false;
            }
        }
        return b.toString();
    }

    /** Ключ сравнения логинов: без пробелов любого вида, в нижнем регистре —
     *  «Прокофьев Д.В.», «Прокофьев Д. В.» и «Прокофьев[НБП]Д.В.» дают один ключ. */
    static String loginKey(String s) {
        if (s == null) {
            return "";
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!isSpaceLike(c)) {
                b.append(Character.toLowerCase(c));
            }
        }
        return b.toString();
    }

    /** Имя роли из users_roles_id по id (null, если справочника нет). */
    private static String resolveRoleName(Connection con, String rolesTable, Object roleId) {
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            List columns = tableColumns(con, rolesTable);
            if (columns.isEmpty()) {
                return null;
            }
            String idCol = pickColumn(columns, new String[]{"id"});
            String nameCol = pickColumn(columns, new String[]{"name", "название", "имя"});
            if (idCol == null || nameCol == null) {
                return null;
            }
            ps = con.prepareStatement("SELECT `" + nameCol + "` FROM `" + rolesTable
                    + "` WHERE `" + idCol + "` = ? LIMIT 1");
            ps.setObject(1, roleId);
            rs = ps.executeQuery();
            if (rs.next()) {
                String name = rs.getString(1);
                if (name != null) {
                    return name.trim();
                }
            }
        } catch (Exception ex) {
            WebServer.STATUS.log("SERVER", "WebAuth: не удалось получить имя роли (" + ex + ")");
        } finally {
            closeQuietly(rs);
            closeQuietly(ps);
        }
        return null;
    }

    /** users_roles_data: есть строка name=feature и Status=1 у роли? */
    private static boolean roleHasFeature(Connection con, String rolesDataTable, Object roleId, String feature) {
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            List columns = tableColumns(con, rolesDataTable);
            if (columns.isEmpty()) {
                return false;
            }
            String roleCol = pickColumn(columns, new String[]{"Role", "role", "roles", "role_id", "id_role", "users_roles_id"});
            String nameCol = pickColumn(columns, new String[]{"name"});
            String statusCol = pickColumn(columns, new String[]{"Status", "status"});
            if (roleCol == null || nameCol == null || statusCol == null) {
                WebServer.STATUS.log("SERVER", "WebAuth: в «" + rolesDataTable
                        + "» не найдены колонки роли/имени/статуса — право " + feature + " не проверяется");
                return false;
            }
            ps = con.prepareStatement("SELECT 1 FROM `" + rolesDataTable + "` WHERE `"
                    + roleCol + "` = ? AND `" + nameCol + "` = ? AND `" + statusCol + "` IN (1, '1') LIMIT 1");
            ps.setObject(1, roleId);
            ps.setString(2, feature);
            rs = ps.executeQuery();
            return rs.next();
        } catch (Exception ex) {
            WebServer.STATUS.log("SERVER", "WebAuth: не удалось проверить право " + feature + " (" + ex + ")");
        } finally {
            closeQuietly(rs);
            closeQuietly(ps);
        }
        return false;
    }

    // ------------------------------------------------------------- пароли

    /**
     * Пароль из БД: открытым текстом либо hex-хеш MD5/SHA-1/SHA-256
     * (32/40/64 символа). Пустой пароль не даёт войти.
     */
    static boolean verifyPassword(String stored, String given) {
        if (stored == null) {
            return false;
        }
        String s = stored.trim();
        if (s.length() == 0) {
            return false;
        }
        // сравнение в UTF-8 явно: платформенный charset (на Windows Cp1251)
        // дал бы разные байты для кириллических паролей
        byte[] givenBytes = bytesUtf8(given);
        if (constantTimeEquals(bytesUtf8(s), givenBytes)) {
            return true;
        }
        String h = s.toLowerCase();
        if ((h.length() == 32 || h.length() == 40 || h.length() == 64) && isHex(h)) {
            String algo = h.length() == 32 ? "MD5" : (h.length() == 40 ? "SHA-1" : "SHA-256");
            String digest = hexDigest(algo, given);
            return digest != null && constantTimeEquals(bytesUtf8(h), bytesUtf8(digest));
        }
        return false;
    }

    /** Байты строки в UTF-8 (UTF-8 есть в любой JVM). */
    private static byte[] bytesUtf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException ex) {
            return s.getBytes();
        }
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String hexDigest(String algo, String value) {
        try {
            MessageDigest md = MessageDigest.getInstance(algo);
            byte[] d = md.digest(value.getBytes("UTF-8"));
            StringBuffer b = new StringBuffer();
            for (int i = 0; i < d.length; i++) {
                String h = Integer.toHexString(d[i] & 0xff);
                if (h.length() == 1) {
                    b.append('0');
                }
                b.append(h);
            }
            return b.toString();
        } catch (Exception ex) {
            return null;
        }
    }

    private static boolean constantTimeEquals(byte[] a, byte[] b) {
        return MessageDigest.isEqual(a, b);
    }

    // ------------------------------------------------------------- драйвер

    /** Обёртка соединения: драйвер может быть загружен своим загрузчиком. */
    private interface DriverHandle {

        Connection connect(String url, String user, String password) throws Exception;
    }

    private static class ClasspathDriver implements DriverHandle {

        public Connection connect(String url, String user, String password) throws Exception {
            return DriverManager.getConnection(url, user, password);
        }
    }

    private static class LoaderDriver implements DriverHandle {

        private final java.sql.Driver driver;
        private final ClassLoader loader; // держим ссылку, чтобы классы не выгрузились

        LoaderDriver(java.sql.Driver driver, ClassLoader loader) {
            this.driver = driver;
            this.loader = loader;
        }

        public Connection connect(String url, String user, String password) throws Exception {
            java.util.Properties props = new java.util.Properties();
            props.setProperty("user", user);
            props.setProperty("password", password);
            return driver.connect(url, props);
        }
    }

    /** Найденный драйвер (кэш). */
    private static volatile DriverHandle DRIVER;
    private static volatile boolean driverSearched = false;

    /** Ищет com.mysql.jdbc.Driver в classpath и в lib/MySQL/*.jar (рядом с
     *  рабочим каталогом и рядом с jar программы). */
    static DriverHandle mysqlDriver() {
        DriverHandle d = DRIVER;
        if (d != null) {
            return d;
        }
        synchronized (WebAuth.class) {
            if (DRIVER != null) {
                return DRIVER;
            }
            if (driverSearched) {
                WebLog.detail("AUTH", "Драйвер MySQL ранее не найден — повторный поиск пропущен");
                return null;
            }
            driverSearched = true;
            // 1) classpath
            try {
                Class c = Class.forName("com.mysql.jdbc.Driver");
                c.newInstance();
                DRIVER = new ClasspathDriver();
                WebLog.detail("AUTH", "Драйвер MySQL найден в classpath");
                return DRIVER;
            } catch (Throwable ignore) {
                // нет в classpath
            }
            // 2) lib/MySQL рядом с рабочим каталогом и рядом с jar программы:
            // Start.bat может запускаться с любым рабочим каталогом
            List dirs = new ArrayList();
            dirs.add(new File("lib/MySQL"));
            File jarBase = jarLocation();
            if (jarBase != null) {
                File base = jarBase.isDirectory() ? jarBase : jarBase.getParentFile();
                if (base != null) {
                    dirs.add(new File(base, "lib/MySQL"));
                    File parent = base.getParentFile();
                    if (parent != null) {
                        dirs.add(new File(parent, "lib/MySQL"));
                    }
                }
            }
            try {
                List urls = new ArrayList();
                for (int i = 0; i < dirs.size(); i++) {
                    File dir = (File) dirs.get(i);
                    File[] jars = dir.isDirectory() ? dir.listFiles() : new File[0];
                    int found = 0;
                    for (int j = 0; j < jars.length; j++) {
                        if (jars[j].isFile() && jars[j].getName().toLowerCase().endsWith(".jar")) {
                            urls.add(jars[j].toURI().toURL());
                            found++;
                        }
                    }
                    WebLog.detail("AUTH", "Поиск драйвера MySQL в " + dir.getAbsolutePath()
                            + ": " + (found > 0 ? found + " jar" : "нет jar"));
                }
                if (!urls.isEmpty()) {
                    URL[] u = (URL[]) urls.toArray(new URL[urls.size()]);
                    URLClassLoader loader = new URLClassLoader(u, WebAuth.class.getClassLoader());
                    Class c = Class.forName("com.mysql.jdbc.Driver", true, loader);
                    java.sql.Driver drv = (java.sql.Driver) c.newInstance();
                    DRIVER = new LoaderDriver(drv, loader);
                    WebLog.detail("AUTH", "Драйвер MySQL загружен из lib/MySQL");
                    return DRIVER;
                }
            } catch (Throwable ex) {
                WebLog.detail("ERROR", "WebAuth: ошибка загрузки драйвера MySQL: " + ex);
                WebServer.STATUS.log("SERVER", "WebAuth: ошибка загрузки драйвера MySQL: " + ex);
            }
            WebLog.detail("AUTH", "Драйвер MySQL не найден нигде — вход по БД невозможен");
            return null;
        }
    }

    /** Каталог/файл, откуда загружен класс WebAuth (каталог классов или jar). */
    private static File jarLocation() {
        try {
            java.net.URI uri = WebAuth.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            return new File(uri);
        } catch (Throwable ignore) {
            return null;
        }
    }

    // ------------------------------------------------------------- утилиты

    private static String str(Object v, String def) {
        if (v == null) {
            return def == null ? "" : def;
        }
        String s = String.valueOf(v);
        return s.length() == 0 ? (def == null ? "" : def) : s;
    }

    private static int parse(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception ex) {
            return def;
        }
    }

    private static void closeQuietly(Object closable) {
        try {
            if (closable instanceof ResultSet) {
                ((ResultSet) closable).close();
            } else if (closable instanceof Statement) {
                ((Statement) closable).close();
            } else if (closable instanceof Connection) {
                ((Connection) closable).close();
            }
        } catch (Exception ignore) {
            // тихо
        }
    }
}
