package web;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * HTTP-обработчики (HttpHandler) web-интерфейса Java 1.6.
 *
 * @author dima
 */
public class WebRoutes {

    private WebRoutes() {
    }

    /** Общий вывод байтов. */
    static void out(com.sun.net.httpserver.HttpExchange t, int code, String contentType, byte[] body) throws IOException {
        t.getResponseHeaders().set("Content-Type", contentType);
        t.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        OutputStream os = t.getResponseBody();
        os.write(body);
        os.close();
        t.close();
    }

    static void html(com.sun.net.httpserver.HttpExchange t, String s) throws IOException {
        out(t, 200, "text/html; charset=utf-8", s.getBytes("UTF-8"));
    }

    static void json(com.sun.net.httpserver.HttpExchange t, String s) throws IOException {
        out(t, 200, "application/json; charset=utf-8", s.getBytes("UTF-8"));
    }

    static void text(com.sun.net.httpserver.HttpExchange t, String s) throws IOException {
        out(t, 200, "text/plain; charset=utf-8", s.getBytes("UTF-8"));
    }

    static void css(com.sun.net.httpserver.HttpExchange t, String s) throws IOException {
        // text/css обязателен: Chrome (standards mode) блокирует стили с
        // text/plain (strict MIME checking) — страница осталась бы без стилей
        out(t, 200, "text/css; charset=utf-8", s.getBytes("UTF-8"));
    }

    static void redirect(com.sun.net.httpserver.HttpExchange t, String location) throws IOException {
        t.getResponseHeaders().set("Location", location);
        t.sendResponseHeaders(302, -1);
        t.close();
    }

    static void notFound(com.sun.net.httpserver.HttpExchange t) throws IOException {
        out(t, 404, "text/plain; charset=utf-8", "Not found".getBytes("UTF-8"));
    }

    // --------------------------------------------------------------- маршруты

    /** / и все GET-страницы, требующие сессии. */
    static class RootHandler implements com.sun.net.httpserver.HttpHandler {

