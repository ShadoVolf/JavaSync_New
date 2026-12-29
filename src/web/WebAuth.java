package web;

import javasync2.OptionsSync;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Авторизация web-интерфейса JavaSync (Java 1.6).
 *
 * Режимы входа (выбираются автоматически):
 *   * через сервер приложений — клиент присылает логин/пароль сервлету
 *     WebAuthCheck (/Main/WebAuthCheck), все таблицы читает сервер
 *     («пользователи», users_roles_id, users_roles_data). Прямое соединение
 *     с MySQL у клиента больше не выполняется и не настраивается.
 *     Сервер выбирается как в утилите соединения (Connection.TestServers):
 *     сначала первый сервер из Sync.config (Application_Server_Main) —
 *     соединение + запрос списка активных серверов (/Main/ListServers) и
 *     смена активного при необходимости; если первый не сработал — второй
 *     (Application_Server_Reserv) и то же самое. После сбоя обращения к
 *     WebAuthCheck выбор повторяется (текущий сервер -> список -> конфиг).
 *   * локальные пользователи — фолбэк, если сервер приложений не задан,
 *     выключен или недоступен: пара логин/пароль из Sync.config
 *     (WebLocalLogin/WebLocalPassword, по умолчанию admin/admin) плюс
 *     встроенный operator/operator (только просмотр).
 *
 * Ограничение перебора: не более 8 попыток входа в минуту с одного IP.
 *
 * Ключи прежнего прямого подключения к MySQL (WebAuthHost, WebAuthPort,
 * WebAuthDatabase, WebAuthUser, WebAuthPassword) при наличии в Sync.config
 * игнорируются, о них пишется замечание в журнал.
 *
 * @author dima
 */
public class WebAuth {

    // ------------------------------------------------------------- настройки

    /** Главный выключатель внешней авторизации (сервер приложений). */
    public static final String CFG_ENABLED = "WebAuthEnabled";
    /** Выключатель проверки именно через сервер приложений. */
    public static final String CFG_VIA_SERVER = "WebAuthViaServer";
    public static final String CFG_SERVER_HOST = "WebAuthServerHost";
    public static final String CFG_SERVER_PORT = "WebAuthServerPort";
    public static final String CFG_SERVER_PATH = "WebAuthServerPath";
    /** Первый сервер приложений из Sync.config (ключи утилиты соединения). */
    public static final String FALLBACK_SERVER_HOST = "Application_Server_Main";
    public static final String FALLBACK_SERVER_PORT = "Application_Server_Main_Port";
    /** Второй (резервный) сервер приложений из Sync.config. */
    public static final String RESERVE_SERVER_HOST = "Application_Server_Reserv";
    public static final String RESERVE_SERVER_PORT = "Application_Server_Reserv_Port";
    public static final String DEFAULT_SERVER_PATH = "/Main/WebAuthCheck";

    /** Локальный вход (фолбэк): логин и пароль задаются ключами Sync.config,
     *  по умолчанию admin/admin. */
    public static final String CFG_LOCAL_LOGIN = "WebLocalLogin";
    public static final String CFG_LOCAL_PASSWORD = "WebLocalPassword";
    public static final String DEFAULT_LOCAL_LOGIN = "admin";
    public static final String DEFAULT_LOCAL_PASSWORD = "admin";
    /** Второй встроенный локальный пользователь (оператор, только просмотр). */
    public static final String OPERATOR_LOGIN = "operator";
    public static final String OPERATOR_PASSWORD = "operator";

    /** Ключи прямого подключения к MySQL: теперь всегда игнорируются. */
    static final String[] LEGACY_MYSQL_KEYS = {
        "WebAuthHost", "WebAuthPort", "WebAuthDatabase", "WebAuthUser", "WebAuthPassword"
    };

    /** Не более стольких попыток входа в минуту с одного IP. */
    public static final int MAX_ATTEMPTS_PER_MINUTE = 8;

    /** Таймауты HTTP к серверу приложений (мс): не подвешивать страницу входа. */
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int SOCKET_TIMEOUT_MS = 10000;

