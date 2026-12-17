package web;

import javasync2.OptionsSync;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Роутер web-интерфейса (Java 17): один handle() с маршрутизацией по пути.
 *
 * @author dima
 */
public final class WebRouter {

    public WebRouter() {
    }

    public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
        try {
            route(t);
        } catch (Exception ex) {
            send(t, 500, "text/plain; charset=utf-8", ("server error: " + ex).getBytes(StandardCharsets.UTF_8));
        } finally {
            t.close();
        }
    }

    void route(com.sun.net.httpserver.HttpExchange t) throws IOException {
        String path = t.getRequestURI().getPath();
        String method = t.getRequestMethod();
        var user = user(t);

        switch (path) {
            case "/login" -> {
                if ("GET".equals(method)) {
                    var q = query(t);
                    sendHtml(t, WebPages.loginPage(q.get("error"), q.get("next")));
                } else {
                    var form = readForm(t);
                    String token = WebSessions.login(form.get("username"), form.get("password"));
                    if (token == null) {
                        WebServer.STATUS.log("WARNING", "Неудачная попытка входа: " + form.get("username"));
                        redirect(t, "/login?error=" + urlEnc("Неверный логин или пароль"));
                        return;
                    }
                    WebServer.STATUS.log("INFO", "Вход: " + form.get("username"));
                    String next = form.get("next");
                    if (next == null || !next.startsWith("/") || next.startsWith("//")) {
                        next = "/";
                    }
                    t.getResponseHeaders().add("Set-Cookie", WebSessions.COOKIE + "=" + token
                            + "; Max-Age=43200; HttpOnly; SameSite=Lax; Path=/");
                    redirect(t, next);
                }
            }
            case "/logout" -> {
                WebSessions.drop(token(t));
                t.getResponseHeaders().add("Set-Cookie", WebSessions.COOKIE + "=; Max-Age=0; Path=/");
                redirect(t, "/login");
            }
            case "/api/health" -> send(t, 200, "application/json; charset=utf-8",
                    "{\"ok\":true,\"service\":\"JavaSync2 web\"}".getBytes(StandardCharsets.UTF_8));
            case "/api/status" -> {
                if (user == null) {
                    send(t, 401, "application/json; charset=utf-8",
                            "{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                String json = "{\"status\":" + WebUtil.json(WebServer.STATUS.toMap())
                        + ",\"dirs\":" + WebUtil.json(WebServer.STATUS.dirCounts())
                        + ",\"monitor\":" + monitorJson() + "}";
                send(t, 200, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
            }
            case "/api/server" -> {
                if (user == null) {
                    send(t, 401, "application/json; charset=utf-8",
                            "{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                send(t, 200, "application/json; charset=utf-8",
                        WebUtil.json(WebSettings.serverInfo()).getBytes(StandardCharsets.UTF_8));
            }
            case "/static/style.css" -> send(t, 200, "text/css; charset=utf-8",
                    Css.STYLE.getBytes(StandardCharsets.UTF_8));
            default -> {
                if (user == null && !"/favicon.ico".equals(path)) {
                    redirect(t, "/login?next=" + urlEnc(path));
                    return;
                }
                switch (path) {
                    case "/", "/index.html" -> sendHtml(t, WebPages.dashboard(user));
                    case "/server" -> sendHtml(t, WebPages.serverPage(user));
                    case "/settings" -> sendHtml(t, WebPages.settingsPage(user, null));
                    case "/settings/save" -> {
                        if (!"POST".equals(method)) {
                            redirect(t, "/settings");
                            return;
                        }
                        if (user == null || !user.admin()) {
                            send(t, 403, "text/plain; charset=utf-8",
                                    "Доступно только Администратору".getBytes(StandardCharsets.UTF_8));
                            return;
                        }
                        var form = readForm(t);
                        Map<String, String> values = new LinkedHashMap<>();
                        for (var e : form.entrySet()) {
                            if (e.getKey().startsWith("opt_")) {
                                values.put(e.getKey().substring(4), e.getValue());
                            }
                        }
                        var result = WebSettings.save(values);
                        WebServer.STATUS.log(result.ok() ? "INFO" : "ERROR",
                                "Настройки: " + result.message());
                        sendHtml(t, WebPages.settingsPage(user, result));
                    }
                    case "/files" -> {
                        var q = query(t);
                        int offset = parseInt(q.getOrDefault("offset", "0"));
                        sendHtml(t, WebPages.filesPage(q.get("dir"), q.get("filter"), offset, user));
                    }
                    case "/files/export.csv" -> {
                        var q = query(t);
                        send(t, 200, "text/csv; charset=utf-8",
                                WebPages.filesCsv(q.get("dir"), q.get("filter")).getBytes(StandardCharsets.UTF_8));
                    }
                    case "/config" -> sendHtml(t, WebPages.configPage(user));
                    case "/log" -> {
                        var q = query(t);
                        sendHtml(t, WebPages.logPage(q.get("level"), q.get("text"), user));
                    }
                    case "/sync/now" -> {
                        if (!"POST".equals(method)) {
                            redirect(t, "/");
                            return;
                        }
                        if (user == null || !user.admin()) {
                            send(t, 403, "text/plain; charset=utf-8",
                                    "Доступно только Администратору".getBytes(StandardCharsets.UTF_8));
                            return;
                        }
                        WebServer.STATUS.log("INFO", "Запрошена внеочередная синхронизация (кнопкой web-интерфейса)");
                        javasync2.WebHooks.requestSyncNow();
                        redirect(t, "/");
                    }
                    default -> send(t, 404, "text/plain; charset=utf-8",
                            "Not found".getBytes(StandardCharsets.UTF_8));
                }
            }
        }
    }

    // ----------------------------------------------------------------- helpers

    /** JSON мониторинга ресурсов (вложенные диски сериализуются вручную). */
    static String monitorJson() {
        var mon = WebMonitor.snapshot();
        StringBuilder b = new StringBuilder(WebUtil.json(mon));
        // заменяем строковое поле disks на объект
        int i = b.indexOf("\"disks\":\"");
        if (i >= 0) {
            int end = b.indexOf("\",\"", i + 9);
            String raw = b.substring(i + 9, end);
            StringBuilder repl = new StringBuilder("\"disks\":{");
            Object d = mon.get("disks");
            if (d instanceof Map<?, ?> disks) {
                boolean first = true;
                for (var e : disks.entrySet()) {
                    if (!first) {
                        repl.append(',');
                    }
                    first = false;
                    repl.append('"').append(WebUtil.jsonEsc(String.valueOf(e.getKey()))).append("\":{");
                    if (e.getValue() instanceof Map<?, ?> info) {
                        boolean f2 = true;
                        for (var ie : info.entrySet()) {
                            if (!f2) {
                                repl.append(',');
                            }
                            f2 = false;
                            repl.append('"').append(ie.getKey()).append("\":\"")
                                    .append(WebUtil.jsonEsc(String.valueOf(ie.getValue()))).append("\"");
                        }
                    }
                    repl.append('}');
                }
            }
            repl.append('}');
            b.replace(i, end + 1, repl.toString().isEmpty() ? "\"disks\":{}" : repl.toString());
        }
        return b.toString();
    }

    static WebSessions.User user(com.sun.net.httpserver.HttpExchange t) {
        String token = token(t);
        return token == null ? null : WebSessions.user(token);
    }

    static String token(com.sun.net.httpserver.HttpExchange t) {
        var cookies = t.getRequestHeaders().get("Cookie");
        if (cookies == null) {
            return null;
        }
        for (String c : cookies) {
            for (String p : c.split(";")) {
                String[] kv = p.trim().split("=");
                if (kv.length == 2 && WebSessions.COOKIE.equals(kv[0])) {
                    return kv[1];
                }
            }
        }
        return null;
    }

    static Map<String, String> query(com.sun.net.httpserver.HttpExchange t) {
        String q = t.getRequestURI().getRawQuery();
        Map<String, String> map = new LinkedHashMap<>();
        if (q == null || q.isBlank()) {
            return map;
        }
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(dec(pair.substring(0, eq)), dec(pair.substring(eq + 1)));
            } else {
                map.put(dec(pair), "");
            }
        }
        return map;
    }

    static Map<String, String> readForm(com.sun.net.httpserver.HttpExchange t) throws IOException {
        String body = new String(t.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> map = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(dec(pair.substring(0, eq)), dec(pair.substring(eq + 1)));
            }
        }
        return map;
    }

    static String dec(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    static String urlEnc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException | NullPointerException e) {
            return 0;
        }
    }

    static void sendHtml(com.sun.net.httpserver.HttpExchange t, String s) throws IOException {
        send(t, 200, "text/html; charset=utf-8", s.getBytes(StandardCharsets.UTF_8));
    }

    static void send(com.sun.net.httpserver.HttpExchange t, int code, String contentType, byte[] body) throws IOException {
        t.getResponseHeaders().set("Content-Type", contentType);
        t.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        try (OutputStream os = t.getResponseBody()) {
            os.write(body);
        }
    }

    static void redirect(com.sun.net.httpserver.HttpExchange t, String location) throws IOException {
        t.getResponseHeaders().set("Location", location);
        t.sendResponseHeaders(302, -1);
    }
}
