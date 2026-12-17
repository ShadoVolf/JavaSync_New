package web;

import javasync2.ClassConstants;
import javasync2.LocalRegSettings;
import javasync2.OptionsSync;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Генерация HTML-страниц web-интерфейса (Java 17, text blocks).
 *
 * @author dima
 */
public final class WebPages {

    /** Каталоги клиента для страницы «Файлы». */
    public record Dir(String key, String title) {
    }

    public static final List<Dir> DIRS = List.of(
            new Dir("RunFileDirectory", "Очередь измерений"),
            new Dir("ArchiveLocalDirectory", "Локальный архив"),
            new Dir("MeasureFilesDirectory", "Обработанные замеры"),
            new Dir("OriginalFilesDirectory", "Оригиналы файлов"),
            new Dir("SetupFileDirectory", "Настройки/профили"));

    private WebPages() {
    }

    // --------------------------------------------------------------- базовая

    static String page(String title, String pageId, WebSessions.User user, String body, String scripts) {
        String nav = user == null ? "" : """
                <header class="topbar">
                  <div class="brand">JavaSync2<span class="brand-sub">синхронизация файлов</span></div>
                  <nav class="nav">
                    <a href="/"%s>Обзор</a>
                    <a href="/server"%s>Сервер</a>
                    <a href="/files"%s>Файлы</a>
                    <a href="/settings"%s>Настройки</a>
                    <a href="/config"%s>Конфигурация</a>
                    <a href="/log"%s>Журнал</a>
                  </nav>
                  <div class="userbox">
                    <button class="theme-toggle" onclick="toggleTheme()" title="Переключить тему">◐ тема</button>
                    <span class="badge %s">%s</span>
                    <span class="username">%s</span>
                    <a href="/logout" class="btn btn-ghost btn-small">Выход</a>
                  </div>
                </header>""".formatted(
                "dashboard".equals(pageId) ? " class=\"active\"" : "",
                "server".equals(pageId) ? " class=\"active\"" : "",
                "files".equals(pageId) ? " class=\"active\"" : "",
                "settings".equals(pageId) ? " class=\"active\"" : "",
                "config".equals(pageId) ? " class=\"active\"" : "",
                "log".equals(pageId) ? " class=\"active\"" : "",
                user != null && user.admin() ? "badge-admin" : "badge-operator",
                user == null ? "" : user.role(),
                user == null ? "" : user.name());
        return """
                <!DOCTYPE html>
                <html lang="ru">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%s — JavaSync2</title>
                <link rel="stylesheet" href="/static/style.css">
                %s
                </head>
                <body>
                %s
                <main>
                %s
                </main>
                %s
                </body>
                </html>""".formatted(WebUtil.esc(title), Css.THEME_JS, nav, body, scripts == null ? "" : scripts);
    }

    // --------------------------------------------------------------- обзор