    /**--------------------------------------------------------------- результат */
    public static class AuthResult {

        public final boolean ok;
        /** true — роль «Администратор» (или локальный admin). */
        public final boolean admin;
        /** "server" | "local" — где проверяли пароль. */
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
     * Проверяет логин/пароль: лимит попыток по IP, затем сервер приложений
     * (WebAuthCheck), при недоступности сервера — локальные пользователи.
     */
    public static AuthResult login(String user, String pass, String ip) {
        if (user == null || pass == null || pass.length() == 0) {
            WebLog.detail("AUTH", "Rejected before check: "
                    + (user == null ? "login not provided" : "password empty/not provided"));
            return AuthResult.deny("local", "Неверный логин или пароль");
        }
        // нормализация логина: неразрывные пробелы -> обычные, схлопывание
        // последовательных пробелов, обрезка краёв (логин вида «Прокофьев Д.В.»
        // сохраняет внутренний пробел)
        String normUser = normalizeLogin(user);
        if (normUser.length() == 0) {
            WebLog.detail("AUTH", "Rejected before check: login is whitespace only");
            return AuthResult.deny("local", "Неверный логин или пароль");
        }
        WebLog.detail("AUTH", "Login check: entered " + WebLog.dump(user)
                + " -> normalized " + WebLog.dump(normUser)
                + " (comparison key " + WebLog.dump(loginKey(normUser)) + ")");
        if (!loginAllowed(ip)) {
            WebLog.detail("AUTH", "Rejected: login attempt limit exceeded for IP " + ip
                    + " (max " + MAX_ATTEMPTS_PER_MINUTE + " per minute)");
            return AuthResult.deny(currentMode(), "Слишком много попыток входа, подождите минуту");
        }
        // --- 1. авторизация ЧЕРЕЗ СЕРВЕР приложений (WebAuthCheck) ---
        AuthResult viaServer = null;
        if (viaServerEnabled() && serverHost(OptionsSync.getConfig()).length() > 0) {
            try {
                viaServer = authViaServer(normUser, pass);
            } catch (Exception ex) {
                WebLog.detail("ERROR", "Server-side check failed: " + ex);
            }
            if (viaServer != null && viaServer.ok) {
                return viaServer;
            }
            WebLog.detail("AUTH", viaServer == null
                    ? "Server-side check not performed - falling back to local users"
                    : "Server rejected the login - checking local login ("
                        + localLoginsTitle() + ")");
        } else {
            String why = missingAuthKeysEn();
            WebLog.detail("AUTH", "Server-side check skipped ("
                    + (why.length() == 0 ? "server not configured" : why) + ")");
        }
        // --- 2. локальные пользователи: работают всегда, когда сервер не
        // подтвердил вход (недоступен, вернул deny или не настроен) ---
        AuthResult local = authLocal(normUser, pass);
        if (local.ok) {
            return local;
        }
        if (viaServer != null) {
            // сервер был доступен и сам отказал — его причина и остаётся
            return viaServer;
        }
        // честное сообщение: почему реальная (серверная) проверка не могла пройти
        return AuthResult.deny("local", "Неверный логин или пароль; проверка по учётным записям"
                + " сервера сейчас не могла пройти (" + denyReason()
                + "), работает локальный вход " + localLoginsTitle()
                + " — подробности в консоли программы");
    }

    /** Режим, который будет использован следующим входом (для страницы /login).
     *  По ТЕКУЩЕМУ состоянию, без сетевого выбора сервера: пока активный
     *  сервер не выбран (выбор идёт фоном) — режим «local». */
    public static String currentMode() {
        if (viaServerEnabled() && serverHostCurrent().length() > 0) {
            return "server";
        }
        return "local";
    }

    /** Человекочитаемое название режима для страницы входа. Без сетевого
     *  выбора: страница входа должна открываться мгновенно даже на машине,
     *  где серверы приложений из Sync.config недоступны (IDE, сбой сети). */
    public static String modeTitle() {
        if (viaServerEnabled() && serverHostCurrent().length() > 0) {
            return "Через сервер приложений (" + serverHostCurrent()
                    + ":" + serverPort(OptionsSync.getConfig()) + ")";
        }
        return "Локальные пользователи (" + localLoginsTitle() + ")";
    }

