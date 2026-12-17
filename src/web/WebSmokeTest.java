package web;

import java.io.BufferedReader;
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

        // 10. css
        String css = get(base + "/static/style.css", cookie);
        check(css.contains("--bg"), "css served");

        // 11. wrong password
        Map<String, String> bad = new LinkedHashMap<String, String>();
        bad.put("username", "admin");
        bad.put("password", "WRONG");
        bad.put("next", "/");
        String badCookie = postForm(base + "/login", bad);
        check(badCookie == null, "wrong password rejected");

        // 12. server page
        WebServer.STATUS.log("SERVER", "Выбран сервер синхронизации 192.168.0.1:8081");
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

        System.out.println("ALL CHECKS DONE");
        WebServer.stop();
        System.exit(0);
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
}
