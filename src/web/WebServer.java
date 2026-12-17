package web;

import javasync2.ClassConstants;
import javasync2.LocalRegSettings;
import javasync2.OptionsSync;
import javasync2.utyl;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Встроенный HTTP-сервер (com.sun.net.httpserver, Java 6) для web-интерфейса
 * JavaSync2. Требует включения web.enabled в Sync.config.
 *
 * Маршруты (по образцу TCH2200):
 *   /            - обзор состояния синхронизации (обновляется fetch() раз в 10 с)
 *   /files       - списки файлов каталогов клиента с фильтром
 *   /config      - конфигурация и опции
 *   /log         - журнал событий
 *   /api/status  - JSON статуса
 *   /api/server  - JSON выбранного сервера и списка
 *   /api/health  - JSON health
 *   /api/auth/me - JSON текущей сессии (как в RocketBot)
 *   /sync/restart - POST перезапуск синхронизации с новыми настройками (админ)
 *   /login /logout - вход/выход (таблица «пользователи» либо локальные)
 *
 * @author dima
 */
public class WebServer {

    /** Порт по умолчанию */
    public static final int DEFAULT_PORT = 8080;

    /** Имя параметра каталога в Sync.config */
    public static final String PARAM_PORT = "WebPort";
    public static final String PARAM_ENABLED = "WebEnabled";

    /** Состояние сервера */
    public static volatile boolean started = false;

    /** Ссылка на текущее состояние клиента для рендеринга страниц */
    public static volatile WebStatus STATUS = new WebStatus();

    private WebServer() {
    }

