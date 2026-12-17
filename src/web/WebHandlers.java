package web;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javasync2.ClassConstants;
import javasync2.LocalRegSettings;
import javasync2.OptionsSync;

/**
 * Обработчики HTTP-маршрутов web-интерфейса (Java 6, com.sun.net.httpserver).
 *
 * @author dima
 */
public class WebHandlers {

    private WebHandlers() {
    }

    // ------------------------------------------------------------- разметка

    static String nav(String page) {
        return ""
                + "<header class=\"topbar\">"
                + "<div class=\"brand\">JavaSync2<span class=\"brand-sub\">синхронизация файлов</span></div>"
                + "<nav class=\"nav\">"
                + "<a href=\"/\"" + ("dashboard".equals(page) ? " class=\"active\"" : "") + ">Обзор</a>"
                + "<a href=\"/files\"" + ("files".equals(page) ? " class=\"active\"" : "") + ">Файлы</a>"
                + "<a href=\"/config\"" + ("config".equals(page) ? " class=\"active\"" : "") + ">Конфигурация</a>"
                + "<a href=\"/log\"" + ("log".equals(page) ? " class=\"active\"" : "") + ">Журнал</a>"
                + "</nav>"
                + "<div class=\"userbox\">"
                + "<span class=\"username\">%USERNAME%</span>"
                + "<a href=\"/logout\" class=\"btn btn-ghost btn-small\">Выход</a>"
                + "</div>"
                + "</header>";
    }

    static String page(String title, String pageId, String body, String scripts) {
        return "<!DOCTYPE html>\n"
                + "<html lang=\"ru\">\n"
                + "<head>\n"
                + "<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>" + WebServer.esc(title) + " — JavaSync2</title>\n"
                + "<link rel=\"stylesheet\" href=\"/static/style.css\">\n"
                + "</head>\n"
                + "<body>\n"
                + nav(pageId)
                + "<main>\n" + body + "\n</main>\n"
                + (scripts == null ? "" : scripts)
                + "\n</body>\n</html>";
    }

    // ------------------------------------------------------------- / обзор

    static String dashboard(String username) {
        WebStatus st = WebServer.STATUS;
        HashMap m = st.toMap();
        HashMap dirs = st.dirCounts();

        String cards = ""
                + "<div class=\"cards\">"
                + card(dirs.get("queue") == null ? "—" : String.valueOf(dirs.get("queue")), "Файлов в очереди")
                + card(String.valueOf(m.get("total_sent")), "Отправлено всего")
                + card(String.valueOf(m.get("total_errors")), "Ошибок всего")
                + card(String.valueOf(m.get("total_cycles")), "Циклов синхронизации")
                + "</div>";

        String syncRows = ""
                + kv("Клиент", "Работает (uptime " + uptime((Long) m.get("uptime_sec")) + ")")
                + kv("ID / серийный номер", WebServer.esc(String.valueOf(m.get("id"))) + " / " + WebServer.esc(String.valueOf(m.get("serial"))))
                + kv("IP станции", WebServer.esc(String.valueOf(m.get("ip"))))
                + kv("Сервер приложений", WebServer.esc(String.valueOf(m.get("server"))))
                + kv("Последний цикл", WebServer.esc(String.valueOf(m.get("last_sync"))))
                + kv("Отправлено в последнем цикле", String.valueOf(m.get("last_sent")))
                + kv("Ошибок в последнем цикле", String.valueOf(m.get("last_errors")))
                + kv("Файлов в архиве", dirs.get("archive") == null ? "—" : String.valueOf(dirs.get("archive")))
                + kv("Активных сессий", String.valueOf(m.get("active_sessions")))
                + kv("Версия", WebServer.esc(String.valueOf(m.get("version"))));

        String body = ""
                + "<div class=\"page-head\"><h1>Обзор</h1><span class=\"muted\">страница обновляется каждые 10 с</span></div>\n"
                + cards + "\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Состояние синхронизации</div>"
                + "<table class=\"kv\">" + syncRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последние события</div>"
                + logTable(st.logCopy(), 12)
                + "</div>";

        String script = "<script>\n"
                + "function refreshStatus(){\n"
                + "  var f=[].slice.call(arguments);f.push(function(){setTimeout(refreshStatus,10000);});\n"
                + "}\n"
                + "setInterval(function(){location.reload?0:0;},1000000000);\n"
                + "setTimeout(function(){window.location.reload(true);},10000);\n"
                + "</script>";

        return page("Обзор", "dashboard", body, script);
    }

