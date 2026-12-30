package web;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Smoke-тест web-интерфейса: запускает сервер и проверяет маршруты.
 * Запуск: java -cp build/classes web.WebSmokeTest
 */
public class WebSmokeTest {

    public static void main(String[] args) throws Exception {
        // конфиг: включён, порт 18080
        LinkedHashMap conf = new LinkedHashMap();
        conf.put(WebServer.PARAM_ENABLED, "1");
        conf.put(WebServer.PARAM_PORT, "18080");
        javasync2.OptionsSync.setConfig(conf);

        // состояние клиента
        WebServer.STATUS.id = "TEST-ID";
        WebServer.STATUS.serial = "SER123";
        WebServer.STATUS.ip = "127.0.0.1";
        WebServer.STATUS.serverIP = "192.168.0.1";
        WebServer.STATUS.serverPort = 8081;
        WebServer.STATUS.version = "1.0-test";
        WebServer.STATUS.log("INFO", "smoke test line");

        WebServer.start();
        if (!WebServer.started) {
            System.out.println("FAIL: server not started");
            System.exit(1);
        }
        Thread.sleep(300);

        String base = "http://127.0.0.1:18080";
        // 1. health без сессии
        String health = get(base + "/api/health", null);
        System.out.println("health: " + health);
        check(health.contains("\"ok\":true"), "health ok");

        // 2. / без сессии -> redirect to /login
        int code = getCode(base + "/", null);
        System.out.println("/ no session: " + code);
        check(code == 302, "redirect to login");

        // 3. /api/status без сессии -> 401
        code = getCode(base + "/api/status", null);
        System.out.println("api/status no session: " + code);
        check(code == 401, "status unauthorized");

        // 4. login page
        String login = get(base + "/login", null);
        check(login.contains("login-card"), "login page renders");
        check(login.contains("login-mode"), "login page shows auth mode");
        check(login.contains("Локальные пользователи: admin, operator"), "login local users note");
        // заголовок входа — серийный номер установки вместо названия программы
        check(login.contains("<title>Установка № SER123 — вход</title>"), "login title shows serial");
        check(login.contains("<div class=\"login-logo\">Установка № SER123</div>"), "login header shows serial");
        check(login.indexOf("JavaSync2") < 0, "login page has no program name");

        // 5. login POST
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("username", "admin");
        form.put("password", "admin");
        form.put("next", "/");
        String cookie = postForm(base + "/login", form);
        check(cookie != null, "login accepted");
        System.out.println("cookie: " + cookie);

        // 6. dashboard
        String dash = get(base + "/", cookie);
        System.out.println("dashboard len: " + dash.length());
        check(dash.contains("Обзор"), "dashboard title");
        check(dash.contains("TEST-ID"), "dashboard id");
        check(dash.contains("192.168.0.1:8081"), "dashboard server");
        check(dash.contains(">admin</span>"), "topbar shows username");
        check(dash.indexOf("%USERNAME%") < 0, "no username placeholder left");
        check(dash.contains("<span class=\"badge badge-error\">Остановлены</span>"), "sync state badge rendered");
        // серийный номер установки на основной странице и в панели
        check(dash.contains(">№ SER123</div>"), "dashboard serial card");
        check(dash.contains("Серийный номер установки"), "dashboard serial label");
        check(dash.contains("установка № SER123"), "topbar shows serial");

        // 7. files
        String files = get(base + "/files", cookie);
        check(files.contains("Файлы"), "files page");

        // 8. config
        String config = get(base + "/config", cookie);
        check(config.contains("Конфигурация"), "config page");
        check(config.contains("WebPort"), "config shows WebPort");

        // 9. log
        String log = get(base + "/log", cookie);
        check(log.contains("smoke test line"), "log page has event");

        // 9a. «Файлы набора» (/setupfiles): страница рендерится; в стенде
        //     нет ни выбранного сервера, ни кэша машины — страница честно
        //     сообщает о недоступности данных; POST /setupfiles/write
        //     администратору возвращает редирект с сообщением об ошибке
        //     (кэш машины пуст), а не 500
        String setupPage = get(base + "/setupfiles", cookie);
        check(setupPage.contains("Файлы набора"), "setupfiles page renders");
        check(setupPage.contains("Сервер приложений не выбран") || setupPage.contains("кэш машины пуст"),
                "setupfiles page explains missing context");
        String[] setupWrite = postFormLocation(base + "/setupfiles/write", new LinkedHashMap<String, String>(), cookie);
        check(setupWrite[0].equals("302") && setupWrite[1].contains("/setupfiles?err="),
                "setupfiles write redirects with error (no machine cache)");

        // 10. css доступен и без сессии (страница входа со стилями)
        //     и с правильным MIME text/css (иначе Chrome блокирует стили)
        String[] cssResp = getWithContentType(base + "/static/style.css", null);
        check(cssResp[0].contains("--bg"), "css served without session");
        check(cssResp[1].startsWith("text/css"), "css served with text/css mime");

        // 11. wrong password
        Map<String, String> bad = new LinkedHashMap<String, String>();
        bad.put("username", "admin");
        bad.put("password", "WRONG");
        bad.put("next", "/");
        String badCookie = postForm(base + "/login", bad);
        check(badCookie == null, "wrong password rejected");

        // 12. server page
        WebServer.STATUS.log("SERVER", "Выбран сервер синхронизации 192.168.0.1:8081",
                "Sync server selected: 192.168.0.1:8081");
        String serverPage = get(base + "/server", cookie);
        check(serverPage.contains("Сервер синхронизации"), "server page title");
        check(serverPage.contains("Лог подключения"), "server page has connection log");
        check(serverPage.contains("192.168.0.1"), "server page selected ip");

        // 13. api server
        String apiServer = get(base + "/api/server", cookie);
        check(apiServer.contains("\"ip\""), "api server json");

        // 14. monitor resources
        check(dash.contains("Ресурсы ПК и процесса"), "dashboard has resources panel");
        check(dash.contains("CPU системы"), "dashboard has cpu row");
        String status = get(base + "/api/status", cookie);
        check(status.contains("\"monitor\":"), "api status has monitor");
        check(status.contains("\"cpu_system\""), "api status monitor cpu");
        check(status.contains("\"ram_used_pct\""), "api status monitor ram");
        check(status.contains("\"heap_used_mb\""), "api status monitor heap");

        // 15. settings page (admin)
        String settings = get(base + "/settings", cookie);
        check(settings.contains("Настройки программы"), "settings page title");
        check(settings.contains("Сохранить на сервер"), "settings save button");
        check(settings.contains("MySQL"), "settings mentions MySQL");

        // 16. settings page (operator, readonly)
        Map<String, String> opForm = new LinkedHashMap<String, String>();
        opForm.put("username", "operator");
        opForm.put("password", "operator");
        opForm.put("next", "/");
        String opCookie = postForm(base + "/login", opForm);
        check(opCookie != null, "operator login");
        String opSettings = get(base + "/settings", opCookie);
        check(opSettings.contains("Настройки программы"), "settings page for operator");
        check(opSettings.contains("Администратору"), "settings readonly note for operator");

        // 17. theme
        String css2 = get(base + "/static/style.css", cookie);
        check(css2.contains("[data-theme=\"dark\"]"), "css has dark theme");
        check(css2.contains("[data-theme=\"light\"]"), "css has light theme");
        check(get(base + "/", cookie).contains("toggleTheme"), "theme toggle button");

        // 18. /settings/save POST for operator -> 403
        int saveOp = postCode(base + "/settings/save", opCookie);
        check(saveOp == 403, "settings save forbidden for operator");

        // 19. /api/auth/me без сессии -> 401 (как в RocketBot)
        code = getCode(base + "/api/auth/me", null);
        System.out.println("api/auth/me no session: " + code);
        check(code == 401, "auth me unauthorized");

        // 20. /api/auth/me с сессией — пользователь, роль, режим
        String me = get(base + "/api/auth/me", cookie);
        System.out.println("auth me: " + me);
        check(me.contains("\"user\":\"admin\""), "auth me user");
        check(me.contains("\"admin\":true"), "auth me admin flag");
        check(me.contains("\"mode\":\"local\""), "auth me mode local");
        check(me.contains("\"role\":\""), "auth me role");

        // 21. Обзор: режим входа и состояние циклов синхронизации
        String dash2 = get(base + "/", cookie);
        check(dash2.contains("Режим входа"), "dashboard auth mode row");
        check(dash2.contains("Локальные пользователи"), "dashboard local mode");
        check(dash2.contains("Циклы синхронизации"), "dashboard sync state row");

        // 22. Настройки: кнопка перезапуска синхронизации (только админ)
        String settings2 = get(base + "/settings", cookie);
        check(settings2.contains("Перезапуск синхронизации с новыми настройками"), "settings restart panel");
        check(settings2.contains("action=\"/sync/restart\""), "settings restart form action");
        check(settings2.contains("Перезапустить синхронизацию"), "settings restart button");
        check(settings2.contains("Перезапусков из web"), "settings restarts counter");

        // 23. /sync/restart для оператора -> 403
        int restartOp = postCode(base + "/sync/restart", opCookie);
        System.out.println("sync/restart operator: " + restartOp);
        check(restartOp == 403, "sync restart forbidden for operator");

        // 24. /sync/restart для админа -> 302 (в тестовой среде без регистрации ID — restart=fail)
        String[] restartResp = postFormLocation(base + "/sync/restart", null, cookie);
        System.out.println("sync/restart admin: " + restartResp[0] + " -> " + restartResp[1]);
        check("302".equals(restartResp[0]) && restartResp[1].contains("restart="),
                "sync restart admin redirect");
        check(restartResp[1].contains("restart=fail"), "sync restart reports fail without registration");
        String settingsAfter = get(base + "/settings?restart=fail", cookie);
        check(settingsAfter.contains("Перезапуск не удался"), "settings shows restart failure");

        // 25. Вход кириллическим логином «Прокофьев Д.В.» через реальный POST:
        // в локальном режиме вход отклоняется (это не локальный пользователь),
        // но важно, что запрос разбирается без ошибок и логин приходит в консоль
        Map<String, String> cyr = new LinkedHashMap<String, String>();
        cyr.put("username", "Прокофьев Д.В.");
        cyr.put("password", "admin");
        cyr.put("next", "/");
        // захватываем консоль на время POST — подробный лог печатается в System.out
        java.io.PrintStream oldOut = System.out;
        java.io.ByteArrayOutputStream cap = new java.io.ByteArrayOutputStream();
        System.setOut(new java.io.PrintStream(cap, true, "UTF-8"));
        String[] cyrResp;
        try {
            cyrResp = postFormLocation(base + "/login", cyr, null);
        } finally {
            System.out.flush();
            System.setOut(oldOut);
        }
        System.out.println("cyrillic login: " + cyrResp[0] + " -> " + cyrResp[1]);
        check("302".equals(cyrResp[0]) && cyrResp[1].contains("/login?error="),
                "cyrillic login denied cleanly (local mode, no crash)");
        String consoleLog = cap.toString("UTF-8");
        // ждём, пока сервер допишет лог (обработчик уже завершён, но на всякий случай)
        for (int i = 0; i < 20 && consoleLog.indexOf("\\u041F") < 0; i++) {
            Thread.sleep(100);
            consoleLog = cap.toString("UTF-8");
        }
        // логин должен дойти до проверки в исходном виде (U+041F = «П»)
        check(consoleLog.indexOf("\\u041F\\u0440\\u043E\\u043A\\u043E\\u0444\\u044C\\u0435\\u0432") >= 0,
                "console log shows cyrillic login as code points");
        check(consoleLog.indexOf("POST body (") >= 0
                        && consoleLog.indexOf("password=***") >= 0,
                "console log shows raw body with masked password");
        check(consoleLog.indexOf("Login rejected") >= 0,
                "console log shows deny decision");
        check(consoleLog.indexOf("password=admin") < 0,
                "console log does not leak password value");

        // 26. Ограничение перебора: не более 8 попыток входа в минуту с одного IP
        // (до этого зафиксировано 4 попытки: admin, неверный пароль, operator,
        // кириллический логин)
        Map<String, String> badL = new LinkedHashMap<String, String>();
        badL.put("username", "admin");
        badL.put("password", "WRONG");
        badL.put("next", "/");
        String[] lastResp = null;
        for (int i = 0; i < 5; i++) {
            lastResp = postFormLocation(base + "/login", badL, null); // попытки 5..9
        }
        System.out.println("rate limit last: " + lastResp[0] + " -> " + lastResp[1]);
        String decodedLoc = java.net.URLDecoder.decode(lastResp[1], "UTF-8");
        check(lastResp[1] != null && decodedLoc.indexOf("Слишком много") >= 0,
                "login rate limit after 8 attempts per minute");

        // 27. Страница «Сервер»: панель режима выбора сервера
        String serverMode = get(base + "/server", cookie);
        check(serverMode.contains("Режим выбора сервера"), "server page has mode panel");
        check(serverMode.contains("value=\"auto\""), "server page auto radio");
        check(serverMode.contains("value=\"local\""), "server page local radio");
        check(serverMode.contains("value=\"manual\""), "server page manual radio");
        check(serverMode.contains("ServerSettings.json"), "server page mentions local storage");
        check(serverMode.contains("Применить режим"), "server page has apply button (admin)");
        check(serverMode.contains("Автоматический выбор"), "server page shows auto mode title");
        // оператору смена режима недоступна
        String opServerPage = get(base + "/server", opCookie);
        check(opServerPage.contains("Смена режима доступна Администратору"),
                "operator sees readonly mode note");

        // 28. POST /server/mode оператором -> 403
        int modeOp = postCode(base + "/server/mode", opCookie);
        System.out.println("server/mode operator: " + modeOp);
        check(modeOp == 403, "server mode change forbidden for operator");

        // 29. POST /server/mode local (админ) -> сохранение в ServerSettings.json
        Map<String, String> modeLocal = new LinkedHashMap<String, String>();
        modeLocal.put("mode", "local");
        String[] modeLocalResp = postFormLocation(base + "/server/mode", modeLocal, cookie);
        System.out.println("server/mode local: " + modeLocalResp[0] + " -> " + modeLocalResp[1]);
        check("302".equals(modeLocalResp[0]) && modeLocalResp[1].contains("/server?saved=1"),
                "mode local saved redirect");
        check(javasync2.ServerSettings.getFile().exists(), "ServerSettings.json written");
        check(javasync2.ServerSettings.MODE_LOCAL.equals(javasync2.ServerSettings.getMode()),
                "mode is local now");
        String serverLocal = get(base + "/server?saved=1", cookie);
        check(serverLocal.contains("Режим сохранён"), "server page shows saved alert");
        check(serverLocal.contains("Локальный (тестовый) сервер"), "server page shows local mode");
        // список серверов пуст -> честная пометка об автоматическом выборе
        check(serverLocal.contains("работает автоматический выбор"),
                "server page notes fallback to auto (no server list)");

        // 30. manual без доступного сервера -> ошибка валидации
        Map<String, String> modeManual = new LinkedHashMap<String, String>();
        modeManual.put("mode", "manual");
        modeManual.put("manual", "10.1.1.1:80");
        String[] modeManualResp = postFormLocation(base + "/server/mode", modeManual, cookie);
        System.out.println("server/mode manual bad: " + modeManualResp[0] + " -> " + modeManualResp[1]);
        check("302".equals(modeManualResp[0]) && modeManualResp[1].contains("/server?error="),
                "manual mode without available server rejected");

        // 31. POST /server/mode auto (админ) -> режим обратно
        Map<String, String> modeAuto = new LinkedHashMap<String, String>();
        modeAuto.put("mode", "auto");
        String[] modeAutoResp = postFormLocation(base + "/server/mode", modeAuto, cookie);
        System.out.println("server/mode auto: " + modeAutoResp[0] + " -> " + modeAutoResp[1]);
        check("302".equals(modeAutoResp[0]) && modeAutoResp[1].contains("/server?saved=1"),
                "mode auto saved redirect");
        check(javasync2.ServerSettings.MODE_AUTO.equals(javasync2.ServerSettings.getMode()),
                "mode back to auto");
        // убираем тестовый ServerSettings.json, чтобы не мешал другим запускам
        javasync2.ServerSettings.getFile().delete();

        // 32. Страница «Состояние W2200» (локальные данные цикла ScreenShotSync)
        String w2200 = get(base + "/w2200", cookie);
        check(w2200.contains("Состояние установки W2200"), "w2200 page title");
        check(w2200.contains("Камеры (распознавание экрана)"), "w2200 cameras panel");
        check(w2200.contains("Данных ещё нет"), "w2200 empty state before first cycle");
        check(w2200.contains("Скриншот ещё не снят"), "w2200 shot placeholder before first cycle");
        check(w2200.contains(">W2200</a>"), "nav has w2200 link");
        check(dash.contains("href=\"/w2200\""), "dashboard nav has w2200 link");
        int shotCode = getCode(base + "/w2200/shot.png", cookie);
        check(shotCode == 404, "w2200 shot 404 before first cycle");
        int w2200Anon = getCode(base + "/w2200", null);
        check(w2200Anon == 302, "w2200 requires session");

        // 33. Страница W2200 с данными последнего цикла (поля приватные и
        // заполняются только реальным циклом — подставляем через reflection)
        try {
            Class<?> cls = Class.forName("javasync2.ScreenShotSync");
            java.lang.reflect.Field fCh = cls.getDeclaredField("lastChambers");
            fCh.setAccessible(true);
            java.util.ArrayList rows = new java.util.ArrayList();
            HashMap r1 = new HashMap();
            r1.put("Camera", "1");
            r1.put("Status", "RUN");
            r1.put("Set", "50.0");
            r1.put("Actual", "51.2");
            r1.put("SetTemp", "50.0");
            r1.put("ActualTemp", "51.2");
            r1.put("Alarm", "WARNING");
            r1.put("DateTime", "21.12.26 12:00:00");
            rows.add(r1);
            fCh.set(null, rows);
            java.lang.reflect.Field fMs = cls.getDeclaredField("lastCycleMs");
            fMs.setAccessible(true);
            fMs.setLong(null, System.currentTimeMillis());
            java.lang.reflect.Field fT = cls.getDeclaredField("lastCycleTime");
            fT.setAccessible(true);
            fT.set(null, "21.12.26 12:00:00");
            // фейковый PNG (байты как есть): страница должна дать ссылку /w2200/shot.png
            java.lang.reflect.Field fShot = cls.getDeclaredField("lastShot");
            fShot.setAccessible(true);
            fShot.set(null, new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4});
            String w2200b = get(base + "/w2200", cookie);
            check(w2200b.contains("Камера 1"), "w2200 shows camera row");
            check(w2200b.contains("Работаем"), "w2200 run badge");
            check(w2200b.contains("badge-warn"), "w2200 warning badge class");
            check(w2200b.contains("1.2"), "w2200 diff column");
            check(w2200b.contains("/w2200/shot.png"), "w2200 shot link with data");
            String[] shotResp = getWithContentType(base + "/w2200/shot.png", cookie);
            check(shotResp[1].startsWith("image/png"), "w2200 shot served as image/png");
            String dash3 = get(base + "/", cookie);
            check(dash3.contains("Камеры W2200 работают"), "dashboard w2200 card rendered");
        } catch (Throwable t) {
            check(false, "reflection data test: " + t);
        }