    static String dashboard(WebSessions.User user) {
        var st = WebServer.STATUS;
        var m = st.toMap();
        var dirs = st.dirCounts();
        var mon = WebMonitor.snapshot();
        var srv = WebSettings.serverInfo();

        String cards = """
                <div class="cards">
                  %s
                  %s
                  %s
                  %s
                  %s
                  %s
                </div>""".formatted(
                card(dirs.get("queue") == null ? "—" : String.valueOf(dirs.get("queue")), "Файлов в очереди"),
                card(String.valueOf(m.get("total_sent")), "Отправлено всего"),
                card(String.valueOf(m.get("total_errors")), "Ошибок всего"),
                card(String.valueOf(m.get("total_cycles")), "Циклов синхронизации"),
                card("Работает", "Клиент (uptime " + WebUtil.uptime((Long) m.get("uptime_sec")) + ")"),
                card(String.valueOf(mon.get("cpu_system")), "CPU системы"));

        String adminBtns = user != null && user.admin() ? """
                <form method="post" action="/sync/now" class="inline-form">
                  <button type="submit" class="btn btn-primary">Синхронизировать сейчас</button>
                </form>""" : "";

        String syncRows = """
                <table class="kv">
                  <tr><td>Клиент</td><td>Работает (uptime %s)</td></tr>
                  <tr><td>ID / серийный номер</td><td>%s / %s</td></tr>
                  <tr><td>IP станции</td><td>%s</td></tr>
                  <tr><td>Сервер синхронизации (выбранный)</td><td id="k-server">%s</td></tr>
                  <tr><td>Последний цикл</td><td id="k-last-sync">%s</td></tr>
                  <tr><td>Последний файл</td><td id="k-last-file">%s</td></tr>
                  <tr><td>Отправлено в последнем цикле</td><td id="k-last-sent">%d</td></tr>
                  <tr><td>Ошибок в последнем цикле</td><td id="k-last-errors">%d</td></tr>
                  <tr><td>Файлов в архиве</td><td>%s</td></tr>
                  <tr><td>Активных сессий</td><td>%d</td></tr>
                  <tr><td>Версия</td><td>%s</td></tr>
                </table>""".formatted(
                WebUtil.uptime((Long) m.get("uptime_sec")),
                WebUtil.esc(String.valueOf(m.get("id"))), WebUtil.esc(String.valueOf(m.get("serial"))),
                WebUtil.esc(String.valueOf(m.get("ip"))),
                WebUtil.esc(String.valueOf(m.get("server"))),
                WebUtil.esc(String.valueOf(m.get("last_sync"))),
                WebUtil.esc(String.valueOf(m.get("last_file"))),
                (Integer) m.get("last_sent"), (Integer) m.get("last_errors"),
                dirs.get("archive") == null ? "—" : String.valueOf(dirs.get("archive")),
                (Integer) m.get("active_sessions"),
                WebUtil.esc(String.valueOf(m.get("version"))));

        // панель ресурсов ПК и процесса
        String resRows = """
                <table class="kv">
                  <tr><td>CPU системы</td><td id="m-cpu">%s (%s ядер, load %s)</td></tr>
                  <tr><td>CPU процесса JavaSync2</td><td id="m-proc-cpu">%s</td></tr>
                  <tr><td>Память системы</td><td id="m-ram">%s%% занято из %s ГБ</td></tr>
                  <tr><td>Память процесса (куча JVM)</td><td id="m-heap">%s из %s МБ (%s%%)</td></tr>
                  <tr><td>Диск (каталог станции)</td><td id="m-disk">%s</td></tr>
                  <tr><td>ОС / Java / PID</td><td>%s / %s / %s</td></tr>
                </table>""".formatted(
                String.valueOf(mon.get("cpu_system")), String.valueOf(mon.get("cpu_cores")),
                String.valueOf(mon.get("load_average")),
                String.valueOf(mon.get("cpu_process")),
                String.valueOf(mon.get("ram_used_pct")), String.valueOf(mon.get("ram_total_gb")),
                String.valueOf(mon.get("heap_used_mb")), String.valueOf(mon.get("heap_max_mb")),
                String.valueOf(mon.get("heap_pct")),
                diskSummary(mon),
                String.valueOf(mon.get("os")), String.valueOf(mon.get("java")), String.valueOf(mon.get("pid")));

        String body = """
                <div class="page-head"><h1>Обзор</h1>
                  <div class="head-actions">%s
                    <span class="muted">статус обновляется каждые 10 с</span>
                  </div>
                </div>
                %s
                <div class="panel"><div class="panel-head">Состояние синхронизации</div>%s</div>
                <div class="panel"><div class="panel-head">Ресурсы ПК и процесса</div>%s</div>
                <div class="panel"><div class="panel-head">Последние события</div>%s</div>""".formatted(
                adminBtns, cards, syncRows, resRows, logTable(st.logCopy(null, null, 12)));

        String script = """
                <script>
                async function refreshStatus() {
                  try {
                    const r = await fetch('/api/status');
                    if (!r.ok) return;
                    const s = await r.json();
                    const w = s.status || {};
                    const set = (id, v) => { const el = document.getElementById(id); if (el && v !== null && v !== undefined) el.textContent = v; };
                    set('k-server', w.server || '—');
                    set('k-last-sync', w.last_sync || '—');
                    set('k-last-file', w.last_file || '—');
                    set('k-last-sent', w.last_sent);
                    set('k-last-errors', w.last_errors);
                    set('k-total-sent', w.total_sent);
                    set('k-total-errors', w.total_errors);
                    set('k-total-cycles', w.total_cycles);
                    set('k-queue', s.dirs && s.dirs.queue !== undefined ? s.dirs.queue : '—');
                    if (s.monitor) {
                      set('m-cpu', (s.monitor.cpu_system||'—') + ' (' + (s.monitor.cpu_cores||'—') + ' ядер, load ' + (s.monitor.load_average||'—') + ')');
                      set('m-proc-cpu', s.monitor.cpu_process || '—');
                      set('m-ram', (s.monitor.ram_used_pct||'—') + '% занято из ' + (s.monitor.ram_total_gb||'—') + ' ГБ');
                      set('m-heap', (s.monitor.heap_used_mb||'—') + ' из ' + (s.monitor.heap_max_mb||'—') + ' МБ (' + (s.monitor.heap_pct||'—') + '%)');
                      set('m-disk', s.monitor.disk_summary || '—');
                    }
                  } catch (e) { /* сервер недоступен — пропускаем */ }
                }
                setInterval(refreshStatus, 10000);
                </script>""";

        return page("Обзор", "dashboard", user, body, script);
    }