    static String card(String value, String label) {
        return "<div class=\"card\"><div class=\"card-value\">" + WebServer.esc(value) + "</div>"
                + "<div class=\"card-label\">" + WebServer.esc(label) + "</div></div>";
    }

    static String kv(String k, String v) {
        return "<tr><td>" + WebServer.esc(k) + "</td><td>" + WebServer.esc(v) + "</td></tr>";
    }

    static String uptime(long sec) {
        if (sec < 0) {
            sec = 0;
        }
        long d = sec / 86400, h = (sec % 86400) / 3600, mnt = (sec % 3600) / 60;
        return d + " д " + h + " ч " + mnt + " мин";
    }

    static String logTable(List<String[]> rows, int limit) {
        StringBuffer b = new StringBuffer();
        b.append("<table class=\"table\"><thead><tr><th>Время</th><th>Уровень</th><th>Сообщение</th></tr></thead><tbody>");
        if (rows == null || rows.isEmpty()) {
            b.append("<tr><td colspan=\"3\" class=\"empty\">Нет событий</td></tr>");
        } else {
            int from = Math.max(0, rows.size() - limit);
            for (int i = rows.size() - 1; i >= from; i--) {
                String[] r = (String[]) rows.get(i);
                b.append("<tr><td class=\"nowrap\">" + WebServer.esc(r[0]) + "</td><td>"
                        + WebServer.esc(r[1]) + "</td><td>" + WebServer.esc(r[2]) + "</td></tr>");
            }
        }
        b.append("</tbody></table>");
        return b.toString();
    }

    // ------------------------------------------------------------- /login

    static String loginPage(String error, String next) {
        String body = "<div class=\"login-card\">"
                + "<div class=\"login-logo\">JavaSync2</div>"
                + "<div class=\"login-sub\">Вход в интерфейс синхронизации</div>"
                + (error == null || error.length() == 0 ? "" : "<div class=\"alert alert-error\">" + WebServer.esc(error) + "</div>")
                + "<form method=\"post\" action=\"/login\">"
                + "<input type=\"hidden\" name=\"next\" value=\"" + WebServer.esc(next == null ? "/" : next) + "\">"
                + "<label for=\"username\">Логин</label>"
                + "<input type=\"text\" id=\"username\" name=\"username\" required>"
                + "<label for=\"password\">Пароль</label>"
                + "<input type=\"password\" id=\"password\" name=\"password\" required>"
                + "<button type=\"submit\" class=\"btn btn-primary btn-block\">Войти</button>"
                + "</form>"
                + "<div class=\"login-note\">Пользователи: admin / operator<br>(локальная таблица web-интерфейса)</div>"
                + "</div>";
        String html = page("Вход", "", "<div class=\"login-wrap\">" + body + "</div>", null);
        // без верхней панели на странице входа
        return html.replace(nav(""), "");
    }

    // ------------------------------------------------------------- /files /config /log