    /**
     * Тот же текст режима входа на английском — для консольного лога
     * (консоль ведётся на английском, страницы web — на русском).
     * Без сетевого выбора — см. modeTitle().
     */
    public static String modeTitleEn() {
        if (viaServerEnabled() && serverHostCurrent().length() > 0) {
            return "via application server (" + serverHostCurrent()
                    + ":" + serverPort(OptionsSync.getConfig()) + ")";
        }
        return "local users (" + localLoginsTitle() + ")";
    }

    /**
     * Что именно мешает проверке через сервер приложений — для честного
     * сообщения в консоли и на странице входа. Пустая строка — настроено.
     */
    static String missingAuthKeys() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return "Sync.config не загружен (конфигурация пуста)";
        }
        if ("0".equals(str(conf.get(CFG_ENABLED), "1").trim())) {
            return CFG_ENABLED + ":0 — внешняя авторизация выключена";
        }
        if ("0".equals(str(conf.get(CFG_VIA_SERVER), "1").trim())) {
            return CFG_VIA_SERVER + ":0 — проверка через сервер приложений выключена";
        }
        if (serverHost(conf).length() == 0) {
            if (conf.get(FALLBACK_SERVER_HOST) == null) {
                return "в Sync.config не заданы серверы приложений (" + FALLBACK_SERVER_HOST + ")";
            }
            return "серверы приложений из Sync.config не ответили ("
                    + FALLBACK_SERVER_HOST + " и " + RESERVE_SERVER_HOST + ")";
        }
        return "";
    }

    /**
     * missingAuthKeys на английском — для консольного лога; страницы
     * web показывают missingAuthKeys на русском.
     */
    static String missingAuthKeysEn() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return "Sync.config not loaded (empty configuration)";
        }
        if ("0".equals(str(conf.get(CFG_ENABLED), "1").trim())) {
            return CFG_ENABLED + ":0 — external authorization disabled";
        }
        if ("0".equals(str(conf.get(CFG_VIA_SERVER), "1").trim())) {
            return CFG_VIA_SERVER + ":0 — application-server check disabled";
        }
        if (serverHost(conf).length() == 0) {
            if (conf.get(FALLBACK_SERVER_HOST) == null) {
                return "no application servers in Sync.config (" + FALLBACK_SERVER_HOST + ")";
            }
            return "application servers from Sync.config did not respond ("
                    + FALLBACK_SERVER_HOST + " and " + RESERVE_SERVER_HOST + ")";
        }
        return "";
    }

    /**
     * missingAuthKeys по ТЕКУЩЕМУ состоянию, без сетевого выбора сервера —
     * для баннера старта web (WebServer.start), который не должен ждать
     * сетевые таймауты: выбор выполняется фоном (startResolveAsync).
     */
    static String missingAuthKeysCurrent() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return "Sync.config не загружен (конфигурация пуста)";
        }
        if ("0".equals(str(conf.get(CFG_ENABLED), "1").trim())) {
            return CFG_ENABLED + ":0 — внешняя авторизация выключена";
        }
        if ("0".equals(str(conf.get(CFG_VIA_SERVER), "1").trim())) {
            return CFG_VIA_SERVER + ":0 — проверка через сервер приложений выключена";
        }
        if (serverHostCurrent().length() == 0) {
            if (conf.get(FALLBACK_SERVER_HOST) == null) {
                return "в Sync.config не заданы серверы приложений (" + FALLBACK_SERVER_HOST + ")";
            }
            return "активный сервер приложений ещё не выбран (выбор выполняется в фоне или серверы не ответили)";
        }
        return "";
    }

    /** missingAuthKeysCurrent на английском — для консольного лога. */
    static String missingAuthKeysCurrentEn() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return "Sync.config not loaded (empty configuration)";
        }
        if ("0".equals(str(conf.get(CFG_ENABLED), "1").trim())) {
            return CFG_ENABLED + ":0 — external authorization disabled";
        }
        if ("0".equals(str(conf.get(CFG_VIA_SERVER), "1").trim())) {
            return CFG_VIA_SERVER + ":0 — application-server check disabled";
        }
        if (serverHostCurrent().length() == 0) {
            if (conf.get(FALLBACK_SERVER_HOST) == null) {
                return "no application servers in Sync.config (" + FALLBACK_SERVER_HOST + ")";
            }
            return "active application server not selected yet"
                    + " (background selection in progress or servers did not respond)";
        }
        return "";
    }

    // -------------------------------------- авторизация через сервер приложений

    /**
     * Включена ли авторизация через сервер приложений: WebAuthEnabled:1
     * (по умолчанию 1) и WebAuthViaServer:1 (по умолчанию 1). Без конфига —
     * выключена (сервер не описан).
     */
    static boolean viaServerEnabled() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return false;
        }
        if ("0".equals(str(conf.get(CFG_ENABLED), "1").trim())) {
            return false;
        }
        return !"0".equals(str(conf.get(CFG_VIA_SERVER), "1").trim());
    }

    /** Время последнего выбора активного сервера (мс), 0 — выбрать принудительно. */
    private static volatile long lastResolveMs = 0;
    /** Не чаще стольких миллисекунд повторяется выбор сервера без сбоя. */
    private static final long RESOLVE_INTERVAL_MS = 60000L;
    /** Итог последнего выбора: true — оба сервера из Sync.config не ответили. */
    private static volatile boolean resolveFailed = false;
    /** Повторная попытка выбора, когда активный сервер ещё НЕ выбран (обе
     *  попытки провалились): не чаще раза в 10 секунд. Раньше троттлинг
     *  действовал только при выбранном сервере — на машине без доступа к
     *  серверам приложений (запуск в IDE) КАЖДЫЙ запрос страницы входа заново
     *  ждал сетевые таймауты обоих серверов, страница «висла» десятки секунд
     *  (2026-12-25, лог 14:49:40 GET /login -> AUTH -> остановка сборки). */
    private static final long FAIL_RETRY_INTERVAL_MS = 10000L;
    /** Предел ожидания уже идущего выбора другим потоком (поток входа). */
    private static final long RESOLVE_WAIT_MS = 30000L;
    /** Выбор сервера выполняется прямо сейчас (гвард от параллельных опросов
     *  сети: соседние запросы страниц и поток входа не запускают второй). */
    private static volatile boolean resolving = false;
    /** Блокировка гварда выбора (завершившийся выбор будит ожидающих). */
    private static final Object resolveLock = new Object();

    /**
     * Выбирает активный сервер приложений по алгоритму утилиты соединения
     * (Connection.TestServers): если активный сервер ещё не определён —
     * первый сервер из Sync.config (Application_Server_Main) -> соединение
     * и запрос списка активных серверов (/Main/ListServers) -> смена
     * активного при необходимости; не сработал — второй
     * (Application_Server_Reserv) и то же самое. Если активный сервер уже
     * определён (web или клиент синхронизации выбрали его раньше) —
     * перепроверка текущего, затем списка серверов, затем конфига
     * (не чаще раза в RESOLVE_INTERVAL_MS; для немедленной перепроверки
     * после сбоя caller сбрасывает lastResolveMs). Пока выбор не удался,
     * повтор предпринимается не чаще раза в FAIL_RETRY_INTERVAL_MS — иначе
     * каждый запрос страницы заново ждал бы сетевые таймауты. Если выбор
     * уже выполняется в другом потоке (фоновый при старте web или соседний
     * запрос), этот поток дожидается его результата (не дольше
     * RESOLVE_WAIT_MS), а не запускает параллельный второй опрос.
     *
     * @param conf конфигурация Sync.config
     */
    static void resolveAppServer(LinkedHashMap conf) {
        if (conf == null || conf.get(FALLBACK_SERVER_HOST) == null
                || conf.get(FALLBACK_SERVER_PORT) == null) {
            resolveFailed = true;
            return; // серверы приложений в конфиге не описаны полностью
        }
        long now = System.currentTimeMillis();
        boolean haveServer = OptionsSync.getServer() != null;
        if (haveServer && now - lastResolveMs < RESOLVE_INTERVAL_MS) {
            return; // недавно уже перепроверяли
        }
        if (!haveServer && now - lastResolveMs < FAIL_RETRY_INTERVAL_MS) {
            return; // выбор недавно провалился — не долбим сеть с каждым запросом
        }
        synchronized (resolveLock) {
            if (resolving) {
                // выбор уже идёт в другом потоке: дождаться его результата,
                // параллельный второй опрос только удваивает таймауты
                long deadline = System.currentTimeMillis() + RESOLVE_WAIT_MS;
                while (resolving && System.currentTimeMillis() < deadline) {
                    try {
                        resolveLock.wait(1000);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
                return;
            }
            resolving = true;
        }
        lastResolveMs = now;
        try {
            // TestServers читает Application_Server_Main_Port как число —
            // не вызываем её с некорректным значением
            String mainPort = String.valueOf(conf.get(FALLBACK_SERVER_PORT)).trim();
            if (!mainPort.matches("[0-9]+")) {
                resolveFailed = true;
                WebLog.detail("AUTH", "Key " + FALLBACK_SERVER_PORT + " = "
                        + WebLog.dump(mainPort) + " is not a number - server selection skipped");
                return;
            }
            boolean error;
            if (OptionsSync.getServer() != null) {
                // активный уже выбран — перепроверяем его, затем список, затем конфиг
                error = runTestServers();
            } else {
                String first = String.valueOf(conf.get(FALLBACK_SERVER_HOST));
                String second = conf.get(RESERVE_SERVER_HOST) == null
                        ? "(не задан)" : String.valueOf(conf.get(RESERVE_SERVER_HOST));
                WebLog.detail("AUTH", "Active server not set - selecting by the algorithm"
                        + " of the connection utility: first " + first + ":"
                        + str(conf.get(FALLBACK_SERVER_PORT), "8080")
                        + ", on failure - " + second);
                error = runTestServers(conf);
            }
            HashMap srv = OptionsSync.getServer();
            resolveFailed = error || srv == null;
            if (resolveFailed) {
                WebLog.detail("AUTH", "Application servers from Sync.config did not respond"
                        + " (main and reserve) - server-based login is temporarily unavailable");
            } else {
                WebLog.detail("AUTH", "Active application server: "
                        + srv.get("IP") + ":" + srv.get("Port"));
            }
        } finally {
            synchronized (resolveLock) {
                resolving = false;
                resolveLock.notifyAll();
            }
        }
    }

    /** Сброс состояния выбора сервера (для тестов). */
    static void resetResolveState() {
        lastResolveMs = 0;
        resolveFailed = false;
    }

    /** Connection.TestServers() без аргументов: перепроверка текущего сервера,
     *  затем списка, затем конфига. Любое исключение — отказ, не падаем. */
    private static boolean runTestServers() {
        try {
            return javasync2.Connection.TestServers();
        } catch (Throwable ex) {
            WebLog.detail("ERROR", "Application server check failed: " + ex);
            return true;
        }
    }

    /** Connection.TestServers(config): первый сервер из конфига -> соединение и
     *  запрос списка активных серверов -> смена активного при необходимости;
     *  не сработал — второй сервер и то же самое. Если в конфиге нет второго
     *  сервера, он подставляется равным первому (утилита читает ключи без
     *  проверок). Любое исключение — отказ, не падаем. */
    private static boolean runTestServers(LinkedHashMap conf) {
        try {
            LinkedHashMap safe = new LinkedHashMap(conf);
            if (safe.get(RESERVE_SERVER_HOST) == null) {
                safe.put(RESERVE_SERVER_HOST, safe.get(FALLBACK_SERVER_HOST));
                safe.put(RESERVE_SERVER_PORT, safe.get(FALLBACK_SERVER_PORT));
            }
            if (safe.get(RESERVE_SERVER_PORT) == null) {
                safe.put(RESERVE_SERVER_PORT, safe.get(FALLBACK_SERVER_PORT));
            }
            return javasync2.Connection.TestServers(safe);
        } catch (Throwable ex) {
            WebLog.detail("ERROR", "Application server check failed: " + ex);
            return true;
        }
    }

    /**
     * Хост сервера авторизации: явный WebAuthServerHost, при отсутствии —
     * активный сервер приложений (OptionsSync.getServer()); если активный
     * не определён — выбор по алгоритму утилиты соединения (первый сервер
     * из Sync.config -> список активных -> второй сервер). Пустая строка —
     * серверов нет или оба не ответили.
     */
    static String serverHost(LinkedHashMap conf) {
        if (conf != null) {
            String h = str(conf.get(CFG_SERVER_HOST), "").trim();
            if (h.length() > 0) {
                return h;
            }
        }
        HashMap srv = OptionsSync.getServer();
        if (srv == null || srv.get("IP") == null
                || String.valueOf(srv.get("IP")).trim().length() == 0) {
            resolveAppServer(conf);
            srv = OptionsSync.getServer();
        }
        if (srv != null && srv.get("IP") != null) {
            String h = String.valueOf(srv.get("IP")).trim();
            if (h.length() > 0) {
                return h;
            }
        }
        return "";
    }

    /**
     * Хост активного сервера приложений по ТЕКУЩЕМУ состоянию, без выбора
     * (для рендера страниц web и баннера старта). Раньше эти пути вызывали
     * serverHost(), который при незаданном активном сервере синхронно
     * запускал Connection.TestServers: на машине разработчика оба сервера
     * из Sync.config недоступны, и страница входа «висла» на сетевых
     * таймаутах при каждом открытии (2026-12-25). Теперь страницы отражают
     * текущее состояние (пусто — сервер ещё не выбран), а сам выбор
     * выполняется фоном при старте web (startResolveAsync) и в потоке входа.
     */
    static String serverHostCurrent() {
        HashMap srv = OptionsSync.getServer();
        if (srv != null && srv.get("IP") != null) {
            String h = String.valueOf(srv.get("IP")).trim();
            if (h.length() > 0) {
                return h;
            }
        }
        return "";
    }

    /**
     * Фоновый выбор активного сервера при старте web: баннер и страницы не
     * ждут сеть, состояние заполняется параллельно. Поток демон: при остановке
     * клиента не удерживает JVM. Повторные вызовы безопасны — resolveAppServer
     * троттлируется и защищён гвардом от параллельного запуска.
     */
    public static void startResolveAsync() {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    resolveAppServer(OptionsSync.getConfig());
                } catch (Throwable ex) {
                    WebLog.detail("ERROR", "Background server selection failed: " + ex);
                }
            }
        }, "web-server-resolve");
        t.setDaemon(true);
        t.start();
    }

    /** Порт сервера авторизации: WebAuthServerPort, порт активного сервера,
     *  по умолчанию 8080. */
    static int serverPort(LinkedHashMap conf) {
        String p = null;
        if (conf != null) {
            p = str(conf.get(CFG_SERVER_PORT), "").trim();
        }
        if (p == null || p.length() == 0 || !p.matches("[0-9]+")) {
            HashMap srv = OptionsSync.getServer();
            p = srv != null && srv.get("Port") != null ? String.valueOf(srv.get("Port")).trim() : "";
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

    /** Причина последней неудачи обращения к серверу приложений (для сообщения). */
    private static volatile String serverFailReason = "";

    /** Ключи прямого подключения к MySQL, найденные в конфиге (список или ""). */
    static String legacyMysqlKeysPresent(LinkedHashMap conf) {
        if (conf == null) {
            return "";
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < LEGACY_MYSQL_KEYS.length; i++) {
            if (conf.get(LEGACY_MYSQL_KEYS[i]) != null) {
                if (b.length() > 0) {
                    b.append(", ");
                }
                b.append(LEGACY_MYSQL_KEYS[i]);
            }
        }
        return b.toString();
    }

    /**
     * Авторизация через сервер приложений: POST user/password/serial на
     * WebAuthCheck, ответ «ключ=значение&…» -> AuthResult. null — транспортная
     * ошибка или result=error (тогда вход продолжается по локальным).
     *
     * После транспортной ошибки активный сервер перепроверяется по алгоритму
     * утилиты соединения (текущий -> список -> второй из конфига), и если
     * активный сменился — попытка повторяется на новом сервере.
     */
    static AuthResult authViaServer(String normUser, String pass) {
        LinkedHashMap conf = OptionsSync.getConfig();
        String host = serverHost(conf);
        if (host.length() == 0) {
            WebLog.detail("AUTH", "Auth server not set ("
                    + CFG_SERVER_HOST + " / application servers from Sync.config)"
                    + " - server-side check skipped");
            return null;
        }
        int port = serverPort(conf);
        String path = serverPath(conf);
        AuthResult first = postWebAuthCheck(host, port, path, normUser, pass);
        if (first != null) {
            return first; // ok/deny от сервера — переключать ничего не нужно
        }
        // транспортная ошибка (postWebAuthCheck вернула null и записала причину) —
        // выбираем сервер заново: текущий -> список -> второй из конфига
        lastResolveMs = 0;
        resolveAppServer(conf);
        HashMap srv = OptionsSync.getServer();
        if (srv == null || srv.get("IP") == null) {
            return null; // оба сервера не ответили — причина уже в serverFailReason
        }
        String newHost = String.valueOf(srv.get("IP")).trim();
        int newPort;
        try {
            newPort = Integer.parseInt(String.valueOf(srv.get("Port")).trim());
        } catch (Exception ex) {
            return null;
        }
        if (newHost.equals(host) && newPort == port) {
            return null; // активный не сменился — повторять на том же адресе смысла нет
        }
        WebLog.detail("AUTH", "Retrying server-side check on active "
                + newHost + ":" + newPort);
        return postWebAuthCheck(newHost, newPort, path, normUser, pass);
    }

    /** Одна попытка POST на WebAuthCheck. null — транспортная ошибка или
     *  result=error (причина пишется в serverFailReason и консоль). */
    private static AuthResult postWebAuthCheck(String host, int port, String path,
            String normUser, String pass) {
        String serial = WebServer.STATUS.serial == null ? "" : WebServer.STATUS.serial;
        WebLog.detail("AUTH", "Server-side check: http://" + host + ":" + port + path
                + ", login=" + WebLog.dump(normUser) + ", password chars: " + pass.length());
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
            WebLog.detail("AUTH", "Server response: HTTP " + code);
            if (code != 200) {
                serverFailReason = "HTTP " + code;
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
            WebLog.detail("AUTH", "WebAuthCheck response: " + WebLog.dump(resp));
            Map<String, String> m = WebServer.parseForm(resp);
            String result = m.get("result");
            if ("ok".equals(result)) {
                serverFailReason = "";
                boolean admin = "1".equals(m.get("admin"));
                String role = m.get("role");
                WebLog.detail("AUTH", "Server confirmed login: role '"
                        + (role == null ? "" : role) + "', admin=" + (admin ? "1" : "0"));
                return new AuthResult(true, admin, "server", role == null ? "" : role, null);
            }
            if ("deny".equals(result)) {
                serverFailReason = "";
                String reason = m.get("reason");
                WebLog.detail("AUTH", "Server rejected login: " + reason);
                return AuthResult.deny("server", reason == null || reason.length() == 0
                        ? "Неверный логин или пароль" : reason);
            }
            serverFailReason = "сервер вернул result=" + (result == null ? "" : result);
            WebLog.detail("AUTH", "Server returned result=" + WebLog.dump(result)
                    + " - falling back to local users check");
            return null;
        } catch (Exception ex) {
            serverFailReason = String.valueOf(ex);
            WebLog.detail("ERROR", "Auth server unavailable (" + host + ":" + port
                    + "): " + ex);
            return null;
        } finally {
            if (con != null) {
                con.disconnect();
            }
        }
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

    /**
     * Локальные пользователи: пара из Sync.config (WebLocalLogin/
     * WebLocalPassword, по умолчанию admin/admin) плюс встроенный
     * operator/operator, если он не совпадает с настроенной парой.
     * Формат строки: {логин, пароль, is_admin}.
     */
    static String[][] localUsers() {
        LinkedHashMap conf = OptionsSync.getConfig();
        String login = conf == null || conf.get(CFG_LOCAL_LOGIN) == null
                ? DEFAULT_LOCAL_LOGIN : String.valueOf(conf.get(CFG_LOCAL_LOGIN)).trim();
        String pass = conf == null || conf.get(CFG_LOCAL_PASSWORD) == null
                ? DEFAULT_LOCAL_PASSWORD : String.valueOf(conf.get(CFG_LOCAL_PASSWORD));
        // пустые значения в конфиге -> встроенные admin/admin
        if (login.length() == 0) {
            login = DEFAULT_LOCAL_LOGIN;
        }
        if (pass.length() == 0) {
            pass = DEFAULT_LOCAL_PASSWORD;
        }
        List rows = new ArrayList();
        rows.add(new String[]{login, pass, "1"});
        if (!login.equalsIgnoreCase(OPERATOR_LOGIN)) {
            rows.add(new String[]{OPERATOR_LOGIN, OPERATOR_PASSWORD, "0"});
        }
        return (String[][]) rows.toArray(new String[rows.size()][]);
    }

    /** Список локальных логинов для сообщений: «admin» или «chief, operator». */
    static String localLoginsTitle() {
        String[][] users = localUsers();
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < users.length; i++) {
            if (b.length() > 0) {
                b.append(", ");
            }
            b.append(users[i][0]);
        }
        return b.toString();
    }

    /**
     * Почему при последнем входе проверка через сервер не могла пройти —
     * для честного сообщения об отказе.
     */
    private static String denyReason() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return "Sync.config не загружен (конфигурация пуста)";
        }
        if ("0".equals(str(conf.get(CFG_ENABLED), "1").trim())) {
            return CFG_ENABLED + ":0 — внешняя авторизация выключена";
        }
        if ("0".equals(str(conf.get(CFG_VIA_SERVER), "1").trim())) {
            return CFG_VIA_SERVER + ":0 — проверка через сервер приложений выключена";
        }
        if (serverHost(conf).length() == 0) {
            if (conf.get(FALLBACK_SERVER_HOST) == null) {
                return "в Sync.config не заданы серверы приложений (" + FALLBACK_SERVER_HOST + ")";
            }
            return "серверы приложений из Sync.config не ответили ("
                    + FALLBACK_SERVER_HOST + " и " + RESERVE_SERVER_HOST + ")";
        }
        String fail = serverFailReason == null ? "" : serverFailReason;
        return "сервер приложений недоступен"
                + (fail.length() > 0 ? ": " + fail : "");
    }

    private static AuthResult authLocal(String user, String pass) {
        String[][] users = localUsers();
        for (int i = 0; i < users.length; i++) {
            if (users[i][0].equals(user) && users[i][1].equals(pass)) {
                boolean adm = "1".equals(users[i][2]);
                WebLog.detail("AUTH", "Local login OK: " + users[i][0]);
                return new AuthResult(true, adm, "local",
                        adm ? "Локальный администратор" : "Локальный оператор", null);
            }
        }
        WebLog.detail("AUTH", "Local login did not match: login " + WebLog.dump(user)
                + " is not a local one (" + localLoginsTitle() + ")");
        return AuthResult.deny("local", "Неверный логин или пароль");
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

    // ------------------------------------------------------------- утилиты

    private static String str(Object v, String def) {
        if (v == null) {
            return def == null ? "" : def;
        }
        String s = String.valueOf(v);
        return s.length() == 0 ? (def == null ? "" : def) : s;
    }
}