    /**
     * Запускает web-сервер, если web.enabled в Sync.config включён.
     */
    public static void start() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return;
        }
        if (!"1".equals(conf.get(PARAM_ENABLED))) {
            System.out.println("[WebServer] disabled (WebEnabled != 1)");
            return;
    }
        int port = DEFAULT_PORT;
        try {
            port = Integer.parseInt(String.valueOf(conf.get(PARAM_PORT)).trim());
        } catch (Exception ex) {
            System.err.println("[WebServer] bad WebPort, using default " + DEFAULT_PORT);
        }
        // Подробный лог в консоль (запрос входа, шаги проверки пароля) —
        // отключается ключом WebLogVerbose:0 в Sync.config
        WebLog.setVerbose(!"0".equals(String.valueOf(conf.get("WebLogVerbose")).trim()));
        try {
            com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/", new WebRoutes.RootHandler());
            server.createContext("/login", new WebRoutes.LoginHandler());
            server.createContext("/logout", new WebRoutes.LogoutHandler());
            server.createContext("/api/status", new WebRoutes.ApiStatusHandler());
            server.createContext("/api/server", new WebRoutes.ApiServerHandler());
            server.createContext("/api/health", new WebRoutes.ApiHealthHandler());
            server.createContext("/api/auth/me", new WebRoutes.ApiAuthMeHandler());
            server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
            server.start();
            INSTANCE = server;
            started = true;
            System.out.println("[WebServer] started on port " + port + " (http://" + utyl.getIPLocal() + ":" + port + "/)");
            WebServer.STATUS.log("SERVER", "Вход в web-интерфейс: " + WebAuth.modeTitle()
                    + (WebAuth.dbConfigured() ? " (" + authSummary() + ")" : ""));
            // Режим авторизации и драйвер MySQL — сразу видно в консоли,
            // чтобы «неправильный логин» диагностировался без догадок
            boolean viaServer = WebAuth.viaServerEnabled()
                    && WebAuth.serverHost(javasync2.OptionsSync.getConfig()).length() > 0;
            WebLog.detail("AUTH", "Режим авторизации: " + (viaServer
                    ? "через сервер приложений (" + WebAuth.serverHost(javasync2.OptionsSync.getConfig())
                        + ":" + WebAuth.serverPort(javasync2.OptionsSync.getConfig())
                        + "), прямое соединение с MySQL не требуется"
                    : (WebAuth.dbConfigured()
                        ? "MySQL, " + authSummary() + ", драйвер: "
                            + (WebAuth.mysqlDriver() != null ? "найден" : "НЕ НАЙДЕН (lib/MySQL)")
                        : "локальные пользователи admin/operator (MySQL не настроена: "
                            + WebAuth.missingAuthKeys() + ")"))
                    + ", подробный лог: " + (WebLog.isVerbose() ? "включён" : "выключён"));
        } catch (IOException ex) {
            System.err.println("[WebServer] start failed on port " + port + ": " + ex);
        }
    }

    /** Останавливает web-сервер (вызывается при выходе). */
    public static void stop() {
        if (INSTANCE != null) {
            INSTANCE.stop(0);
        }
        started = false;
    }

    /** Серийный номер установки: STATUS.serial, иначе Serial# из Sync.config; "" если не задан. */
    public static String serialNumber() {
        String s = STATUS.serial == null ? "" : STATUS.serial.trim();
        if (s.length() > 0 && !s.contains("###")) {
            return s;
        }
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf != null && conf.get("Serial#") != null) {
            String c = String.valueOf(conf.get("Serial#")).trim();
            if (c.length() > 0 && !c.contains("###")) {
                return c;
            }
        }
        return "";
    }

    /** Подпись установки для заголовков страниц: «Установка № 76648». */
    public static String serialTitle() {
        String s = serialNumber();
        return s.length() > 0 ? "Установка № " + s : "Серийный номер установки не задан";
    }

    /** Краткое описание настроенной БД авторизации (для журнала и консоли). */
    static String authSummary() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null) {
            return "";
        }
        String host = WebAuth.authHost(conf);
        String src = WebAuth.authHostSource(conf);
        String db = conf.get(WebAuth.CFG_DATABASE) == null ? "" : String.valueOf(conf.get(WebAuth.CFG_DATABASE));
        String table = conf.get(WebAuth.CFG_USERS_TABLE) == null
                ? WebAuth.DEFAULT_USERS_TABLE : String.valueOf(conf.get(WebAuth.CFG_USERS_TABLE));
        return host + "/" + db + " (хост из " + src + "), таблица «" + table + "»";
    }

    /** Ссылка на запущенный сервер (для остановки). */
    static com.sun.net.httpserver.HttpServer INSTANCE;

    // ------------------------------------------------------------------ routing

    static String sessionUser(com.sun.net.httpserver.HttpExchange t) {
        String token = WebRoutes.token(t);
        return token == null ? null : WebSessions.user(token);
    }

    /** Читает тело POST-запроса формы (application/x-www-form-urlencoded). */
    static Map<String, String> readForm(com.sun.net.httpserver.HttpExchange t) throws IOException {
        Map<String, String> map = new LinkedHashMap<String, String>();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        java.io.InputStream is = t.getRequestBody();
        int n;
        while ((n = is.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        String body = new String(bos.toByteArray(), "UTF-8");
        //Подробный лог запроса: тело в том виде, как его прислал браузер
        //(значение пароля скрыто), — видно реальное %XX-кодирование логина
        WebLog.detail("HTTP", "POST-тело (" + bos.size() + " байт): "
                + WebLog.dump(maskFormPassword(body)));
        return parseForm(body);
    }

    /**
     * Разбор тела application/x-www-form-urlencoded: %XX и «+» декодируются
     * как UTF-8 (кириллический логин «Прокофьев Д.В.» приходит от браузера
     * в виде username=%D0%9F%D1%80...%D0%92). Выделено в чистую функцию
     * для юнит-тестов.
     */
    static Map<String, String> parseForm(String body) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        if (body != null && body.length() > 0) {
            String[] pairs = body.split("&");
            for (int i = 0; i < pairs.length; i++) {
                int eq = pairs[i].indexOf('=');
                if (eq > 0) {
                    try {
                        map.put(URLDecoder.decode(pairs[i].substring(0, eq), "UTF-8"),
                                URLDecoder.decode(pairs[i].substring(eq + 1), "UTF-8"));
                    } catch (UnsupportedEncodingException ex) {
                        // UTF-8 всегда есть
                    }
                }
            }
        }
        return map;
    }

    /** Скрывает значение параметра password в теле формы для лога. */
    static String maskFormPassword(String body) {
        if (body == null) {
            return null;
        }
        int i = body.indexOf("password=");
        if (i < 0) {
            return body;
        }
        String head = body.substring(0, i + "password=".length());
        String tail = body.substring(i + "password=".length());
        int amp = tail.indexOf('&');
        return head + "***" + (amp >= 0 ? tail.substring(amp) : "");
    }

    /** Экранирование HTML. */
    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') {
                b.append("&lt;");
            } else if (c == '>') {
                b.append("&gt;");
            } else if (c == '&') {
                b.append("&amp;");
            } else if (c == '"') {
                b.append("&quot;");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /** Форматирование long в ГБ/МБ/КБ. */
    static String fmtBytes(long v) {
        if (v >= 1024L * 1024L * 1024L) {
            return String.format("%.2f GB", v / 1073741824.0);
        }
        if (v >= 1024L * 1024L) {
            return String.format("%.2f MB", v / 1048576.0);
        }
        if (v >= 1024L) {
            return String.format("%.1f KB", v / 1024.0);
        }
        return v + " B";
    }

    static String fmtDateTime(long ms) {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(ms));
    }

    public static String appVersion() {
        Package p = WebServer.class.getPackage();
        String v = p == null ? null : p.getImplementationVersion();
        return v == null ? "dev" : v;
    }
}