        // 33a. Страница «Состояние KH7700» (локальные данные цикла
        // KH7700ShotSync — у установки KH7700 одна камера, ACTIVE/PASSIVE)
        String kh7700 = get(base + "/kh7700", cookie);
        check(kh7700.contains("Состояние установки KH7700"), "kh7700 page title");
        check(kh7700.contains("Камера (распознавание экрана"), "kh7700 camera panel");
        check(kh7700.contains("Данных ещё нет"), "kh7700 empty state before first cycle");
        check(kh7700.contains("Скриншот ещё не снят"), "kh7700 shot placeholder before first cycle");
        check(kh7700.contains(">KH7700</a>"), "nav has kh7700 link");
        check(dash.contains("href=\"/kh7700\""), "dashboard nav has kh7700 link");
        int khShotCode = getCode(base + "/kh7700/shot.png", cookie);
        check(khShotCode == 404, "kh7700 shot 404 before first cycle");
        int khAnon = getCode(base + "/kh7700", null);
        check(khAnon == 302, "kh7700 requires session");
        // с данными последнего цикла (поля приватные, заполняются только
        // реальным циклом — подставляем через reflection)
        try {
            Class<?> cls = Class.forName("javasync2.KH7700ShotSync");
            setStaticField(cls, "lastState", "ACTIVE");
            setStaticField(cls, "lastStateRu", "Измерение (ACTIVE)");
            setStaticField(cls, "lastTempText", "-4.99 C");
            setStaticField(cls, "lastTempValue", Double.valueOf(-4.99));
            setStaticField(cls, "lastDataFile", "211226-q");
            setStaticField(cls, "lastCycleMs", Long.valueOf(System.currentTimeMillis()));
            setStaticField(cls, "lastCycleTime", "21.12.26 12:00:00");
            // фейковый PNG (байты как есть): страница должна дать ссылку /kh7700/shot.png
            setStaticField(cls, "lastShot", new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4});
            String kh7700b = get(base + "/kh7700", cookie);
            check(kh7700b.contains("Измерение (ACTIVE)"), "kh7700 active badge");
            check(kh7700b.contains("Камера 1 (одна на установку)"), "kh7700 single camera row");
            check(kh7700b.contains("-4.99 C"), "kh7700 temp shown");
            check(kh7700b.contains("211226-q"), "kh7700 data file shown");
            check(kh7700b.contains("/kh7700/shot.png"), "kh7700 shot link with data");
            String[] khShotResp = getWithContentType(base + "/kh7700/shot.png", cookie);
            check(khShotResp[1].startsWith("image/png"), "kh7700 shot served as image/png");
            String dash4 = get(base + "/", cookie);
            check(dash4.contains("Камера KH7700"), "dashboard kh7700 card rendered");
            check(dash4.contains("Измерение"), "dashboard kh7700 card state");
        } catch (Throwable t) {
            check(false, "kh7700 reflection data test: " + t);
        }
        // PASSIVE: состояние ожидания без значений
        try {
            Class<?> cls = Class.forName("javasync2.KH7700ShotSync");
            setStaticField(cls, "lastState", "PASSIVE");
            setStaticField(cls, "lastStateRu", "Ожидание (PASSIVE)");
            setStaticField(cls, "lastTempText", "");
            setStaticField(cls, "lastDataFile", "");
            String kh7700c = get(base + "/kh7700", cookie);
            check(kh7700c.contains("Ожидание (PASSIVE)"), "kh7700 passive badge");
            String dash5 = get(base + "/", cookie);
            check(dash5.contains("Ожидание"), "dashboard kh7700 passive card");
        } catch (Throwable t) {
            check(false, "kh7700 passive reflection test: " + t);
        }

        // 33b. Страница «Состояние TTS-100» (локальные данные цикла
        // TTSShotSync — ДВЕ камеры: первая сверху, вторая снизу, статус по
        // сообщению панели)
        String tts100 = get(base + "/tts100", cookie);
        check(tts100.contains("Состояние установки TTS-100"), "tts100 page title");
        check(tts100.contains("Сообщение статуса"), "tts100 message column");
        check(tts100.contains("Данных ещё нет"), "tts100 empty state before first cycle");
        check(tts100.contains("Скриншот ещё не снят"), "tts100 shot placeholder before first cycle");
        check(tts100.contains(">TTS-100</a>"), "nav has tts100 link");
        check(dash.contains("href=\"/tts100\""), "dashboard nav has tts100 link");
        int ttsShotCode = getCode(base + "/tts100/shot.png", cookie);
        check(ttsShotCode == 404, "tts100 shot 404 before first cycle");
        int ttsAnon = getCode(base + "/tts100", null);
        check(ttsAnon == 302, "tts100 requires session");
        // с данными последнего цикла (поля приватные, заполняются только
        // реальным циклом — подставляем через reflection)
        try {
            Class<?> cls = Class.forName("javasync2.TTSShotSync");
            java.util.List cams = new java.util.ArrayList();
            HashMap cam1 = new HashMap();
            cam1.put("Camera", "1");
            cam1.put("State", "RUN");
            cam1.put("StateRu", "Работаем");
            cam1.put("Message", "Soaking.... Soak time left: 214");
            cam1.put("TempText", "79.98");
            cam1.put("TempValue", "79.98");
            cam1.put("Alarm", "OK");
            cam1.put("DateTime", "22.12.26 12:41:00");
            HashMap cam2 = new HashMap();
            cam2.put("Camera", "2");
            cam2.put("State", "IDLE");
            cam2.put("StateRu", "Тест завершён (ожидание)");
            cam2.put("Message", "Idle");
            cam2.put("TempText", "24.58");
            cam2.put("TempValue", "24.58");
            cam2.put("Alarm", "OK");
            cam2.put("DateTime", "22.12.26 12:41:00");
            cams.add(cam1);
            cams.add(cam2);
            setStaticField(cls, "lastCameras", cams);
            setStaticField(cls, "lastHasError", Boolean.FALSE);
            setStaticField(cls, "lastCycleMs", Long.valueOf(System.currentTimeMillis()));
            setStaticField(cls, "lastCycleTime", "22.12.26 12:41:00");
            setStaticField(cls, "lastShot", new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4});
            String ttsb = get(base + "/tts100", cookie);
            check(ttsb.contains("Работаем (RUN)"), "tts100 run badge");
            check(ttsb.contains("Тест завершён (Idle)"), "tts100 idle badge");
            check(ttsb.contains("Soaking.... Soak time left: 214"), "tts100 cam1 message");
            check(ttsb.contains(">Idle<"), "tts100 cam2 message");
            check(ttsb.contains("79.98"), "tts100 cam1 temp");
            check(ttsb.contains("24.58"), "tts100 cam2 temp");
            check(ttsb.contains("(верхняя)"), "tts100 cam1 position");
            check(ttsb.contains("(нижняя)"), "tts100 cam2 position");
            check(ttsb.contains("/tts100/shot.png"), "tts100 shot link with data");
            String[] ttsShotResp = getWithContentType(base + "/tts100/shot.png", cookie);
            check(ttsShotResp[1].startsWith("image/png"), "tts100 shot served as image/png");
            String dash6 = get(base + "/", cookie);
            check(dash6.contains("Камеры TTS-100"), "dashboard tts100 card rendered");
            check(dash6.contains("1 из 2"), "dashboard tts100 card counters");
        } catch (Throwable t) {
            check(false, "tts100 reflection data test: " + t);
        }
        // ERROR: карточка и страница показывают ошибку
        try {
            Class<?> cls = Class.forName("javasync2.TTSShotSync");
            java.util.List camsErr = new java.util.ArrayList();
            HashMap cam1e = new HashMap();
            cam1e.put("Camera", "1");
            cam1e.put("State", "ERROR");
            cam1e.put("StateRu", "ОШИБКА");
            cam1e.put("Message", "Error: communication timeout");
            cam1e.put("TempText", "");
            cam1e.put("Alarm", "ERROR: Error: communication timeout");
            cam1e.put("DateTime", "22.12.26 12:45:00");
            camsErr.add(cam1e);
            setStaticField(cls, "lastCameras", camsErr);
            setStaticField(cls, "lastHasError", Boolean.TRUE);
            String ttsc = get(base + "/tts100", cookie);
            check(ttsc.contains("ОШИБКА"), "tts100 error badge");
            check(ttsc.contains("communication timeout"), "tts100 error message shown");
            String dash7 = get(base + "/", cookie);
            check(dash7.contains("Камеры TTS-100, ошибок: 1"), "dashboard tts100 error card");
        } catch (Throwable t) {
            check(false, "tts100 error reflection test: " + t);
        }
        // NOT_VISIBLE: панели камер не видны, окно найдено по титулу
        // «Temperature Test» — обе камеры «Стоим (камеры не видны)»
        try {
            Class<?> cls = Class.forName("javasync2.TTSShotSync");
            java.util.List camsNv = new java.util.ArrayList();
            HashMap cam1n = new HashMap();
            cam1n.put("Camera", "1");
            cam1n.put("State", "NOT_VISIBLE");
            cam1n.put("StateRu", "Стоим (камеры не видны)");
            cam1n.put("Message", "панель камеры не видна (окно Temperature Test)");
            cam1n.put("TempText", "");
            cam1n.put("Alarm", "OK");
            cam1n.put("DateTime", "22.12.26 12:50:00");
            HashMap cam2n = new HashMap();
            cam2n.put("Camera", "2");
            cam2n.put("State", "NOT_VISIBLE");
            cam2n.put("StateRu", "Стоим (камеры не видны)");
            cam2n.put("Message", "панель камеры не видна (окно Temperature Test)");
            cam2n.put("TempText", "");
            cam2n.put("Alarm", "OK");
            cam2n.put("DateTime", "22.12.26 12:50:00");
            camsNv.add(cam1n);
            camsNv.add(cam2n);
            setStaticField(cls, "lastCameras", camsNv);
            setStaticField(cls, "lastHasError", Boolean.FALSE);
            String ttsn = get(base + "/tts100", cookie);
            check(ttsn.contains("Стоим (камеры не видны)"), "tts100 not-visible badge");
            check(ttsn.contains("панель камеры не видна"), "tts100 not-visible message shown");
        } catch (Throwable t) {
            check(false, "tts100 not-visible reflection test: " + t);
        }

        // 33c. Страница «Состояние W-5250S» (локальные данные цикла
        // W5250ShotSync — старт/стоп установки Saunders W-5250S Plater
        // по строке статуса окна)
        String w5250 = get(base + "/w5250", cookie);
        check(w5250.contains("Состояние установки W-5250S"), "w5250 page title");
        check(w5250.contains("Сообщение статуса"), "w5250 message column");
        check(w5250.contains("Данных ещё нет"), "w5250 empty state before first cycle");
        check(w5250.contains("Скриншот ещё не снят"), "w5250 shot placeholder before first cycle");
        check(w5250.contains(">W-5250S</a>"), "nav has w5250 link");
        check(dash.contains("href=\"/w5250\""), "dashboard nav has w5250 link");
        int w5250ShotCode = getCode(base + "/w5250/shot.png", cookie);
        check(w5250ShotCode == 404, "w5250 shot 404 before first cycle");
        int w5250Anon = getCode(base + "/w5250", null);
        check(w5250Anon == 302, "w5250 requires session");
        // с данными последнего цикла (поля приватные, заполняются только
        // реальным циклом — подставляем через reflection)
        try {
            Class<?> cls = Class.forName("javasync2.W5250ShotSync");
            setStaticField(cls, "lastState", "RUN");
            setStaticField(cls, "lastStateRu", "Работаем (измерение)");
            setStaticField(cls, "lastMode", "MEASURE");
            setStaticField(cls, "lastMessage", "Measuring...");
            setStaticField(cls, "lastCycleMs", Long.valueOf(System.currentTimeMillis()));
            setStaticField(cls, "lastCycleTime", "29.12.26 17:10:00");
            setStaticField(cls, "lastShot", new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4});
            String w5250b = get(base + "/w5250", cookie);
            check(w5250b.contains("Работаем (RUN)"), "w5250 run badge");
            check(w5250b.contains("Measuring..."), "w5250 status message shown");
            check(w5250b.contains("W-5250S (одна на установку)"), "w5250 single row");
            check(w5250b.contains("/w5250/shot.png"), "w5250 shot link with data");
            String[] w5250ShotResp = getWithContentType(base + "/w5250/shot.png", cookie);
            check(w5250ShotResp[1].startsWith("image/png"), "w5250 shot served as image/png");
            String dash8 = get(base + "/", cookie);
            check(dash8.contains("Установка W-5250S"), "dashboard w5250 card rendered");
            check(dash8.contains("Работаем (измерение)"), "dashboard w5250 card state");
            // STOP: карточка и страница показывают «Стоим»
            setStaticField(cls, "lastState", "STOP");
            setStaticField(cls, "lastStateRu", "Стоим (Ready)");
            setStaticField(cls, "lastMode", "");
            setStaticField(cls, "lastMessage", "Ready");
            String w5250c = get(base + "/w5250", cookie);
            check(w5250c.contains("Стоим (STOP)"), "w5250 stop badge");
            String dash9 = get(base + "/", cookie);
            check(dash9.contains("Стоим (Ready)"), "dashboard w5250 stop card");
        } catch (Throwable t) {
            check(false, "w5250 reflection data test: " + t);
        }

        // 33d. Страница «Состояние KH2200» (локальные данные цикла
        // KH2200ShotSync — старт/стоп установки Kolinker KH2000/KH2200
        // Ion Etching System по зелёным полосам прогресса шагов процесса)
        String kh2200 = get(base + "/kh2200", cookie);
        check(kh2200.contains("Состояние установки KH2200"), "kh2200 page title");
        check(kh2200.contains("Данных ещё нет"), "kh2200 empty state before first cycle");
        check(kh2200.contains("Скриншот ещё не снят"), "kh2200 shot placeholder before first cycle");
        check(kh2200.contains(">KH2200</a>"), "nav has kh2200 link");
        check(dash.contains("href=\"/kh2200\""), "dashboard nav has kh2200 link");
        int kh2200ShotCode = getCode(base + "/kh2200/shot.png", cookie);
        check(kh2200ShotCode == 404, "kh2200 shot 404 before first cycle");
        int kh2200Anon = getCode(base + "/kh2200", null);
        check(kh2200Anon == 302, "kh2200 requires session");
        // с данными последнего цикла (поля приватные, заполняются только
        // реальным циклом — подставляем через reflection)
        try {
            Class<?> cls = Class.forName("javasync2.KH2200ShotSync");
            setStaticField(cls, "lastState", "RUN");
            setStaticField(cls, "lastStateRu", "Работаем");
            setStaticField(cls, "lastCycleMs", Long.valueOf(System.currentTimeMillis()));
            setStaticField(cls, "lastCycleTime", "30.12.26 22:30:00");
            setStaticField(cls, "lastShot", new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4});
            String kh2200b = get(base + "/kh2200", cookie);
            check(kh2200b.contains("Работаем (RUN)"), "kh2200 run badge");
            check(kh2200b.contains("KH2200 (одна на установку)"), "kh2200 single row");
            check(kh2200b.contains("/kh2200/shot.png"), "kh2200 shot link with data");
            String[] kh2200ShotResp = getWithContentType(base + "/kh2200/shot.png", cookie);
            check(kh2200ShotResp[1].startsWith("image/png"), "kh2200 shot served as image/png");
            String dash10 = get(base + "/", cookie);
            check(dash10.contains("Установка KH2200"), "dashboard kh2200 card rendered");
            check(dash10.contains("Работаем"), "dashboard kh2200 card state");
            // STOP: карточка и страница показывают «Стоим»
            setStaticField(cls, "lastState", "STOP");
            setStaticField(cls, "lastStateRu", "Стоим");
            String kh2200c = get(base + "/kh2200", cookie);
            check(kh2200c.contains("Стоим (STOP)"), "kh2200 stop badge");
            String dash11 = get(base + "/", cookie);
            check(dash11.contains("Установка KH2200"), "dashboard kh2200 stop card");
        } catch (Throwable t) {
            check(false, "kh2200 reflection data test: " + t);
        }

        // 34. Файлы: скачивание из настроенных каталогов и загрузка в
        // SetupFileDirectory (белый список расширений, только админ)
        try {
            // временные каталоги подменяем через ClassConstants.set_Options
            File tmpRoot = new File(System.getProperty("java.io.tmpdir"),
                    "js_smoke_files_" + System.currentTimeMillis());
            File setupDir = new File(tmpRoot, "setup");
            File runDir = new File(tmpRoot, "run");
            File archDir = new File(tmpRoot, "archive");
            setupDir.mkdirs();
            runDir.mkdirs();
            archDir.mkdirs();
            // файл в RunFileDirectory (разрешённое расширение) и в архиве (zip)
            byte[] sample = new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
            FileOutputStream wr = new FileOutputStream(new File(runDir, "measure.mdb"));
            wr.write(sample);
            wr.close();
            FileOutputStream wr2 = new FileOutputStream(new File(archDir, "2026-12-22.zip"));
            wr2.write(sample);
            wr2.close();
            // запрещённое расширение
            FileOutputStream wr3 = new FileOutputStream(new File(runDir, "virus.exe"));
            wr3.write(sample);
            wr3.close();
            HashMap opts = new HashMap();
            opts.put("RunFileDirectory", runDir.getPath());
            opts.put("SetupFileDirectory", setupDir.getPath());
            opts.put("ArchiveLocalDirectory", archDir.getPath());
            javasync2.ClassConstants.set_Options(opts);

            // страница: все настроенные каталоги в переключателях
            String files2 = get(base + "/files", cookie);
            check(files2.contains("Очередь измерений"), "files page run dir tab");
            check(files2.contains("Настройки/профили"), "files page setup dir tab");
            check(files2.contains("Локальный архив"), "files page archive dir tab");
            check(files2.contains("Калибровки") == false, "files page hides unconfigured dirs");
            // кнопка скачивания у разрешённого файла
            check(files2.contains("/files/download?dir=RunFileDirectory&amp;name=measure.mdb"),
                    "files page download link for .mdb");

            // скачивание: содержимое и заголовки
            String[] dl = getWithHeaders(base + "/files/download?dir=RunFileDirectory&name=measure.mdb", cookie);
            check("200".equals(dl[0]), "download allowed ext returns 200");
            check(dl[3] != null && dl[3].startsWith("attachment;"), "download has Content-Disposition");
            check("application/octet-stream".equals(dl[2]), "download octet-stream for mdb");
            // скачивание запрещённого расширения
            int exeCode = getCode(base + "/files/download?dir=RunFileDirectory&name=virus.exe", cookie);
            check(exeCode == 400, "download forbidden ext rejected");
            // путь-обход
            int hackCode = getCode(base + "/files/download?dir=RunFileDirectory&name=../run/measure.mdb", cookie);
            check(hackCode == 400, "download path traversal rejected");
            // несуществующий файл
            int nfCode = getCode(base + "/files/download?dir=RunFileDirectory&name=nope.mdb", cookie);
            check(nfCode == 404, "download missing file 404");
            // без сессии
            int anonCode = getCode(base + "/files/download?dir=RunFileDirectory&name=measure.mdb", null);
            check(anonCode == 302, "download requires session");
            // zip из архива
            String[] zip = getWithHeaders(base + "/files/download?dir=ArchiveLocalDirectory&name=2026-12-22.zip", cookie);
            check("200".equals(zip[0]) && "application/zip".equals(zip[2]), "download zip from archive");

            // загрузка в SetupFileDirectory (multipart как браузер)
            String boundary = "----smoke" + System.currentTimeMillis();
            java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
            body.write(("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"new-setup.qcc\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8"));
            body.write(sample);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
            String[] upResp = postMultipartLocation(base + "/files/upload?dir=SetupFileDirectory",
                    body.toByteArray(), boundary, cookie);
            check("302".equals(upResp[0]) && upResp[1].contains("/files?dir=SetupFileDirectory&upmsg="),
                    "upload redirects to files page with message");
            File saved = new File(setupDir, "new-setup.qcc");
            check(saved.isFile(), "uploaded file written to SetupFileDirectory");
            check(bytesEq(sample, saved), "uploaded file content matches");
            // повторная загрузка того же имени — перезапись
            body.reset();
            body.write(("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"new-setup.qcc\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8"));
            body.write(new byte[]{9, 9, 9});
            body.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
            postMultipartLocation(base + "/files/upload?dir=SetupFileDirectory",
                    body.toByteArray(), boundary, cookie);
            check(bytesEq(new byte[]{9, 9, 9}, saved), "upload overwrites existing file");
            // загрузка запрещённого расширения — отклоняется
            body.reset();
            body.write(("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"bad.exe\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8"));
            body.write(sample);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
            String[] badUp = postMultipartLocation(base + "/files/upload?dir=SetupFileDirectory",
                    body.toByteArray(), boundary, cookie);
            String upMsg = java.net.URLDecoder.decode(
                    badUp[1].substring(badUp[1].indexOf("upmsg=") + 6), "UTF-8");
            check(upMsg.contains("не входит в список разрешённых"),
                    "upload forbidden ext rejected with message");
            check(!new File(setupDir, "bad.exe").isFile(), "forbidden ext not written");
            // оператору загрузка запрещена
            int opUp = postMultipartCode(base + "/files/upload?dir=SetupFileDirectory",
                    body.toByteArray(), boundary, opCookie);
            check(opUp == 403, "upload forbidden for operator");
            // скачивание загруженного профиля
            String[] dl2 = getWithHeaders(base + "/files/download?dir=SetupFileDirectory&name=new-setup.qcc", cookie);
            check("200".equals(dl2[0]), "uploaded setup file downloadable");

            // чистим временные каталоги и возвращаем опции
            deleteRec(runDir);
            deleteRec(setupDir);
            deleteRec(archDir);
            deleteRec(tmpRoot);
            javasync2.ClassConstants.set_Options(null);
        } catch (Throwable t) {
            check(false, "file transfer tests: " + t);
        }

        System.out.println("ALL CHECKS DONE");
        WebServer.stop();
        System.exit(0);
    }

    static boolean bytesEq(byte[] a, File f) throws Exception {
        if (!f.isFile() || f.length() != a.length) {
            return false;
        }
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            byte[] b = new byte[a.length];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) {
                    break;
                }
                off += n;
            }
            for (int i = 0; i < a.length; i++) {
                if (a[i] != b[i]) {
                    return false;
                }
            }
            return off == a.length;
        } finally {
            in.close();
        }
    }

    static void deleteRec(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        if (f.isDirectory()) {
            File[] c = f.listFiles();
            if (c != null) {
                for (int i = 0; i < c.length; i++) {
                    deleteRec(c[i]);
                }
            }
        }
        f.delete();
    }

    /** POST multipart: [код, Location]. */
    static String[] postMultipartLocation(String url, byte[] body, String boundary, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setInstanceFollowRedirects(false);
        con.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        con.getOutputStream().write(body);
        con.getOutputStream().close();
        int code = con.getResponseCode();
        String loc = con.getHeaderField("Location");
        con.disconnect();
        return new String[]{String.valueOf(code), loc == null ? "" : loc};
    }

    /** POST multipart: код ответа. */
    static int postMultipartCode(String url, byte[] body, String boundary, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setInstanceFollowRedirects(false);
        con.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        con.getOutputStream().write(body);
        con.getOutputStream().close();
        int code = con.getResponseCode();
        con.disconnect();
        return code;
    }

    /** GET бинарный: [код, тело-байты, Content-Type, Content-Disposition]. */
    static String[] getWithHeaders(String url, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setInstanceFollowRedirects(false);
        con.connect();
        int code = con.getResponseCode();
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        java.io.InputStream is = con.getInputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) {
            body.write(buf, 0, n);
        }
        is.close();
        String ct = con.getHeaderField("Content-Type");
        String cd = con.getHeaderField("Content-Disposition");
        con.disconnect();
        return new String[]{String.valueOf(code), new String(body.toByteArray(), "UTF-8"),
            ct == null ? "" : ct, cd == null ? "" : cd};
    }

    static int postCode(String url, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setInstanceFollowRedirects(false);
        con.getOutputStream().write("x=1".getBytes("UTF-8"));
        con.getOutputStream().close();
        int code = con.getResponseCode();
        con.disconnect();
        return code;
    }

    static void check(boolean cond, String name) {
        System.out.println((cond ? "[OK] " : "[FAIL] ") + name);
        if (!cond) {
            System.exit(1);
        }
    }

    /** Запись значения в private static-поле (данные «последнего цикла»). */
    static void setStaticField(Class<?> cls, String name, Object value) throws Exception {
        java.lang.reflect.Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, value);
    }

    static String get(String url, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setInstanceFollowRedirects(false);
        con.connect();
        BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), "UTF-8"));
        StringBuffer b = new StringBuffer();
        String line;
        while ((line = r.readLine()) != null) {
            b.append(line).append('\n');
        }
        r.close();
        con.disconnect();
        return b.toString();
    }

    /** GET: [тело, Content-Type]. */
    static String[] getWithContentType(String url, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setInstanceFollowRedirects(false);
        con.connect();
        BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), "UTF-8"));
        StringBuffer b = new StringBuffer();
        String line;
        while ((line = r.readLine()) != null) {
            b.append(line).append('\n');
        }
        r.close();
        String ct = con.getContentType();
        con.disconnect();
        return new String[]{b.toString(), ct == null ? "" : ct};
    }

    static int getCode(String url, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setInstanceFollowRedirects(false);
        con.connect();
        int code = con.getResponseCode();
        con.disconnect();
        return code;
    }

    static String postForm(String url, Map<String, String> form) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setInstanceFollowRedirects(false);
        StringBuffer body = new StringBuffer();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (body.length() > 0) {
                body.append('&');
            }
            body.append(java.net.URLEncoder.encode(e.getKey(), "UTF-8"))
                    .append('=').append(java.net.URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        con.getOutputStream().write(body.toString().getBytes("UTF-8"));
        con.getOutputStream().close();
        int code = con.getResponseCode();
        Map<String, java.util.List<String>> headers = con.getHeaderFields();
        String cookie = null;
        java.util.List<String> setc = headers.get("Set-Cookie");
        if (setc == null) { setc = headers.get("Set-cookie"); }
        if (setc != null) {
            for (int i = 0; i < setc.size(); i++) {
                String c = setc.get(i);
                if (c != null && c.startsWith(WebSessions.COOKIE + "=") && !c.contains("Max-Age=0")) {
                    cookie = c.split(";")[0];
                }
            }
        }
        con.disconnect();
        return cookie;
    }

    /** POST формы (или пустого тела) с cookie: [код ответа, Location]. */
    static String[] postFormLocation(String url, Map<String, String> form, String cookie) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setInstanceFollowRedirects(false);
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        StringBuffer body = new StringBuffer();
        if (form != null) {
            for (Map.Entry<String, String> e : form.entrySet()) {
                if (body.length() > 0) {
                    body.append('&');
                }
                body.append(java.net.URLEncoder.encode(e.getKey(), "UTF-8"))
                        .append('=').append(java.net.URLEncoder.encode(e.getValue(), "UTF-8"));
            }
        }
        byte[] b = body.toString().getBytes("UTF-8");
        if (b.length == 0) {
            b = "x=1".getBytes("UTF-8");
        }
        con.getOutputStream().write(b);
        con.getOutputStream().close();
        String code = String.valueOf(con.getResponseCode());
        String loc = con.getHeaderField("Location");
        con.disconnect();
        return new String[]{code, loc == null ? "" : loc};
    }
}
