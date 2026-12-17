package web;

import javasync2.OptionsSync;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;

/**
 * Smoke-тест web-интерфейса (Java 17): запускает сервер и проверяет маршруты.
 */
public class WebSmokeTest {

    public static void main(String[] args) throws Exception {
        var conf = new LinkedHashMap<String, Object>();
        conf.put(WebServer.PARAM_ENABLED, "1");
        conf.put(WebServer.PARAM_PORT, "18081");
        OptionsSync.setConfig(conf);

        WebServer.STATUS.id = "TEST-ID2";
        WebServer.STATUS.serial = "SER456";
        WebServer.STATUS.ip = "127.0.0.1";
        WebServer.STATUS.serverIP = "192.168.0.2";
        WebServer.STATUS.serverPort = 8082;
        WebServer.STATUS.version = "2.0-test";
        WebServer.STATUS.log("INFO", "smoke test line");
        WebServer.STATUS.markCycleEnd(3, 1);

        WebServer.start();
        if (!WebServer.started) {
            System.out.println("FAIL: server not started");
            System.exit(1);
        }
        Thread.sleep(300);

        var base = "http://127.0.0.1:18081";

        // 1. health без сессии
        check(get(base + "/api/health", null).contains("\"ok\":true"), "health ok");

        // 2. / без сессии -> redirect
        check(code(base + "/", null) == 302, "redirect to login");

        // 3. /api/status без сессии -> 401
        check(code(base + "/api/status", null) == 401, "status unauthorized");

        // 4. login page
        check(get(base + "/login", null).contains("login-card"), "login page renders");

        // 5. login POST admin
        var cookie = postForm(base + "/login", "username=admin&password=admin&next=/");
        check(cookie != null, "login accepted");
        System.out.println("cookie: " + cookie);

        // 6. dashboard
        var dash = get(base + "/", cookie);
        check(dash.contains("Обзор"), "dashboard title");
        check(dash.contains("TEST-ID2"), "dashboard id");
        check(dash.contains("192.168.0.2:8082"), "dashboard server");
        check(dash.contains("Синхронизировать сейчас"), "dashboard admin button");

        // 7. files
        var files = get(base + "/files", cookie);
        check(files.contains("Файлы"), "files page");
        check(files.contains("Экспорт CSV"), "files export link");

        // 8. files CSV
        var csv = get(base + "/files/export.csv?dir=RunFileDirectory", cookie);
        check(csv.contains("sep=;"), "csv export");

        // 9. config
        var config = get(base + "/config", cookie);
        check(config.contains("Конфигурация"), "config page");
        check(config.contains("WebPort"), "config shows WebPort");

        // 10. log + фильтры
        var log = get(base + "/log", cookie);
        check(log.contains("smoke test line"), "log page has event");
        check(log.contains("ERROR"), "log has level badge");
        var logErr = get(base + "/log?level=ERROR", cookie);
        check(logErr.contains("Цикл завершён"), "log filter ERROR shows cycle");
        var logInfo = get(base + "/log?level=INFO&text=smoke", cookie);
        check(logInfo.contains("smoke test line"), "log filter INFO+text");

        // 11. css
        check(get(base + "/static/style.css", cookie).contains("--bg"), "css served");

        // 12. /api/status с сессией
        var status = get(base + "/api/status", cookie);
        check(status.contains("\"total_sent\":\"3\""), "api status totals");
        check(status.contains("\"total_errors\":\"1\""), "api status errors");

        // 13. /sync/now operator forbidden
        var opCookie = postForm(base + "/login", "username=operator&password=operator&next=/");
        check(opCookie != null, "operator login");
        int syncCode = postCode(base + "/sync/now", opCookie);
        check(syncCode == 403, "sync/now forbidden for operator");

        // 14. /sync/now admin ok
        int syncAdmin = postCode(base + "/sync/now", cookie);
        check(syncAdmin == 302, "sync/now redirect for admin");

        // 15. wrong password
        check(postForm(base + "/login", "username=admin&password=WRONG&next=/") == null,
                "wrong password rejected");

        // 16. server page: выбранный сервер + лог подключения
        WebServer.STATUS.log("SERVER", "Выбран сервер синхронизации 192.168.0.2:8082");
        var serverPage = get(base + "/server", cookie);
        check(serverPage.contains("Сервер синхронизации"), "server page title");
        check(serverPage.contains("Лог подключения"), "server page has connection log");
        check(serverPage.contains("192.168.0.2"), "server page selected ip");

        // 17. /api/server
        var apiServer = get(base + "/api/server", cookie);
        check(apiServer.contains("\"ip\""), "api server json");

        // 18. monitor resources on dashboard + api
        check(dash.contains("Ресурсы ПК и процесса"), "dashboard has resources panel");
        check(dash.contains("CPU системы"), "dashboard has cpu row");
        check(dash.contains("Память системы"), "dashboard has ram row");
        check(status.contains("\"monitor\":"), "api status has monitor");
        check(status.contains("\"cpu_system\""), "api status monitor cpu");
        check(status.contains("\"ram_used_pct\""), "api status monitor ram");
        check(status.contains("\"disks\":{"), "api status monitor disks");
        check(status.contains("\"heap_used_mb\""), "api status monitor heap");

        // 19. settings page (admin): форма редактирования
        var settings = get(base + "/settings", cookie);
        check(settings.contains("Настройки программы"), "settings page title");
        check(settings.contains("Сохранить на сервер"), "settings save button");
        check(settings.contains("MySQL"), "settings mentions MySQL");

        // 20. settings page for operator: только просмотр
        var opSettings = get(base + "/settings", opCookie);
        check(opSettings.contains("Настройки программы"), "settings page for operator");
        check(!opSettings.contains("Сохранить на сервер") || opSettings.contains("Администратору"),
                "settings readonly for operator");

        // 21. theme toggle + dark css
        var css = get(base + "/static/style.css", cookie);
        check(css.contains("[data-theme=\"dark\"]"), "css has dark theme");
        check(css.contains("[data-theme=\"light\"]"), "css has light theme");
        check(get(base + "/", cookie).contains("toggleTheme"), "theme toggle button");

        // 22. /settings/save POST for operator -> 403
        int saveOp = postCode(base + "/settings/save", opCookie);
        check(saveOp == 403, "settings save forbidden for operator");

        System.out.println("ALL CHECKS DONE");
        WebServer.stop();
        System.exit(0);
    }