    /** Сводка дисков для панели ресурсов. */
    static String diskSummary(Map<String, Object> mon) {
        Object d = mon.get("disks");
        if (!(d instanceof Map<?, ?> disks) || disks.isEmpty()) {
            return "—";
        }
        StringBuilder b = new StringBuilder();
        for (var e : disks.entrySet()) {
            if (b.length() > 0) {
                b.append("; ");
            }
            b.append(e.getKey());
            if (e.getValue() instanceof Map<?, ?> info) {
                b.append(": свободно ").append(info.get("free_gb")).append(" из ")
                        .append(info.get("total_gb")).append(" ГБ (занято ")
                        .append(info.get("used_pct")).append(")");
            }
        }
        return b.toString();
    }

    /** Карточка сервера синхронизации: выбранный сервер, список, лог подключения. */
    static String serverPage(WebSessions.User user) {
        var srv = WebSettings.serverInfo();
        var st = WebServer.STATUS;
        String active = srv.get("ip") + ":" + srv.get("port");

        StringBuilder sb = new StringBuilder();
        Object list = srv.get("list");
        int n = 0;
        if (list instanceof List<?> servers && !servers.isEmpty()) {
            sb.append("""
                    <table class="table"><thead><tr><th>IP</th><th>Порт</th><th>Online</th><th>Активный</th><th>Время доступа</th></tr></thead><tbody>""");
            for (Object row : servers) {
                if (!(row instanceof Map<?, ?> s)) {
                    continue;
                }
                n++;
                boolean online = "true".equals(String.valueOf(s.get("online"))) || "1".equals(String.valueOf(s.get("online")));
                boolean act = "true".equals(String.valueOf(s.get("active"))) || "1".equals(String.valueOf(s.get("active")));
                sb.append("<tr><td>").append(WebUtil.esc(String.valueOf(s.get("ip"))))
                        .append("</td><td>").append(WebUtil.esc(String.valueOf(s.get("port"))))
                        .append("</td><td><span class=\"badge ").append(online ? "badge-ok" : "badge-error").append("\">")
                        .append(online ? "Онлайн" : "Офлайн").append("</span></td>")
                        .append("<td>").append(act ? "<span class=\"badge badge-info\">выбран</span>" : "").append("</td>")
                        .append("<td>").append(WebUtil.esc(String.valueOf(s.get("access_time")))).append("</td></tr>");
            }
            sb.append("</tbody></table>");
        }
        if (n == 0) {
            sb.append("<table class=\"table\"><tbody><tr><td class=\"empty\">Список серверов не загружен (получается при старте клиента от сервера приложений)</td></tr></tbody></table>");
        }

        String body = """
                <div class="page-head"><h1>Сервер синхронизации</h1>
                  <span class="muted">обновляется каждые 10 с</span></div>
                <div class="cards">
                  %s
                  %s
                  %s
                </div>
                <div class="panel"><div class="panel-head">Доступные серверы приложений</div>%s</div>
                <div class="panel"><div class="panel-head">Лог подключения к серверу</div>%s</div>""".formatted(
                card(WebUtil.esc(active), "Выбранный сервер"),
                card(String.valueOf(srv.get("access_time")), "Время доступа, мс"),
                card(st.serverPort > 0 ? "Подключён" : "Нет", "Состояние подключения"),
                sb.toString(),
                logTable(st.logCopy("SERVER", null, 50)));

        String script = """
                <script>
                async function refreshServer() {
                  try {
                    const r = await fetch('/api/server');
                    if (!r.ok) return;
                    const s = await r.json();
                    const set = (id, v) => { const el = document.getElementById(id); if (el && v !== null && v !== undefined) el.textContent = v; };
                    set('s-active', s.ip + ':' + s.port);
                    set('s-access', String(s.access_time || '—'));
                    set('s-conn', s.ip && s.ip !== '—' ? 'Подключён' : 'Нет');
                  } catch (e) {}
                }
                setInterval(refreshServer, 10000);
                </script>""";
        return page("Сервер", "server", user, body, script);
    }

