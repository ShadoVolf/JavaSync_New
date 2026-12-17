package web;

import javasync2.OptionsSync;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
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
        if (user == null || pass == null || user.trim().length() == 0 || pass.length() == 0) {
            return AuthResult.deny("local", "Неверный логин или пароль");
        }
        if (!loginAllowed(ip)) {
            return AuthResult.deny(currentMode(), "Слишком много попыток входа, подождите минуту");
        }
        if (dbConfigured()) {
            try {
                AuthResult r = authByDb(user.trim(), pass);
                if (r != null) {
                    return r;
                }
                // r == null: схема авторизации в БД не готова — фолбэк ниже
            } catch (Exception ex) {
                noteDbFailure(ex);
            }
        }
        return authLocal(user, pass);
    }

    /** Режим, который будет использован следующим входом (для страницы /login). */
    public static String currentMode() {
        return dbConfigured() && dbRecentlyFailed() ? "local" : (dbConfigured() ? "db" : "local");
    }

    /** Человекочитаемое название режима для страницы входа. */
    public static String modeTitle() {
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
        String host = str(conf.get(CFG_HOST), "").trim();
        String db = str(conf.get(CFG_DATABASE), "").trim();
        String user = str(conf.get(CFG_USER), "").trim();
        return host.length() > 0 && db.length() > 0 && user.length() > 0;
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
                return new AuthResult(true, adm, "local",
                        adm ? "Локальный администратор" : "Локальный оператор", null);
            }
        }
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
        WebServer.STATUS.log("SERVER", "WebAuth: MySQL недоступна (" + ex.getClass().getSimpleName()
                + ") — вход по локальным пользователям");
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
        String host = str(conf.get(CFG_HOST), "").trim();
        int port = parse(str(conf.get(CFG_PORT), String.valueOf(DEFAULT_PORT)), DEFAULT_PORT);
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
            con = h.connect(url, dbUser, dbPass);

            // таблица пользователей: заданная, иначе users
            List columns = tableColumns(con, usersTable);
            if (columns.isEmpty() && !DEFAULT_USERS_TABLE_2.equalsIgnoreCase(usersTable)) {
                usersTable = DEFAULT_USERS_TABLE_2;
                columns = tableColumns(con, usersTable);
            }
            if (columns.isEmpty()) {
                throw new IllegalStateException("Таблица пользователей «" + usersTable + "» не найдена");
            }
            String loginCol = pickColumn(columns, LOGIN_CANDIDATES);
            String passwordCol = pickColumn(columns, PASSWORD_CANDIDATES);
            String roleCol = pickColumn(columns, ROLE_CANDIDATES);
            if (loginCol == null || passwordCol == null) {
                throw new IllegalStateException("В таблице «" + usersTable
                        + "» не найдены колонки логина/пароля");
            }

            // строка пользователя
            Map row = queryUser(con, usersTable, loginCol, passwordCol, roleCol, user);
            if (row == null || !verifyPassword(str(row.get("__password__"), null), pass)) {
                return AuthResult.deny("db", "Неверный логин или пароль");
            }
            Object roleId = row.get("__role__");
            if (roleId == null || String.valueOf(roleId).trim().length() == 0) {
                // без роли нет ни «Администратора», ни права JavaSync_Web
                return AuthResult.deny("db", "Неверный логин или пароль");
            }

            // имя роли из справочника
            String roleName = resolveRoleName(con, rolesTable, roleId);
            if (roleName != null && roleName.equalsIgnoreCase(adminRole)) {
                return new AuthResult(true, true, "db", roleName, null);
            }
            // право JavaSync_Web у роли оператора
            if (roleHasFeature(con, rolesDataTable, roleId, feature)) {
                return new AuthResult(true, false, "db",
                        roleName != null ? roleName : String.valueOf(roleId), null);
            }
            return AuthResult.deny("db", "Недостаточно прав: нужна роль «" + adminRole
                    + "» или право " + feature + " (Status=1)");
        } finally {
            closeQuietly(con);
        }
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

    /** SELECT логин/пароль/роль пользователя (LIMIT 1). */
    private static Map queryUser(Connection con, String table, String loginCol,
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
        if (constantTimeEquals(s.getBytes(), given.getBytes())) {
            return true;
        }
        String h = s.toLowerCase();
        if ((h.length() == 32 || h.length() == 40 || h.length() == 64) && isHex(h)) {
            String algo = h.length() == 32 ? "MD5" : (h.length() == 40 ? "SHA-1" : "SHA-256");
            String digest = hexDigest(algo, given);
            return digest != null && constantTimeEquals(h.getBytes(), digest.getBytes());
        }
        return false;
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

    /** Ищет com.mysql.jdbc.Driver в classpath и в lib/MySQL/*.jar. */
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
                return null;
            }
            driverSearched = true;
            // 1) classpath
            try {
                Class c = Class.forName("com.mysql.jdbc.Driver");
                c.newInstance();
                DRIVER = new ClasspathDriver();
                return DRIVER;
            } catch (Throwable ignore) {
                // нет в classpath
            }
            // 2) lib/MySQL/*.jar рядом с рабочим каталогом
            try {
                File dir = new File("lib/MySQL");
                File[] jars = dir.isDirectory()
                        ? dir.listFiles() : new File[0];
                List urls = new ArrayList();
                for (int i = 0; i < jars.length; i++) {
                    if (jars[i].isFile() && jars[i].getName().toLowerCase().endsWith(".jar")) {
                        urls.add(jars[i].toURI().toURL());
                    }
                }
                if (!urls.isEmpty()) {
                    URL[] u = (URL[]) urls.toArray(new URL[urls.size()]);
                    URLClassLoader loader = new URLClassLoader(u, WebAuth.class.getClassLoader());
                    Class c = Class.forName("com.mysql.jdbc.Driver", true, loader);
                    java.sql.Driver drv = (java.sql.Driver) c.newInstance();
                    DRIVER = new LoaderDriver(drv, loader);
                    return DRIVER;
                }
            } catch (Throwable ex) {
                WebServer.STATUS.log("SERVER", "WebAuth: ошибка загрузки драйвера MySQL: " + ex);
            }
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
