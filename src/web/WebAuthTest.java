package web;

import java.io.IOException;
import java.util.Map;

/**
 * Юнит-тест WebAuth (без MySQL-сервера и JDBC):
 * - нормализация логинов с пробелами («Прокофьев Д.В.», НБП, регистр);
 * - локальный вход: встроенные admin/admin и operator/operator, пара из
 *   Sync.config (WebLocalLogin/WebLocalPassword);
 * - лимит попыток входа (8 в минуту с одного IP);
 * - авторизация через mock-сервер WebAuthCheck (формат «ключ=значение&…»)
 *   и откат к локальным при недоступности сервера.
 * Запуск: java -cp build/classes web.WebAuthTest
 */
public class WebAuthTest {

    static int failed = 0;

    public static void main(String[] args) throws Exception {
        // --- нормализация логинов вида «Прокофьев Д.В.» ---
        check("Прокофьев Д.В.".equals(WebAuth.normalizeLogin("  Прокофьев  Д.В.  ")),
                "normalizeLogin trims and collapses spaces");
        check("Прокофьев Д.В.".equals(WebAuth.normalizeLogin("Прокофьев\u00A0Д.В.")),
                "normalizeLogin replaces NBSP with space");
        check("".equals(WebAuth.normalizeLogin("   \t\n ")), "normalizeLogin spaces only -> empty");
        check(WebAuth.loginKey("Прокофьев Д.В.").equals(WebAuth.loginKey("Прокофьев  Д. В.")),
                "loginKey ignores space differences (Д.В. vs Д. В.)");
        check(WebAuth.loginKey("ПРОКОФЬЕВ д.в.").equals(WebAuth.loginKey("Прокофьев Д.В.")),
                "loginKey case-insensitive");
        check(WebAuth.loginKey("Прокофьев\u00A0Д.В.").equals(WebAuth.loginKey("Прокофьев Д.В.")),
                "loginKey ignores NBSP");

        // --- локальный вход по умолчанию: admin/admin, operator/operator ---
        javasync2.OptionsSync.setConfig(new java.util.LinkedHashMap());
        WebAuth.AuthResult okAdmin = WebAuth.login("admin", "admin", "10.1.1.1");
        check(okAdmin.ok && okAdmin.admin && "local".equals(okAdmin.mode), "local admin/admin login");
        check("admin".equals(WebAuth.localUsers()[0][0]) && "admin".equals(WebAuth.localUsers()[0][1]),
                "default local pair is admin/admin");
        WebAuth.AuthResult okOp = WebAuth.login("operator", "operator", "10.1.1.2");
        check(okOp.ok && !okOp.admin, "local operator/operator login");
        // логин с пробелами: края обрезаются, НБП заменяется — тот же admin
        WebAuth.AuthResult spaced = WebAuth.login("  admin  ", "admin", "10.1.1.3");
        check(spaced.ok && spaced.admin, "local login with surrounding spaces");
        WebAuth.AuthResult nbsp = WebAuth.login("admin\u00A0", "admin", "10.1.1.4");
        check(nbsp.ok && nbsp.admin, "local login with trailing NBSP");
        // внутренний пробел логина сохраняется: «admin admin» — не admin
        WebAuth.AuthResult inner = WebAuth.login("admin admin", "admin", "10.1.1.5");
        check(!inner.ok, "inner space changes login");
        WebAuth.AuthResult bad = WebAuth.login("admin", "nope", "10.1.1.6");
        check(!bad.ok && bad.error != null, "local bad password denied");

        // --- локальный вход из ключей Sync.config (WebLocalLogin/WebLocalPassword) ---
        java.util.LinkedHashMap cfgLocal = new java.util.LinkedHashMap();
        cfgLocal.put(WebAuth.CFG_LOCAL_LOGIN, "chief");
        cfgLocal.put(WebAuth.CFG_LOCAL_PASSWORD, "t0pSecret");
        javasync2.OptionsSync.setConfig(cfgLocal);
        WebAuth.AuthResult chief = WebAuth.login("chief", "t0pSecret", "10.2.1.1");
        check(chief.ok && chief.admin, "configured local login chief works (admin)");
        WebAuth.AuthResult adminGone = WebAuth.login("admin", "admin", "10.2.1.2");
        check(!adminGone.ok, "default admin/admin denied when WebLocalLogin is chief");
        check(adminGone.error.indexOf("chief, operator") > 0,
                "deny message lists configured local logins (chief, operator)");
        WebAuth.AuthResult opStill = WebAuth.login("operator", "operator", "10.2.1.3");
        check(opStill.ok && !opStill.admin, "built-in operator still works");
        check("chief, operator".equals(WebAuth.localLoginsTitle()), "localLoginsTitle lists both");

        // --- пустые значения ключей -> встроенные admin/admin ---
        java.util.LinkedHashMap cfgEmpty = new java.util.LinkedHashMap();
        cfgEmpty.put(WebAuth.CFG_LOCAL_LOGIN, "");
        cfgEmpty.put(WebAuth.CFG_LOCAL_PASSWORD, "");
        javasync2.OptionsSync.setConfig(cfgEmpty);
        check("admin".equals(WebAuth.localUsers()[0][0]), "empty WebLocalLogin -> default admin");
        WebAuth.AuthResult defAgain = WebAuth.login("admin", "admin", "10.2.2.1");
        check(defAgain.ok, "empty config values fall back to admin/admin");

        // --- разбор формы входа: кириллический логин (URL-encoded UTF-8) ---
        javasync2.OptionsSync.setConfig(new java.util.LinkedHashMap());
        String enc = java.net.URLEncoder.encode("Прокофьев Д.В.", "UTF-8");
        Map form = WebServer.parseForm("username=" + enc + "&password=admin&next=%2F");
        check("Прокофьев Д.В.".equals(form.get("username")), "parseForm cyrillic login decoded");
        check("admin".equals(form.get("password")) && "/".equals(form.get("next")),
                "parseForm other fields intact");
        // логин с неразрывным пробелом доходит как есть — нормализуется в WebAuth.login
        Map form2 = WebServer.parseForm("username=%D0%9F%D1%80%D0%BE%D0%BA%D0%BE%D1%84%D1%8C%D0%B5%D0%B2%C2%A0%D0%94.%D0%92.");
        check("Прокофьев\u00A0Д.В.".equals(form2.get("username")), "parseForm NBSP preserved for normalization");
        check("Прокофьев Д.В.".equals(WebAuth.normalizeLogin((String) form2.get("username"))),
                "parseForm+normalizeLogin give canonical login");

        // --- подробный лог: dump показывает коды кириллицы и неразрывный пробел ---
        String d1 = WebLog.dump("Прокофьев Д.В.");
        check(d1.indexOf("\\u041F") == 0 && d1.indexOf(" \\u0414.") > 0 && d1.endsWith("\\u0412."),
                "dump shows cyrillic as \\uXXXX and keeps ASCII");
        check(WebLog.dump("a\u00A0b").equals("a\\u00A0b"), "dump exposes NBSP");
        check(WebServer.maskFormPassword("username=x&password=secret&next=%2F")
                .equals("username=x&password=***&next=%2F"), "maskFormPassword hides password");
        check(WebServer.maskFormPassword("password=secret").equals("password=***"),
                "maskFormPassword hides password at end");

        // --- лимит попыток: 8 в минуту с одного IP ---
        for (int i = 1; i <= 8; i++) {
            check(WebAuth.loginAllowed("10.0.0.1"), "attempt " + i + " allowed");
        }
        check(!WebAuth.loginAllowed("10.0.0.1"), "attempt 9 blocked");
        check(WebAuth.loginAllowed("10.0.0.2"), "another ip not affected");

        // --- missingAuthKeys: честное объяснение, почему серверная проверка не пойдёт ---
        javasync2.OptionsSync.setConfig(null);
        check(WebAuth.missingAuthKeys().indexOf("не загружен") > 0,
                "missingAuthKeys reports empty config");
        check(!WebAuth.viaServerEnabled(), "viaServer disabled without config (null)");
        java.util.LinkedHashMap cfgOff = new java.util.LinkedHashMap();
        cfgOff.put(WebAuth.CFG_ENABLED, "0");
        javasync2.OptionsSync.setConfig(cfgOff);
        check(WebAuth.missingAuthKeys().indexOf("выключена") > 0,
                "missingAuthKeys reports WebAuthEnabled:0");
        check(!WebAuth.viaServerEnabled(), "viaServer disabled by WebAuthEnabled:0");
        cfgOff.put(WebAuth.CFG_ENABLED, "1");
        cfgOff.put(WebAuth.CFG_VIA_SERVER, "0");
        check(WebAuth.missingAuthKeys().indexOf("WebAuthViaServer") >= 0,
                "missingAuthKeys reports WebAuthViaServer:0");
        cfgOff.remove(WebAuth.CFG_VIA_SERVER);
        check(WebAuth.viaServerEnabled(), "viaServer enabled by default (empty config)");
        check(WebAuth.missingAuthKeys().indexOf("не заданы серверы приложений") >= 0,
                "missingAuthKeys reports missing server keys");

        // --- ключи прямого подключения к MySQL игнорируются ---
        java.util.LinkedHashMap cfgLegacy = new java.util.LinkedHashMap();
        cfgLegacy.put("WebAuthHost", "172.16.20.30");
        cfgLegacy.put("WebAuthPort", "3306");
        cfgLegacy.put("WebAuthDatabase", "main");
        cfgLegacy.put("WebAuthUser", "root");
        javasync2.OptionsSync.setConfig(cfgLegacy);
        String legacy = WebAuth.legacyMysqlKeysPresent(cfgLegacy);
        check(legacy.indexOf("WebAuthHost") >= 0 && legacy.indexOf("WebAuthDatabase") >= 0,
                "legacyMysqlKeysPresent lists old MySQL keys");
        // они не включают «серверную» проверку и не ломают локальный вход
        check("local".equals(WebAuth.currentMode()), "currentMode local when only legacy keys");
        WebAuth.AuthResult legacyLocal = WebAuth.login("admin", "admin", "10.3.1.1");
        check(legacyLocal.ok && "local".equals(legacyLocal.mode),
                "legacy MySQL keys ignored, local login still works");
        javasync2.OptionsSync.setConfig(new java.util.LinkedHashMap());

        // --- выбор сервера по алгоритму утилиты соединения (Connection.TestServers) ---
        java.util.LinkedHashMap cfgSrv = new java.util.LinkedHashMap();
        cfgSrv.put("WebLogVerbose", "1");
        javasync2.OptionsSync.setConfig(cfgSrv);
        javasync2.OptionsSync.setServer(null);
        WebAuth.resetResolveState();
        check(WebAuth.serverHost(cfgSrv).length() == 0,
                "serverHost empty without any keys -> server step skipped");

        // оба сервера из Sync.config недоступны (закрытые порты на 127.0.0.1,
        // соединение отклоняется мгновенно)
        cfgSrv.put(WebAuth.FALLBACK_SERVER_HOST, "127.0.0.1");
        cfgSrv.put(WebAuth.FALLBACK_SERVER_PORT, "1");
        cfgSrv.put(WebAuth.RESERVE_SERVER_HOST, "127.0.0.1");
        cfgSrv.put(WebAuth.RESERVE_SERVER_PORT, "2");
        WebAuth.resetResolveState();
        check(WebAuth.serverHost(cfgSrv).length() == 0,
                "serverHost empty when both configured servers are dead");
        check(WebAuth.missingAuthKeys().indexOf("не ответили") >= 0,
                "missingAuthKeys reports both servers unreachable");
        WebAuth.AuthResult deadSrv = WebAuth.login("Прокофьев Д.В.", "parolOK", "10.4.1.1");
        check(!deadSrv.ok && deadSrv.error.indexOf("не ответили") > 0,
                "deny names unreachable servers as reason");
        cfgSrv.remove(WebAuth.RESERVE_SERVER_HOST);
        cfgSrv.remove(WebAuth.RESERVE_SERVER_PORT);
        cfgSrv.remove(WebAuth.FALLBACK_SERVER_HOST);
        cfgSrv.remove(WebAuth.FALLBACK_SERVER_PORT);

        // явные WebAuthServerHost/WebAuthServerPort перекрывают выбор
        cfgSrv.put(WebAuth.CFG_SERVER_HOST, "172.16.0.5");
        cfgSrv.put(WebAuth.CFG_SERVER_PORT, "18080");
        check("172.16.0.5".equals(WebAuth.serverHost(cfgSrv)) && WebAuth.serverPort(cfgSrv) == 18080,
                "explicit WebAuthServerHost/Port wins");
        cfgSrv.remove(WebAuth.CFG_SERVER_HOST);
        cfgSrv.remove(WebAuth.CFG_SERVER_PORT);
        // активный сервер приложения (выбранный клиентом синхронизации)
        java.util.HashMap active = new java.util.HashMap();
        active.put("ID", "3");
        active.put("IP", "192.168.1.1");
        active.put("Port", "9090");
        active.put("Online", "1");
        active.put("Active", "1");
        active.put("AccessTime", "1000");
        javasync2.OptionsSync.setServer(active);
        check("192.168.1.1".equals(WebAuth.serverHost(cfgSrv)) && WebAuth.serverPort(cfgSrv) == 9090,
                "serverHost/Port from active app server");
        javasync2.OptionsSync.setServer(null);
        cfgSrv.remove(WebAuth.CFG_SERVER_HOST);
        cfgSrv.remove(WebAuth.CFG_SERVER_PORT);

        // mock-сервер: /Main/ListServers и /Main/Test отвечают java-сериализацией
        // (как одноимённые сервлеты проекта Main), /Main/WebAuthCheck — формой
        // «ключ=значение&…»
        final int[] mockPort = new int[1];
        com.sun.net.httpserver.HttpServer mock = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        final boolean[] gotBody = new boolean[1];
        mock.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
                String path = t.getRequestURI().getPath();
                if (path.endsWith("/ListServers") || path.endsWith("/TestServer")) {
                    try {
                        java.io.ObjectInputStream in = new java.io.ObjectInputStream(t.getRequestBody());
                        in.readObject();
                        in.close();
                    } catch (ClassNotFoundException e) {
                    }
                    java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                    java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(buf);
                    if (path.endsWith("/ListServers")) {
                        java.util.ArrayList list = new java.util.ArrayList();
                        java.util.HashMap s1 = new java.util.HashMap();
                        s1.put("ID", "1");
                        s1.put("IP", "127.0.0.1");
                        s1.put("Port", String.valueOf(mockPort[0]));
                        s1.put("Online", "1");
                        s1.put("Active", "1");
                        s1.put("AccessTime", "1000");
                        list.add(s1);
                        out.writeObject(list);
                    } else {
                        out.writeObject("True"); // TestServer: сервер доступен
                    }                    out.close();
                    byte[] data = buf.toByteArray();
                    t.getResponseHeaders().add("Content-Type", "application/x-java-serialized-object");
                    t.sendResponseHeaders(200, data.length);
                    java.io.OutputStream os = t.getResponseBody();
                    os.write(data);
                    os.close();
                    return;
                }
                // /Main/WebAuthCheck — форма входа
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[4096];
                int n;
                java.io.InputStream in = t.getRequestBody();
                while ((n = in.read(b)) > 0) {
                    buf.write(b, 0, n);
                }
                in.close();
                String body = new String(buf.toByteArray(), "UTF-8");
                java.util.Map<String, String> f = WebServer.parseForm(body);
                gotBody[0] = "Прокофьев Д.В.".equals(f.get("user"))
                        && f.get("password") != null && f.get("password").length() > 0
                        && "76648".equals(f.get("serial"));
                String resp;
                if ("parolOK".equals(f.get("password"))) {
                    resp = "result=ok&admin=0&role=%D0%9E%D0%BF%D0%B5%D1%80%D0%B0%D1%82%D0%BE%D1%80"
                            + "&user=%D0%9F%D1%80%D0%BE%D0%BA%D0%BE%D1%84%D1%8C%D0%B5%D0%B2+%D0%94.%D0%92."
                            + "&id=2&matched=exact&stored=hex+SHA-256";
                } else {
                    resp = "result=deny&reason=%D0%9D%D0%B5%D0%B2%D0%B5%D1%80%D0%BD%D1%8B%D0%B9"
                            + "+%D0%BB%D0%BE%D0%B3%D0%B8%D0%BD+%D0%B8%D0%BB%D0%B8+%D0%BF%D0%B0%D1%80%D0%BE%D0%BB%D1%8C";
                }
                byte[] out = resp.getBytes("UTF-8");
                t.getResponseHeaders().add("Content-Type", "text/plain;charset=UTF-8");
                t.sendResponseHeaders(200, out.length);
                java.io.OutputStream os = t.getResponseBody();
                os.write(out);
                os.close();
            }
        });
        mock.start();
        mockPort[0] = mock.getAddress().getPort();
        // первый сервер из Sync.config — сам mock: выбор должен пройти по
        // алгоритму утилиты соединения (ListServers -> Test -> активный)
        cfgSrv.put(WebAuth.FALLBACK_SERVER_HOST, "127.0.0.1");
        cfgSrv.put(WebAuth.FALLBACK_SERVER_PORT, String.valueOf(mockPort[0]));
        javasync2.OptionsSync.setConfig(cfgSrv);
        WebServer.STATUS.serial = "76648";
        // currentMode/modeTitle отражают ТЕКУЩЕЕ состояние и сами сервер не
        // выбирают (2026-12-25: рендер страниц не должен ждать сеть) —
        // выбираем явно, как это делает поток входа через serverHost()
        WebAuth.resetResolveState();
        check("127.0.0.1".equals(WebAuth.serverHost(cfgSrv)) && WebAuth.serverPort(cfgSrv) == mockPort[0],
                "active server resolved via ListServers/Test (first server from config)");
        check("server".equals(WebAuth.currentMode()), "currentMode server after resolution");
        check(WebAuth.modeTitle().indexOf("сервер приложений") > 0, "modeTitle shows server mode");
        WebAuth.AuthResult via = WebAuth.login("Прокофьев Д.В.", "parolOK", "10.9.9.9");
        check(via.ok && "server".equals(via.mode) && "Оператор".equals(via.role) && !via.admin,
                "login via resolved server ok (mode=server)");
        check(gotBody[0], "mock received decoded cyrillic user, password and serial");
        WebAuth.AuthResult viad = WebAuth.login("Прокофьев Д.В.", "wrongpass", "10.9.9.9");
        check(!viad.ok && "server".equals(viad.mode)
                && viad.error.indexOf("Неверный логин или пароль") == 0,
                "server deny passes reason to page");
        // сервер доступен, но отказал локальному логину — работает локальный вход
        WebAuth.AuthResult viaLocal = WebAuth.login("admin", "admin", "10.9.9.6");
        check(viaLocal.ok && "local".equals(viaLocal.mode) && viaLocal.admin,
                "server deny for admin/admin falls back to local admin");

        // активный сервер умер — вход сам переключается по списку серверов
        // и повторяет проверку на живом
        java.util.HashMap dead = new java.util.HashMap();
        dead.put("ID", "9");
        dead.put("IP", "127.0.0.1");
        dead.put("Port", "1");
        dead.put("Online", "1");
        dead.put("Active", "1");
        dead.put("AccessTime", "1000");
        javasync2.OptionsSync.setServer(dead);
        WebAuth.AuthResult switched = WebAuth.login("Прокофьев Д.В.", "parolOK", "10.9.9.5");
        check(switched.ok && "server".equals(switched.mode),
                "dead active server -> switch by server list -> retry ok");
        check("127.0.0.1".equals(WebAuth.serverHost(cfgSrv)) && WebAuth.serverPort(cfgSrv) == mockPort[0],
                "active server is the live one again");

        // оба сервера из конфига недоступны — откат к локальным с честной причиной
        cfgSrv.put(WebAuth.FALLBACK_SERVER_HOST, "127.0.0.1");
        cfgSrv.put(WebAuth.FALLBACK_SERVER_PORT, "1");
        cfgSrv.put(WebAuth.RESERVE_SERVER_HOST, "127.0.0.1");
        cfgSrv.put(WebAuth.RESERVE_SERVER_PORT, "2");
        javasync2.OptionsSync.setServer(null);
        WebAuth.resetResolveState();
        WebAuth.AuthResult fall = WebAuth.login("Прокофьев Д.В.", "parolOK", "10.9.9.8");
        check(!fall.ok && fall.error.indexOf("не ответили") > 0,
                "both servers down -> local fallback with honest reason");

        // выключение ключом
        cfgSrv.put(WebAuth.CFG_VIA_SERVER, "0");
        javasync2.OptionsSync.setConfig(cfgSrv);
        check(!WebAuth.viaServerEnabled(), "viaServer disabled by WebAuthViaServer:0");
        WebAuth.AuthResult viaOff = WebAuth.login("Прокофьев Д.В.", "parolOK", "10.9.9.7");
        check(!viaOff.ok && viaOff.error.indexOf("WebAuthViaServer:0") > 0,
                "deny names WebAuthViaServer:0 as the reason");
        mock.stop(0);

        // --- страницы web не блокируются на выборе активного сервера (2026-12-25):
        // на машине разработчика серверы приложений из Sync.config недоступны
        // (MES1:8080 за firewall) — страница входа при каждом GET /login
        // синхронно ждала сетевые таймауты Connection.TestServers. Рендер
        // (modeTitle/modeTitleEn/currentMode/loginPage) использует ТЕКУЩЕЕ
        // состояние (serverHostCurrent), выбор сервера — только фоном при
        // старте web (startResolveAsync) и в потоке входа. Серверы ниже —
        // «чёрные дыры» (SYN тонет): если рендер вновь начнёт выбирать
        // сервер, лимит 5 с поймает регресс на любой сетевой конфигурации.
        java.util.LinkedHashMap cfgBlackhole = new java.util.LinkedHashMap();
        cfgBlackhole.put(WebAuth.FALLBACK_SERVER_HOST, "10.255.255.1");
        cfgBlackhole.put(WebAuth.FALLBACK_SERVER_PORT, "8080");
        cfgBlackhole.put(WebAuth.RESERVE_SERVER_HOST, "192.0.2.55");
        cfgBlackhole.put(WebAuth.RESERVE_SERVER_PORT, "8080");
        javasync2.OptionsSync.setConfig(cfgBlackhole);
        javasync2.OptionsSync.setServer(null);
        WebAuth.resetResolveState();
        long tRender = System.currentTimeMillis();
        check(WebAuth.modeTitle().indexOf("Локальные пользователи") >= 0,
                "modeTitle shows local mode before server is selected");
        check(System.currentTimeMillis() - tRender < 5000,
                "modeTitle does not wait for server selection timeouts");
        tRender = System.currentTimeMillis();
        check(WebAuth.modeTitleEn().indexOf("local users") >= 0,
                "modeTitleEn shows local mode without server selection");
        check(System.currentTimeMillis() - tRender < 5000,
                "modeTitleEn does not wait for server selection timeouts");
        check(WebAuth.currentMode().equals("local"),
                "currentMode is local while no server selected");
        check(WebAuth.missingAuthKeysCurrentEn().indexOf("not selected yet") >= 0,
                "missingAuthKeysCurrentEn explains unselected server without network");
        tRender = System.currentTimeMillis();
        String lpBlackhole = WebHandlers.loginPage(null, null);
        check(lpBlackhole.indexOf("login-card") >= 0
                && System.currentTimeMillis() - tRender < 5000,
                "login page renders fast on unreachable application servers");
        check(lpBlackhole.indexOf("Локальные пользователи") >= 0,
                "login page shows local users note before server is selected");
        javasync2.OptionsSync.setConfig(null);
        WebAuth.resetResolveState();

        System.out.println(failed == 0 ? "WEBAUTH TESTS PASSED" : ("WEBAUTH TESTS FAILED: " + failed));
        System.exit(failed == 0 ? 0 : 1);
    }

    static void check(boolean cond, String name) {
        System.out.println((cond ? "[OK] " : "[FAIL] ") + name);
        if (!cond) {
            failed++;
        }
    }
}