    /** Страница настроек: все опции программы с редактированием. */
    static String settingsPage(WebSessions.User user, WebSettings.SaveResult result) {
        var opts = WebSettings.current();
        boolean admin = user != null && user.admin();

        StringBuilder rows = new StringBuilder();
        if (opts.isEmpty()) {
            rows.append("<tr><td colspan=\"2\" class=\"empty\">Опции не загружены (сервер недоступен?)</td></tr>");
        } else {
            for (var e : opts.entrySet()) {
                String key = e.getKey();
                String val = e.getValue();
                rows.append("<tr><td><code>").append(WebUtil.esc(key))
                        .append("</code></td><td>");
                if (admin) {
                    rows.append("<input type=\"text\" name=\"opt_").append(WebUtil.esc(key))
                            .append("\" value=\"").append(WebUtil.esc(val)).append("\">");
                } else {
                    rows.append(WebUtil.esc(val));
                }
                rows.append("</td></tr>");
            }
        }

        String resultHtml = result == null ? "" : result.ok()
                ? "<div class=\"alert alert-ok\">" + WebUtil.esc(result.message()) + "</div>"
                : "<div class=\"alert alert-error\">" + WebUtil.esc(result.message()) + "</div>";

        String formOpen = admin ? "<form method=\"post\" action=\"/settings/save\" class=\"opts\">" : "";
        String formClose = admin ? """
                <div class="filters">
                  <button type="submit" class="btn btn-primary">Сохранить на сервер</button>
                </div>
                </form>""" : "<div class=\"muted\">Редактирование доступно Администратору. Оператор ПСИ видит значения.</div>";

        String body = """
                <div class="page-head"><h1>Настройки программы</h1>
                  <span class="muted">хранятся в MySQL на сервере (Program_Options_Service)</span></div>
                %s
                %s
                <div class="panel"><div class="panel-head">Опции синхронизации%s</div>
                <table class="table"><thead><tr><th>Параметр</th><th>Значение</th></tr></thead><tbody>%s</tbody></table>
                </div>
                %s""".formatted(
                resultHtml, formOpen,
                admin ? " — после сохранения можно перезапустить синхронизацию" : "",
                rows.toString(), formClose);

        String restart = admin ? """
                <div class="panel"><div class="panel-head">Перезапуск синхронизации с новыми настройками</div>
                <p class="muted">Сохраните настройки, затем перезапустите клиент: программа перечитает опции с сервера
                (LoadOptions) и начнёт циклы с новыми значениями (интервал, каталоги, фильтры).</p>
                <form method="post" action="/sync/now" class="inline-form">
                  <button type="submit" class="btn btn-primary">Синхронизировать сейчас</button>
                </form>
                </div>""" : "";

        body = body + restart;
        return page("Настройки", "settings", user, body, null);
    }