        public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
            String path = t.getRequestURI().getPath();
            //Статика (style.css) доступна без сессии: иначе страница входа
            //рендерится без стилей (браузер получает redirect вместо css)
            if (path.equals("/static/style.css")) {
                css(t, CSS.STYLE);
                return;
            }
            String user = WebServer.sessionUser(t);
            if (user == null) {
                redirect(t, "/login");
                return;
            }
            if (path.equals("/") || path.equals("/index.html")) {
                html(t, WebHandlers.dashboard(user));
            } else if (path.equals("/server")) {
                Map<String, String> q = query(t);
                html(t, WebHandlers.serverPage(user, WebSessions.isAdmin(token(t)),
                        q.get("saved"), q.get("error")));
            } else if (path.equals("/server/mode")) {
                //Смена режима выбора сервера (auto/local/manual) — только админ;
                //настройка пишется в локальный ServerSettings.json, не в БД
                if (!"POST".equals(t.getRequestMethod())) {
                    redirect(t, "/server");
                    return;
                }
                if (!WebSessions.isAdmin(token(t))) {
                    out(t, 403, "text/plain; charset=utf-8", "Доступно только Администратору".getBytes("UTF-8"));
                    return;
                }
                Map<String, String> form = WebServer.readForm(t);
                String mode = form.get("mode");
                String manual = form.get("manual");
                if (mode == null) {
                    mode = "";
                }
                // manual: «IP:Port», валидируем по списку доступных серверов
                String id = "", ip = "", port = "";
                if (javasync2.ServerSettings.MODE_MANUAL.equals(mode)) {
                    if (manual == null || manual.indexOf(':') < 0) {
                        redirect(t, "/server?error=" + urlEncode(
                                "Для ручного режима выберите сервер из доступных"));
                        return;
                    }
                    String mIp = manual.substring(0, manual.indexOf(':')).trim();
                    String mPort = manual.substring(manual.indexOf(':') + 1).trim();
                    HashMap found = javasync2.ServerSelect.findInList(mIp, mPort);
                    if (found == null) {
                        redirect(t, "/server?error=" + urlEncode(
                                "Сервер " + manual + " отсутствует в списке доступных (обновите страницу)"));
                        return;
                    }
                    Object idv = found.get("ID");
                    id = idv == null ? "" : String.valueOf(idv);
                    ip = String.valueOf(found.get("IP"));
                    port = String.valueOf(found.get("Port"));
                }
                boolean ok = javasync2.ServerSettings.save(mode, id, ip, port);
                if (!ok) {
                    redirect(t, "/server?error=" + urlEncode(
                            "Не удалось записать ServerSettings.json (проверьте права на каталог программы)"));
                    return;
                }
                javasync2.ServerSelect.resetCache();
                HashMap applied = javasync2.ServerSelect.apply();
                String note = javasync2.ServerSelect.lastNote();
                //Если циклы синхронизации работали — перезапускаем их,
                //чтобы они сразу пошли на выбранный сервер (иначе применится
                //при следующем запуске)
                if (javasync2.SyncController.isRunning()) {
                    javasync2.SyncController.restart();
                }
                WebServer.STATUS.log("INFO", "Режим выбора сервера: "
                        + javasync2.ServerSelect.modeTitle()
                        + (applied == null ? " (серверы недоступны)" : "")
                        + (note.length() > 0 ? " — " + note : "")
                        + (javasync2.SyncController.isRunning() ? "; синхронизация перезапущена" : ""),
                        "Server selection mode: " + javasync2.ServerSelect.modeTitleEn()
                        + (applied == null ? " (servers unavailable)" : "")
                        + (note.length() > 0 ? " - " + note : "")
                        + (javasync2.SyncController.isRunning() ? "; sync restarted" : ""));
                redirect(t, "/server?saved=1");
            } else if (path.equals("/settings")) {
                Map<String, String> q = query(t);
                String restart = q.get("restart"); // ok|fail — результат POST /sync/restart
                html(t, WebHandlers.settingsPage(user, WebSessions.isAdmin(token(t)), null, restart));
            } else if (path.equals("/settings/save")) {
                if (!"POST".equals(t.getRequestMethod())) {
                    redirect(t, "/settings");
                    return;
                }
                if (!WebSessions.isAdmin(token(t))) {
                    out(t, 403, "text/plain; charset=utf-8", "Доступно только Администратору".getBytes("UTF-8"));
                    return;
                }
                Map<String, String> form = WebServer.readForm(t);
                Map values = new java.util.LinkedHashMap();
                for (Iterator it2 = form.entrySet().iterator(); it2.hasNext();) {
                    Map.Entry e = (Map.Entry) it2.next();
                    if (String.valueOf(e.getKey()).startsWith("opt_")) {
                        values.put(String.valueOf(e.getKey()).substring(4), String.valueOf(e.getValue()));
                    }
                }
                WebSettings.SaveResult result = WebSettings.save(values);
                WebServer.STATUS.log(result.ok ? "INFO" : "ERROR", "Настройки: " + result.message,
                        "Settings: " + result.message);
                html(t, WebHandlers.settingsPage(user, true, result, null));
            } else if (path.equals("/logmode")) {
                if (!"POST".equals(t.getRequestMethod())) {
                    redirect(t, "/settings");
                    return;
                }
                if (!WebSessions.isAdmin(token(t))) {
                    out(t, 403, "text/plain; charset=utf-8", "Доступно только Администратору".getBytes("UTF-8"));
                    return;
                }
                //переключение сокращённый <-> полный журнал (локально, без БД)
                boolean nowFull = !web.WebStatus.isFullLog();
                web.WebStatus.setFullLog(nowFull);
                redirect(t, "/settings");
            } else if (path.equals("/sync/restart")) {
                if (!"POST".equals(t.getRequestMethod())) {
                    redirect(t, "/settings");
                    return;
                }
                if (!WebSessions.isAdmin(token(t))) {
                    out(t, 403, "text/plain; charset=utf-8", "Доступно только Администратору".getBytes("UTF-8"));
                    return;
                }
                //Перезапуск синхронизации с новыми настройками (без перезапуска программы)
                javasync2.SyncController.restart();
                boolean ok = javasync2.SyncController.isRunning();
                redirect(t, "/settings?restart=" + (ok ? "ok" : "fail"));
            } else if (path.equals("/files")) {
                Map<String, String> q = query(t);
                String dir = q.get("dir");
                String filter = q.get("filter");
                int offset = 0;
                try {
                    offset = Integer.parseInt("0" + q.get("offset"));
                } catch (NumberFormatException ex) {
                    offset = 0;
                }
                html(t, WebHandlers.filesPage(user, filter, dir, offset, q.get("upmsg")));
            } else if (path.equals("/files/download")) {
                //Скачивание файла из настроенного каталога (белый список
                //расширений — WebFileTransfer.DOWNLOAD_EXT); сессия уже
                //проверена выше
                Map<String, String> q = query(t);
                WebFileTransfer.download(t, q);
            } else if (path.equals("/files/upload")) {
                //Загрузка файла в SetupFileDirectory (multipart/form-data) —
                //только Администратору; результат показывается на /files
                if (!"POST".equals(t.getRequestMethod())) {
                    redirect(t, "/files");
                    return;
                }
                if (!WebSessions.isAdmin(token(t))) {
                    out(t, 403, "text/plain; charset=utf-8",
                            "Загрузка файлов доступна только Администратору".getBytes("UTF-8"));
                    return;
                }
                Map<String, String> q = query(t);
                String[] r = WebFileTransfer.upload(q, t);
                if ("200".equals(r[0])) {
                    redirect(t, "/files?dir=SetupFileDirectory&upmsg=" + urlEncode(r[1]));
                } else {
                    redirect(t, "/files?upmsg=" + urlEncode(r[1]));
                }
            } else if (path.equals("/setupfiles")) {
                //Страница «Файлы набора»: строки набора файлов установки на
                //сервере (все Status) + принудительная запись на диск ПК;
                //сессия уже проверена выше
                Map<String, String> q = query(t);
                html(t, WebSetupFiles.page(user, WebSessions.isAdmin(token(t)), q.get("msg"), q.get("err")));
            } else if (path.equals("/setupfiles/write")) {
                //Принудительная запись файлов набора на диск ПК (все или
                //выбранные) — только Администратору; результат — на странице
                if (!"POST".equals(t.getRequestMethod())) {
                    redirect(t, "/setupfiles");
                    return;
                }
                if (!WebSessions.isAdmin(token(t))) {
                    out(t, 403, "text/plain; charset=utf-8",
                            "Запись файлов набора на ПК доступна только Администратору".getBytes("UTF-8"));
                    return;
                }
                Map<String, String> form = WebServer.readForm(t);
                String[] r = WebSetupFiles.write(user, form);
                redirect(t, "/setupfiles?" + ("1".equals(r[0]) ? "msg=" : "err=") + urlEncode(r[1]));
            } else if (path.equals("/config")) {
                html(t, WebHandlers.configPage(user));
            } else if (path.equals("/log")) {
                html(t, WebHandlers.logPage(user));
            } else if (path.equals("/w2200")) {
                html(t, WebHandlers.w2200Page(user));
            } else if (path.equals("/w2200/shot.png")) {
                //Последний аннотированный скриншот W2200 (PNG из данных
                //последнего цикла ScreenShotSync); сессию уже проверили выше
                byte[] shot = javasync2.ScreenShotSync.lastShot();
                if (shot == null || shot.length == 0) {
                    out(t, 404, "text/plain; charset=utf-8",
                            "Скриншот ещё не снят: цикл ScreenShotSync не выполнялся".getBytes("UTF-8"));
                    return;
                }
                t.getResponseHeaders().set("Cache-Control", "no-store");
                out(t, 200, "image/png", shot);
            } else if (path.equals("/kh7700")) {
                //Страница «Состояние KH7700» (локальные данные последнего
                //цикла KH7700ShotSync — состояние единственной камеры
                //установки); сессия уже проверена выше
                html(t, WebHandlers.kh7700Page(user));
            } else if (path.equals("/kh7700/shot.png")) {
                //Последний аннотированный скриншот KH7700 (PNG из данных
                //последнего цикла KH7700ShotSync); сессия уже проверена выше
                byte[] shot = javasync2.KH7700ShotSync.lastShot();
                if (shot == null || shot.length == 0) {
                    out(t, 404, "text/plain; charset=utf-8",
                            "Скриншот ещё не снят: цикл ScreenShotSync не выполнялся".getBytes("UTF-8"));
                    return;
                }
                t.getResponseHeaders().set("Cache-Control", "no-store");
                out(t, 200, "image/png", shot);
            } else if (path.equals("/tts100")) {
                //Страница «Состояние TTS-100» (локальные данные последнего
                //цикла TTSShotSync — ДВЕ камеры: первая сверху, вторая снизу,
                //статус по сообщению панели); сессия уже проверена выше
                html(t, WebHandlers.tts100Page(user));
            } else if (path.equals("/tts100/shot.png")) {
                //Последний аннотированный скриншот TTS-100 (PNG из данных
                //последнего цикла TTSShotSync); сессия уже проверена выше
                byte[] shot = javasync2.TTSShotSync.lastShot();
                if (shot == null || shot.length == 0) {
                    out(t, 404, "text/plain; charset=utf-8",
                            "Скриншот ещё не снят: цикл ScreenShotSync не выполнялся".getBytes("UTF-8"));
                    return;
                }
                t.getResponseHeaders().set("Cache-Control", "no-store");
                out(t, 200, "image/png", shot);
            } else if (path.equals("/w5250")) {
                //Страница «Состояние W-5250S» (локальные данные последнего
                //цикла W5250ShotSync — старт/стоп установки Saunders
                //W-5250S Plater по строке статуса окна); сессия уже
                //проверена выше
                html(t, WebHandlers.w5250Page(user));
            } else if (path.equals("/w5250/shot.png")) {
                //Последний аннотированный скриншот W-5250S (PNG из данных
                //последнего цикла W5250ShotSync); сессия уже проверена выше
                byte[] shot = javasync2.W5250ShotSync.lastShot();
                if (shot == null || shot.length == 0) {
                    out(t, 404, "text/plain; charset=utf-8",
                            "Скриншот ещё не снят: цикл ScreenShotSync не выполнялся".getBytes("UTF-8"));
                    return;
                }
                t.getResponseHeaders().set("Cache-Control", "no-store");
                out(t, 200, "image/png", shot);
            } else if (path.equals("/kh2200")) {
                //Страница «Состояние KH2200» (локальные данные последнего
                //цикла KH2200ShotSync — старт/стоп установки Kolinker
                //KH2000/KH2200 Ion Etching System по зелёным полосам
                //прогресса шагов процесса); сессия уже проверена выше
                html(t, WebHandlers.kh2200Page(user));
            } else if (path.equals("/kh2200/shot.png")) {
                //Последний аннотированный скриншот KH2200 (PNG из данных
                //последнего цикла KH2200ShotSync); сессия уже проверена выше
                byte[] shot = javasync2.KH2200ShotSync.lastShot();
                if (shot == null || shot.length == 0) {
                    out(t, 404, "text/plain; charset=utf-8",
                            "Скриншот ещё не снят: цикл ScreenShotSync не выполнялся".getBytes("UTF-8"));
                    return;
                }
                t.getResponseHeaders().set("Cache-Control", "no-store");
                out(t, 200, "image/png", shot);
            } else if (path.equals("/static/style.css")) {
                css(t, CSS.STYLE);
            } else {
                notFound(t);
            }
        }
    }

    /** GET/POST /login. */
    static class LoginHandler implements com.sun.net.httpserver.HttpHandler {

        public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
            String method = t.getRequestMethod();
            //Подробный лог запроса: кто, куда, заголовки формы — видно в консоли
            WebLog.detail("HTTP", method + " " + t.getRequestURI()
                    + " from " + clientIp(t)
                    + "; Content-Type: " + header(t, "Content-Type")
                    + "; Content-Length: " + header(t, "Content-Length"));
            if ("GET".equals(method)) {
                Map<String, String> q = query(t);
                String error = q.get("error");
                if (error != null && error.length() > 0) {
                    WebLog.detail("HTTP", "Login page: previous attempt rejected ("
                            + WebLog.dump(error) + ")");
                }
                html(t, WebHandlers.loginPage(error, q.get("next")));
                return;
            }
            Map<String, String> form = WebServer.readForm(t);
            String user = form.get("username");
            String pass = form.get("password");
            String next = form.get("next");
            //Подробный лог формы входа: логин — с кодами символов (U+041F и т.п.),
            //пароль — только длина, значение в лог не попадает
            WebLog.detail("AUTH", "Login form: username=" + WebLog.dump(user)
                    + " (chars " + (user == null ? -1 : user.length()) + ")"
                    + ", password length: " + (pass == null ? "missing" : pass.length())
                    + ", next=" + WebLog.dump(next));
            //Проверка логина/пароля: таблица «пользователи» MySQL либо
            //локальные пользователи (WebAuth, по образцу RocketBot)
            WebSessions.LoginResult r = WebSessions.login(user, pass, clientIp(t));
            if (r.token == null) {
                WebLog.detail("AUTH", "Login rejected: " + r.error + " -> redirect /login?error=...");
                redirect(t, "/login?error=" + urlEncode(r.error == null ? "Неверный логин или пароль" : r.error));
                return;
            }
            WebLog.detail("AUTH", "Login granted, session created (role: " + WebSessions.role(r.token)
                    + ", mode: " + WebSessions.mode(r.token) + ")");
            if (next == null || !next.startsWith("/") || next.startsWith("//")) {
                next = "/";
            }
            t.getResponseHeaders().add("Set-Cookie", WebSessions.COOKIE + "=" + r.token
                    + "; Max-Age=43200; HttpOnly; Path=/");
            redirect(t, next);
        }
    }

    /** Заголовок запроса ("" — если нет). */
    static String header(com.sun.net.httpserver.HttpExchange t, String name) {
        try {
            java.util.List<String> v = t.getRequestHeaders().get(name);
            return v == null || v.isEmpty() ? "" : String.valueOf(v.get(0));
        } catch (Exception ex) {
            return "";
        }
    }

    /** IP клиента для ограничения попыток входа (не более 8 в минуту). */
    static String clientIp(com.sun.net.httpserver.HttpExchange t) {
        try {
            java.net.InetAddress a = t.getRemoteAddress().getAddress();
            return a == null ? "" : a.getHostAddress();
        } catch (Exception ex) {
            return "";
        }
    }

    /** GET /logout. */
    static class LogoutHandler implements com.sun.net.httpserver.HttpHandler {

        public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
            String token = token(t);
            WebSessions.drop(token);
            t.getResponseHeaders().add("Set-Cookie", WebSessions.COOKIE + "=; Max-Age=0; Path=/");
            redirect(t, "/login");
        }
    }

    /** GET /api/status. */
    static class ApiStatusHandler implements com.sun.net.httpserver.HttpHandler {

        public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
            if (WebServer.sessionUser(t) == null) {
                out(t, 401, "application/json; charset=utf-8", "{\"error\":\"unauthorized\"}".getBytes("UTF-8"));
                return;
            }
            json(t, WebHandlers.jsonStatus());
        }
    }

    /** GET /api/server — выбранный сервер и список. */
    static class ApiServerHandler implements com.sun.net.httpserver.HttpHandler {

        public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
            if (WebServer.sessionUser(t) == null) {
                out(t, 401, "application/json; charset=utf-8", "{\"error\":\"unauthorized\"}".getBytes("UTF-8"));
                return;
            }
            json(t, WebHandlers.jsonServer());
        }
    }

    /** GET /api/health. */
    static class ApiHealthHandler implements com.sun.net.httpserver.HttpHandler {

        public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
            json(t, WebHandlers.jsonHealth());
        }
    }

    /** GET /api/auth/me — текущая сессия (как в RocketBot). */
    static class ApiAuthMeHandler implements com.sun.net.httpserver.HttpHandler {

        public void handle(com.sun.net.httpserver.HttpExchange t) throws IOException {
            String token = token(t);
            String user = WebSessions.user(token);
            if (user == null) {
                out(t, 401, "application/json; charset=utf-8",
                        "{\"error\":\"unauthorized\"}".getBytes("UTF-8"));
                return;
            }
            json(t, WebHandlers.jsonAuthMe(user, WebSessions.isAdmin(token),
                    WebSessions.mode(token), WebSessions.role(token)));
        }
    }

    // --------------------------------------------------------------- helpers

    static Map<String, String> query(com.sun.net.httpserver.HttpExchange t) {
        String q = t.getRequestURI().getRawQuery();
        Map<String, String> map = new java.util.LinkedHashMap<String, String>();
        if (q == null || q.length() == 0) {
            return map;
        }
        String[] pairs = q.split("&");
        for (int i = 0; i < pairs.length; i++) {
            int eq = pairs[i].indexOf('=');
            try {
                if (eq > 0) {
                    map.put(java.net.URLDecoder.decode(pairs[i].substring(0, eq), "UTF-8"),
                            java.net.URLDecoder.decode(pairs[i].substring(eq + 1), "UTF-8"));
                } else {
                    map.put(java.net.URLDecoder.decode(pairs[i], "UTF-8"), "");
                }
            } catch (java.io.UnsupportedEncodingException ex) {
                // UTF-8 всегда есть
            }
        }
        return map;
    }

    static String token(com.sun.net.httpserver.HttpExchange t) {
        java.util.List<String> cookies = t.getRequestHeaders().get("Cookie");
        if (cookies == null) {
            return null;
        }
        for (int i = 0; i < cookies.size(); i++) {
            String[] kv = String.valueOf(cookies.get(i)).split(";");
            for (int j = 0; j < kv.length; j++) {
                String[] p = kv[j].trim().split("=");
                if (p.length == 2 && WebSessions.COOKIE.equals(p[0])) {
                    return p[1];
                }
            }
        }
        return null;
    }

    static String urlEncode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException ex) {
            return s;
        }
    }
}