    static String filesPage(String filter, String dirKey, int offset) {
        LinkedHashMap conf = OptionsSync.getConfig();
        HashMap opts = LocalRegSettings.getOptions();
        if (opts == null) {
            opts = ClassConstants.get_Options();
        }

        // набор каталогов клиента
        ArrayList<String[]> dirs = new ArrayList<String[]>();
        dirs.add(new String[]{"RunFileDirectory", "Очередь измерений"});
        dirs.add(new String[]{"ArchiveLocalDirectory", "Локальный архив"});
        dirs.add(new String[]{"MeasureFilesDirectory", "Обработанные замеры"});
        dirs.add(new String[]{"OriginalFilesDirectory", "Оригиналы файлов"});
        dirs.add(new String[]{"SetupFileDirectory", "Настройки/профили"});
        if (dirKey == null || dirKey.length() == 0) {
            dirKey = "RunFileDirectory";
        }

        String path = opts == null ? "" : String.valueOf(opts.get(dirKey));
        java.io.File d = (path == null || "null".equals(path)) ? null : new java.io.File(path);
        java.io.File[] files = (d != null && d.isDirectory()) ? d.listFiles() : new java.io.File[0];

        java.util.Arrays.sort(files, new java.util.Comparator<java.io.File>() {
            public int compare(java.io.File a, java.io.File b) {
                return Long.valueOf(b.lastModified()).compareTo(Long.valueOf(a.lastModified()));
            }
        });

        int total = 0;
        ArrayList<String[]> rows = new ArrayList<String[]>();
        for (int i = 0; i < files.length; i++) {
            String name = files[i].getName();
            if (filter != null && filter.length() > 0 && name.toLowerCase().indexOf(filter.toLowerCase()) < 0) {
                continue;
            }
            total++;
            rows.add(new String[]{name, String.valueOf(files[i].length()),
                        new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(files[i].lastModified()))});
        }

        final int LIMIT = 50;
        int from = Math.max(0, Math.min(offset, Math.max(0, rows.size() - LIMIT)));
        StringBuffer table = new StringBuffer();
        table.append("<table class=\"table\"><thead><tr><th>Файл</th><th>Размер</th><th>Изменён</th></tr></thead><tbody>");
        if (rows.isEmpty()) {
            table.append("<tr><td colspan=\"3\" class=\"empty\">Файлов нет (или каталог недоступен)</td></tr>");
        } else {
            for (int i = from; i < Math.min(from + LIMIT, rows.size()); i++) {
                String[] r = (String[]) rows.get(i);
                table.append("<tr><td>" + WebServer.esc(r[0]) + "</td><td class=\"nowrap\">"
                        + WebServer.fmtBytes(Long.parseLong(r[1])) + "</td><td class=\"nowrap\">" + r[2] + "</td></tr>");
            }
        }
        table.append("</tbody></table>");

        // переключатели каталогов + фильтр
        StringBuffer dirLinks = new StringBuffer();
        for (Iterator<String[]> it = dirs.iterator(); it.hasNext();) {
            String[] dd = it.next();
            String cls = dd[0].equals(dirKey) ? " class=\"active\"" : "";
            dirLinks.append("<a href=\"/files?dir=" + dd[0] + "\"" + cls + ">" + dd[1] + "</a>");
        }

        String nav = "";
        if (from > 0 || from + LIMIT < rows.size()) {
            nav = "<div class=\"pager\">"
                    + (from > 0 ? "<a class=\"btn btn-ghost btn-small\" href=\"/files?dir=" + dirKey + "&amp;offset=" + (from - LIMIT) + "&amp;filter=" + WebServer.esc(filter == null ? "" : filter) + "\">&larr; Новее</a>" : "")
                    + "<span class=\"pager-info\">показаны " + (rows.isEmpty() ? 0 : from + 1) + "–" + Math.min(from + LIMIT, rows.size()) + " из " + total + "</span>"
                    + (from + LIMIT < rows.size() ? "<a class=\"btn btn-ghost btn-small\" href=\"/files?dir=" + dirKey + "&amp;offset=" + (from + LIMIT) + "&amp;filter=" + WebServer.esc(filter == null ? "" : filter) + "\">Старее &rarr;</a>" : "")
                    + "</div>";
        }