    static String card(String value, String label) {
        return """
                <div class="card"><div class="card-value">%s</div>
                <div class="card-label">%s</div></div>""".formatted(WebUtil.esc(value), WebUtil.esc(label));
    }

    // --------------------------------------------------------------- вход

    static String loginPage(String error, String next) {
        String body = """
                <div class="login-card">
                  <div class="login-logo">JavaSync2</div>
                  <div class="login-sub">Вход в интерфейс синхронизации</div>
                  %s
                  <form method="post" action="/login">
                    <input type="hidden" name="next" value="%s">
                    <label for="username">Логин</label>
                    <input type="text" id="username" name="username" required autofocus autocomplete="username">
                    <label for="password">Пароль</label>
                    <input type="password" id="password" name="password" required autocomplete="current-password">
                    <button type="submit" class="btn btn-primary btn-block">Войти</button>
                  </form>
                  <div class="login-note">Роли: Администратор, Оператор ПСИ.<br>Локальные пользователи web-интерфейса.</div>
                </div>""".formatted(
                error == null || error.isBlank() ? "" : "<div class=\"alert alert-error\">" + WebUtil.esc(error) + "</div>",
                WebUtil.esc(next == null ? "/" : next));
        return page("Вход", "", null, "<div class=\"login-wrap\">" + body + "</div>", null);
    }

    // --------------------------------------------------------------- файлы