    static void check(boolean cond, String name) {
        System.out.println((cond ? "[OK] " : "[FAIL] ") + name);
        if (!cond) {
            System.exit(1);
        }
    }

    static String get(String url, String cookie) throws Exception {
        var con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setInstanceFollowRedirects(false);
        try (var is = con.getResponseCode() < 400 ? con.getInputStream() : con.getErrorStream()) {
            return new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            con.disconnect();
        }
    }

    static int code(String url, String cookie) throws Exception {
        var con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setInstanceFollowRedirects(false);
        try {
            return con.getResponseCode();
        } finally {
            con.disconnect();
        }
    }

    static String postForm(String url, String body) throws Exception {
        var con = (HttpURLConnection) new URL(url).openConnection();
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setInstanceFollowRedirects(false);
        con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try (var os = con.getOutputStream()) {
            os.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        int code = con.getResponseCode();
        String cookie = null;
        for (String c : con.getHeaderFields().getOrDefault("Set-cookie", java.util.List.of())) {
            if (c != null && c.startsWith(WebSessions.COOKIE + "=") && !c.contains("Max-Age=0")) {
                cookie = c.split(";")[0];
            }
        }
        con.disconnect();
        return code == 302 ? cookie : null;
    }

    static int postCode(String url, String cookie) throws IOException {
        var con = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) {
            con.setRequestProperty("Cookie", cookie);
        }
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setInstanceFollowRedirects(false);
        try (var os = con.getOutputStream()) {
            os.write("x=1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try {
            return con.getResponseCode();
        } finally {
            con.disconnect();
        }
    }
}