        String body = "<div class=\"page-head\"><h1>Файлы</h1></div>\n"
                + "<div class=\"filters\">"
                + dirLinks.toString()
                + "<form method=\"get\" action=\"/files\" class=\"inline-form\">"
                + "<input type=\"hidden\" name=\"dir\" value=\"" + dirKey + "\">"
                + "<input type=\"text\" name=\"filter\" placeholder=\"фильтр по имени\" value=\"" + WebServer.esc(filter == null ? "" : filter) + "\">"
                + "<button type=\"submit\" class=\"btn btn-small\">Найти</button>"
                + "</form></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Каталог: " + WebServer.esc(path == null ? "" : path) + "</div>"
                + table.toString() + nav + "</div>";
        return page("Файлы", "files", body, null);
    }

    static String configPage() {
        LinkedHashMap conf = OptionsSync.getConfig();
        HashMap opts = LocalRegSettings.getOptions();
        if (opts == null) {
            opts = ClassConstants.get_Options();
        }

        StringBuffer b = new StringBuffer();
        b.append("<div class=\"page-head\"><h1>Конфигурация</h1></div>\n");

        // Sync.config
        b.append("<div class=\"panel\"><div class=\"panel-head\">Sync.config</div><table class=\"kv\">");
        if (conf == null) {
            b.append(kv("—", "не загружен"));
        } else {
            for (Iterator<Map.Entry> it = conf.entrySet().iterator(); it.hasNext();) {
                Map.Entry e = it.next();
                b.append(kv(String.valueOf(e.getKey()), String.valueOf(e.getValue())));
            }
        }
        b.append("</table></div>\n");

        // опции с сервера
        b.append("<div class=\"panel\"><div class=\"panel-head\">Опции с сервера</div><table class=\"kv\">");
        if (opts == null || opts.isEmpty()) {
            b.append(kv("—", "не загружены (сервер недоступен?)"));
        } else {
            ArrayList<String[]> rows = new ArrayList<String[]>();
            for (Iterator<Map.Entry> it = opts.entrySet().iterator(); it.hasNext();) {
                Map.Entry e = it.next();
                rows.add(new String[]{String.valueOf(e.getKey()), String.valueOf(e.getValue())});
            }
            java.util.Collections.sort(rows, new java.util.Comparator<String[]>() {
                public int compare(String[] a, String[] c) {
                    return a[0].compareToIgnoreCase(c[0]);
                }
            });
            for (Iterator<String[]> it = rows.iterator(); it.hasNext();) {
                String[] r = it.next();
                b.append(kv(r[0], r[1]));
            }
        }
        b.append("</table></div>\n");

        // каталоги
        b.append("<div class=\"panel\"><div class=\"panel-head\">Каталоги клиента</div><table class=\"kv\">");
        String[][] keys = {
            {"RunFileDirectory", "Очередь измерений"},
            {"ArchiveLocalDirectory", "Локальный архив"},
            {"MeasureFilesDirectory", "Обработанные замеры"},
            {"OriginalFilesDirectory", "Оригиналы файлов"},
            {"SetupFileDirectory", "Настройки/профили"}
        };
        for (int i = 0; i < keys.length; i++) {
            String v = opts == null ? "" : String.valueOf(opts.get(keys[i][0]));
            if (v == null || "null".equals(v)) {
                v = "—";
            }
            b.append(kv(keys[i][1] + " (" + keys[i][0] + ")", v));
        }
        b.append("</table></div>");
        return page("Конфигурация", "config", b.toString(), null);
    }

    static String logPage() {
        String body = "<div class=\"page-head\"><h1>Журнал</h1></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последние события (последние вверху)</div>"
                + logTable(WebServer.STATUS.logCopy(), 500)
                + "</div>";
        return page("Журнал", "log", body, null);
    }

    // ------------------------------------------------------------- JSON API

    static String jsonStatus() {
        HashMap m = WebServer.STATUS.toMap();
        HashMap dirs = WebServer.STATUS.dirCounts();
        StringBuffer b = new StringBuffer("{");
        appendJson(b, "status", m);
        b.append(",\"dirs\":");
        appendJson(b, "", dirs);
        b.append("}");
        return b.toString();
    }

    static void appendJson(StringBuffer b, String key, Map m) {
        if (key.length() > 0) {
            b.append("\"" + key + "\":");
        }
        b.append("{");
        boolean first = true;
        for (Iterator<Map.Entry> it = m.entrySet().iterator(); it.hasNext();) {
            Map.Entry e = it.next();
            if (!first) {
                b.append(",");
            }
            first = false;
            b.append("\"" + e.getKey() + "\":\"" + WebServer.esc(String.valueOf(e.getValue())) + "\"");
        }
        b.append("}");
    }

    static String jsonHealth() {
        return "{\"ok\":true,\"service\":\"JavaSync2 web\"}";
    }
}