    static String filesPage(String dirKey, String filter, int offset, WebSessions.User user) {
        if (dirKey == null || dirKey.isBlank()) {
            dirKey = "RunFileDirectory";
        }
        var opts = opts();
        String path = opts == null ? "" : String.valueOf(opts.get(dirKey));
        File d = (path == null || "null".equals(path) || path.isBlank()) ? null : new File(path);
        File[] files = (d != null && d.isDirectory()) ? d.listFiles() : new File[0];
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));

        record Row(String name, long size, long mtime) {
        }
        List<Row> rows = new ArrayList<>();
        for (File f : files) {
            if (filter != null && !filter.isBlank()
                    && !f.getName().toLowerCase().contains(filter.toLowerCase())) {
                continue;
            }
            rows.add(new Row(f.getName(), f.length(), f.lastModified()));
        }

        final int LIMIT = 50;
        int from = Math.max(0, Math.min(offset, Math.max(0, rows.size() - LIMIT)));
        int to = Math.min(from + LIMIT, rows.size());

        StringBuilder table = new StringBuilder("""
                <table class="table"><thead><tr><th>Файл</th><th>Размер</th><th>Изменён</th></tr></thead><tbody>""");
        if (rows.isEmpty()) {
            table.append("<tr><td colspan=\"3\" class=\"empty\">Файлов нет (или каталог недоступен)</td></tr>");
        } else {
            var fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            for (int i = from; i < to; i++) {
                Row r = rows.get(i);
                table.append("<tr><td>").append(WebUtil.esc(r.name()))
                        .append("</td><td class=\"nowrap\">").append(WebUtil.fmtBytes(r.size()))
                        .append("</td><td class=\"nowrap\">").append(fmt.format(new Date(r.mtime())))
                        .append("</td></tr>");
            }
        }
        table.append("</tbody></table>");

        StringBuilder dirLinks = new StringBuilder();
        for (Dir dd : DIRS) {
            dirLinks.append("<a href=\"/files?dir=").append(dd.key())
                    .append("\"").append(dd.key().equals(dirKey) ? " class=\"active\"" : "")
                    .append(">").append(dd.title()).append("</a>");
        }

        String nav = "";
        if (from > 0 || to < rows.size()) {
            nav = """
                    <div class="pager">
                      %s
                      <span class="pager-info">показаны %d–%d из %d</span>
                      %s
                    </div>""".formatted(
                    from > 0 ? "<a class=\"btn btn-ghost btn-small\" href=\"/files?dir=%s&offset=%d&filter=%s\">&larr; Новее</a>".formatted(
                            dirKey, from - LIMIT, WebUtil.esc(filter == null ? "" : filter)) : "",
                    rows.isEmpty() ? 0 : from + 1, to, rows.size(),
                    to < rows.size() ? "<a class=\"btn btn-ghost btn-small\" href=\"/files?dir=%s&offset=%d&filter=%s\">Старее &rarr;</a>".formatted(
                            dirKey, to, WebUtil.esc(filter == null ? "" : filter)) : "");
        }

        // сводка каталога
        String summary = "";
        if (d != null && d.isDirectory()) {
            long totalSize = 0;
            for (File f : files) {
                totalSize += f.length();
            }
            summary = "%d файлов, %s".formatted(files.length, WebUtil.fmtBytes(totalSize));
        }

        String body = """
                <div class="page-head"><h1>Файлы</h1><span class="muted">%s</span></div>
                <div class="filters">
                  %s
                  <form method="get" action="/files" class="inline-form">
                    <input type="hidden" name="dir" value="%s">
                    <input type="text" name="filter" placeholder="фильтр по имени" value="%s">
                    <button type="submit" class="btn btn-small">Найти</button>
                  </form>
                  <a class="btn btn-ghost btn-small" href="/files/export.csv?dir=%s&filter=%s">Экспорт CSV</a>
                </div>
                <div class="panel"><div class="panel-head">Каталог: %s</div>%s%s</div>""".formatted(
                WebUtil.esc(summary),
                dirLinks.toString(),
                WebUtil.esc(dirKey),
                WebUtil.esc(filter == null ? "" : filter),
                WebUtil.esc(dirKey),
                WebUtil.esc(filter == null ? "" : filter),
                WebUtil.esc(path == null ? "" : path),
                table, nav);
        return page("Файлы", "files", user, body, null);
    }

    /** CSV-экспорт списка файлов каталога. */
    static String filesCsv(String dirKey, String filter) {
        if (dirKey == null || dirKey.isBlank()) {
            dirKey = "RunFileDirectory";
        }
        var opts = opts();
        String path = opts == null ? "" : String.valueOf(opts.get(dirKey));
        File d = (path == null || "null".equals(path) || path.isBlank()) ? null : new File(path);
        File[] files = (d != null && d.isDirectory()) ? d.listFiles() : new File[0];
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        var fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        StringBuilder b = new StringBuilder("sep=;\n");
        b.append("File;Size;Modified\n");
        for (File f : files) {
            if (filter != null && !filter.isBlank()
                    && !f.getName().toLowerCase().contains(filter.toLowerCase())) {
                continue;
            }
            b.append(f.getName().replace(';', ',')).append(';')
                    .append(f.length()).append(';')
                    .append(fmt.format(new Date(f.lastModified()))).append('\n');
        }
        return b.toString();
    }

    @SuppressWarnings("unchecked")
    static Map<String, String> opts() {
        Map<String, Object> o = LocalRegSettings.getOptions();
        if (o == null) {
            o = ClassConstants.get_Options();
        }
        if (o == null) {
            return null;
        }
        Map<String, String> m = new LinkedHashMap<>();
        for (Object e : o.entrySet()) {
            var en = (Map.Entry<String, Object>) e;
            m.put(String.valueOf(en.getKey()), String.valueOf(en.getValue()));
        }
        return m;
    }

    // --------------------------------------------------------------- конфигурация

    static String configPage(WebSessions.User user) {
        var conf = OptionsSync.getConfig();
        var opts = opts();

        StringBuilder b = new StringBuilder("<div class=\"page-head\"><h1>Конфигурация</h1></div>\n");

        b.append("<div class=\"panel\"><div class=\"panel-head\">Sync.config</div><table class=\"kv\">");
        if (conf == null) {
            b.append("<tr><td>—</td><td>не загружен</td></tr>");
        } else {
            for (Object e : conf.entrySet()) {
                var en = (Map.Entry<Object, Object>) e;
                b.append("<tr><td>").append(WebUtil.esc(String.valueOf(en.getKey())))
                        .append("</td><td>").append(WebUtil.esc(String.valueOf(en.getValue()))).append("</td></tr>");
            }
        }
        b.append("</table></div>\n");

        b.append("<div class=\"panel\"><div class=\"panel-head\">Опции с сервера</div><table class=\"kv\">");
        if (opts == null || opts.isEmpty()) {
            b.append("<tr><td>—</td><td>не загружены (сервер недоступен?)</td></tr>");
        } else {
            List<String[]> rows = new ArrayList<>();
            for (var e : opts.entrySet()) {
                rows.add(new String[]{e.getKey(), e.getValue()});
            }
            rows.sort((x, y) -> x[0].compareToIgnoreCase(y[0]));
            for (String[] r : rows) {
                b.append("<tr><td>").append(WebUtil.esc(r[0])).append("</td><td>")
                        .append(WebUtil.esc(r[1])).append("</td></tr>");
            }
        }
        b.append("</table></div>\n");

        b.append("<div class=\"panel\"><div class=\"panel-head\">Каталоги клиента</div><table class=\"kv\">");
        for (Dir dd : DIRS) {
            String v = opts == null ? "" : String.valueOf(opts.get(dd.key()));
            if (v == null || "null".equals(v)) {
                v = "—";
            }
            b.append("<tr><td>").append(WebUtil.esc(dd.title() + " (" + dd.key() + ")"))
                    .append("</td><td>").append(WebUtil.esc(v)).append("</td></tr>");
        }
        b.append("</table></div>");
        return page("Конфигурация", "config", user, b.toString(), null);
    }

    // --------------------------------------------------------------- журнал

    static String logPage(String level, String text, WebSessions.User user) {
        var entries = WebServer.STATUS.logCopy(level, text, 500);
        String body = """
                <div class="page-head"><h1>Журнал</h1></div>
                <div class="filters">
                  <a href="/log"%s>Все</a>
                  <a href="/log?level=INFO"%s>INFO</a>
                  <a href="/log?level=ERROR"%s>ERROR</a>
                  <form method="get" action="/log" class="inline-form">
                    <input type="text" name="text" placeholder="поиск по тексту" value="%s">
                    <input type="hidden" name="level" value="%s">
                    <button type="submit" class="btn btn-small">Найти</button>
                  </form>
                </div>
                <div class="panel">%s</div>""".formatted(
                level == null || level.isBlank() ? " class=\"active\"" : "",
                "INFO".equalsIgnoreCase(level) ? " class=\"active\"" : "",
                "ERROR".equalsIgnoreCase(level) ? " class=\"active\"" : "",
                WebUtil.esc(text == null ? "" : text),
                WebUtil.esc(level == null ? "" : level),
                logTable(entries));
        return page("Журнал", "log", user, body, null);
    }

    static String logTable(List<WebStatus.StatusEntry> rows) {
        StringBuilder b = new StringBuilder("""
                <table class="table"><thead><tr><th>Время</th><th>Уровень</th><th>Сообщение</th></tr></thead><tbody>""");
        if (rows.isEmpty()) {
            b.append("<tr><td colspan=\"3\" class=\"empty\">Нет событий</td></tr>");
        } else {
            for (var r : rows) {
                String badge = "ERROR".equalsIgnoreCase(r.level()) ? "badge-error" : "badge-info";
                b.append("<tr><td class=\"nowrap\">").append(WebUtil.esc(r.time()))
                        .append("</td><td><span class=\"badge ").append(badge).append("\">")
                        .append(WebUtil.esc(r.level())).append("</span></td><td>")
                        .append(WebUtil.esc(r.message())).append("</td></tr>");
            }
        }
        return b.append("</tbody></table>").toString();
    }
}
