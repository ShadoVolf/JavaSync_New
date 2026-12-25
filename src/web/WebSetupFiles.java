package web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import javasync2.ClassConstants;
import javasync2.LocalRegSettings;
import javasync2.OptionsSync;
import javasync2.syncSetupFiles;
import javasync2.utyl;

/**
 * Страница «Файлы набора» (/setupfiles) web-интерфейса: файлы настройки
 * установки НА СЕРВЕРЕ (Setup_Machine_Files по коду набора
 * machines.Setup_M_Type ?? M_Type, кэш машины) и ПРИНУДИТЕЛЬНАЯ запись
 * всех или выбранных строк набора на диск ПК.
 *
 * Зачем: автоскачивание (syncSetupFiles.Restore_Setup) берёт только строки
 * Status='3' с кодом FileType, равным коду МАСКИ этого клиента
 * (get_File_Type). Строки, вставленные в набор вручную или выгруженные
 * с другой маской, автоскачивание не затрагивает — «в базе файлы все
 * есть, на диск не пишутся» (случай набора Setup_M_Type=27, W2200(72739)).
 * Страница показывает КАЖДУЮ строку набора с её Status/FileType (по ним
 * видно, почему автоскачивание её не берёт) и позволяет записать файлы
 * на диск напрямую (Send_Setup_File по ID строки → saveToDisk), минуя
 * фильтры. Под-папки Path строк создаются (saveToDisk → mkdirs).
 *
 * Просмотр — любому вошедшему пользователю; запись на диск — только
 * Администратору (как загрузка файлов на /files).
 *
 * @author dima
 */
public class WebSetupFiles {

    private WebSetupFiles() {
    }

    // ------------------------------------------------------------- данные

    /** Текущий сервер {String ip, Integer port} либо null (сервер не выбран). */
    private static Object[] currentServer() {
        HashMap srv = OptionsSync.getServer();
        if (srv == null || srv.get("IP") == null) {
            //сервер ещё не зафиксирован циклами — выбираем по режиму
            srv = javasync2.ServerSelect.apply();
        }
        if (srv == null || srv.get("IP") == null || srv.get("Port") == null) {
            return null;
        }
        int port;
        try {
            port = Integer.parseInt(String.valueOf(srv.get("Port")).trim());
        } catch (Exception ex) {
            return null;
        }
        return new Object[]{String.valueOf(srv.get("IP")), Integer.valueOf(port)};
    }

    /**
     * Код НАБОРА файлов установки (Setup_M_Type ?? M_Type) из кэша машины
     * (ClassConstants.get_Machine, обновляется циклами). null — кэша нет
     * (первый цикл ещё не выполнялся).
     */
    static String setupId() {
        HashMap machine = ClassConstants.get_Machine();
        if (machine == null) {
            return null;
        }
        return utyl.resolveSetupType(machine.get("Setup_Type"), machine.get("Type"));
    }

    /** Каталог файлов настройки на ПК (опция SetupFileDirectory); null — не настроен. */
    static String setupDir() {
        HashMap opts = LocalRegSettings.getOptions();
        if (opts == null) {
            opts = ClassConstants.get_Options();
        }
        Object p = opts == null ? null : opts.get("SetupFileDirectory");
        if (p == null || "null".equals(String.valueOf(p)) || String.valueOf(p).trim().length() == 0) {
            return null;
        }
        return String.valueOf(p);
    }

    /**
     * ID строк, отмеченных чекбоксами формы: ключи «f_<ID>». Выделено в
     * чистую функцию для самопроверки; ID сортируются по числу.
     */
    static List<String> selectedIds(Map<String, String> form) {
        List<String> ids = new ArrayList<String>();
        if (form == null) {
            return ids;
        }
        for (Iterator<String> it = form.keySet().iterator(); it.hasNext();) {
            String key = it.next();
            if (key.startsWith("f_")) {
                String id = key.substring(2).trim();
                if (id.length() > 0 && ids.indexOf(id) < 0) {
                    ids.add(id);
                }
            }
        }
        Collections.sort(ids, new Comparator<String>() {
            public int compare(String a, String b) {
                try {
                    return Long.valueOf(a.trim()).compareTo(Long.valueOf(b.trim()));
                } catch (NumberFormatException ex) {
                    return a.compareTo(b);
                }
            }
        });
        return ids;
    }

    // ------------------------------------------------------------- страница

    /** GET /setupfiles: список строк набора + формы принудительной записи. */
    static String page(String username, boolean isAdmin, String msg, String err) {
        String setupId = setupId();
        String dir = setupDir();
        Object[] srv = currentServer();

        StringBuffer body = new StringBuffer();
        body.append("<div class=\"page-head\"><h1>Файлы набора (Setup-файлы установки)</h1></div>\n");

        if (msg != null && msg.length() > 0) {
            body.append("<div class=\"alert alert-ok\">").append(WebServer.esc(msg)).append("</div>\n");
        }
        if (err != null && err.length() > 0) {
            body.append("<div class=\"alert alert-error\">").append(WebServer.esc(err)).append("</div>\n");
        }

        // условия страницы: сервер, код набора, каталог
        if (srv == null) {
            body.append("<div class=\"alert alert-error\">Сервер приложений не выбран"
                    + " (страница «Сервер», циклы синхронизации не запускались) — список набора недоступен</div>");
            return WebHandlers.page("Файлы набора", "setupfiles", username, body.toString(), null);
        }
        if (setupId == null) {
            body.append("<div class=\"alert alert-error\">Код набора файлов установки не определён:"
                    + " кэш машины пуст (первый цикл синхронизации ещё не выполнялся или сервер недоступен).</div>");
            return WebHandlers.page("Файлы набора", "setupfiles", username, body.toString(), null);
        }
        String ip = (String) srv[0];
        int port = ((Integer) srv[1]).intValue();

        // строки набора: ВСЕ (без фильтров Status/FileType автоскачивания);
        // null — сервер не ответил/вернул ошибку обработки (причина — в
        // журнале ошибок сервера; на странице честно показываем это)
        Vector rows = syncSetupFiles.listServerSet(ip, port, setupId);
        if (rows == null) {
            body.append("<div class=\"alert alert-error\">Сервер не ответил или вернул ошибку"
                    + " при чтении набора " + WebServer.esc(setupId)
                    + " — подробности в журнале сервера (ErrorLog) и в журнале клиента (/log)</div>");
            return WebHandlers.page("Файлы набора", "setupfiles", username, body.toString(), null);
        }

        int active = 0, inactive = 0, noStatus = 0;
        for (Iterator it = rows.iterator(); it.hasNext();) {
            HashMap r = (HashMap) it.next();
            String st = r.get("Status") == null ? "" : r.get("Status").toString().trim();
            if (st.length() == 0) {
                noStatus++;
            } else if (st.equals("3")) {
                active++;
            } else {
                inactive++;
            }
        }

        body.append("<div class=\"cards\">")
                .append(WebHandlers.card(String.valueOf(rows.size()), "строк в наборе " + setupId))
                .append(WebHandlers.card(String.valueOf(active), "активных (Status=3, автоскачивание)"))
                .append(WebHandlers.card(String.valueOf(inactive + noStatus), "не активных — автоскачивание НЕ тронет"))
                .append("</div>\n");

        body.append("<div class=\"panel\"><div class=\"panel-head\">Набор " + WebServer.esc(setupId)
                + " · сервер " + WebServer.esc(ip) + ":" + port
                + " · каталог на ПК: " + (dir == null ? "не настроен (SetupFileDirectory)" : WebServer.esc(dir))
                + "</div>\n");
        body.append("<div class=\"muted\" style=\"margin-bottom:8px\">Автоскачивание берёт только строки"
                + " Status='3' с кодом FileType, равным коду маски этого клиента. Принудительная запись"
                + " игнорирует фильтры и пишет файлы на диск напрямую; под-папки в Path создаются."
                + (isAdmin ? "" : " Запись на диск доступна только Администратору.") + "</div>\n");

        // таблица строк набора
        StringBuffer table = new StringBuffer();
        table.append("<form method=\"post\" action=\"/setupfiles/write\">");
        table.append("<table class=\"table\"><thead><tr><th></th><th>ID</th><th>Файл</th><th>Путь</th>"
                + "<th>MD5</th><th>Размер</th><th>Тип файла</th><th>Status</th><th>Дата</th></tr></thead><tbody>");
        if (rows.isEmpty()) {
            table.append("<tr><td colspan=\"9\" class=\"empty\">Строк набора нет (или сервер недоступен)"
                    + "</td></tr>");
        } else {
            for (Iterator it = rows.iterator(); it.hasNext();) {
                HashMap r = (HashMap) it.next();
                Object idv = r.get("ID");
                String id = idv == null ? "" : String.valueOf(idv);
                String st = r.get("Status") == null ? "" : r.get("Status").toString().trim();
                String stBadge;
                if (st.equals("3")) {
                    stBadge = "<span class=\"badge badge-ok\">3 · активен</span>";
                } else if (st.length() == 0) {
                    stBadge = "<span class=\"badge badge-error\">пусто · не активен</span>";
                } else {
                    stBadge = "<span class=\"badge badge-error\">" + WebServer.esc(st) + " · не активен</span>";
                }
                table.append("<tr><td>")
                        .append(id.length() == 0 ? "" : "<input type=\"checkbox\" name=\"f_" + WebServer.esc(id) + "\">")
                        .append("</td><td>").append(WebServer.esc(id))
                        .append("</td><td>").append(WebServer.esc(nvl(r.get("FileName"))))
                        .append("</td><td>").append(WebServer.esc(nvl(r.get("Path"))))
                        .append("</td><td class=\"nowrap\">").append(WebServer.esc(shorten(nvl(r.get("MD5")), 12)))
                        .append("</td><td class=\"nowrap\">").append(fmtSize(nvl(r.get("Size"))))
                        .append("</td><td>").append(WebServer.esc(nvl(r.get("FileType"))))
                        .append("</td><td>").append(stBadge)
                        .append("</td><td class=\"nowrap\">").append(WebServer.esc(nvl(r.get("Date"))))
                        .append("</td></tr>");
            }
        }
        table.append("</tbody></table>\n");

        if (isAdmin && !rows.isEmpty() && dir != null) {
            table.append("<div class=\"filters\">")
                    .append("<button type=\"submit\" class=\"btn btn-primary\">Записать отмеченные на ПК</button> ")
                    .append("<button type=\"submit\" class=\"btn\" name=\"all\" value=\"1\" ")
                    .append("onclick=\"return confirm('Записать ВСЕ файлы набора " + WebServer.esc(setupId))
                    .append(" (" + rows.size() + " шт.) на диск ПК?')\">Записать все файлы набора</button>")
                    .append("</div>\n");
        } else if (isAdmin && dir == null) {
            table.append("<div class=\"alert alert-error\">Каталог SetupFileDirectory не настроен"
                    + " в опциях программы — запись на диск недоступна</div>\n");
        }
        table.append("</form>");
        body.append(table.toString()).append("</div>\n");

        body.append("<div class=\"panel\"><div class=\"panel-head\">Почему файл не скачивается автоматически</div>\n"
                + "<div class=\"muted\">Автоскачивание (цикл файлов установки) запрашивает набор с фильтрами:"
                + " <b>M_Type</b> = код набора (Setup_M_Type ?? M_Type этой установки), <b>Status</b>='3' и"
                + " <b>FileType</b> = код маски клиента (сервлет get_File_Type по маске из опции SetupFiltr)."
                + " Строка набора не скачается, если её Status не '3' или её FileType не совпадает с кодом"
                + " маски (например, строка вставлена в БД вручную). Подробный лог запросов — полный журнал"
                + " (страница «Настройки»), события с меткой [SETUP]; принудительная запись с этой страницы"
                + " обходит оба фильтра.</div></div>\n");

        return WebHandlers.page("Файлы набора", "setupfiles", username, body.toString(), null);
    }

    // ------------------------------------------------------------- запись

    /**
     * POST /setupfiles/write: принудительная запись файлов набора на диск ПК
     * — отмеченных чекбоксами (f_<ID>) или всех (all=1). Без фильтров
     * Status/FileType. Возвращает {ok("1"/"0"), сообщение для страницы};
     * подробности по каждой строке — в журнал web (страница /log).
     */
    static String[] write(String username, Map<String, String> form) {
        String setupId = setupId();
        if (setupId == null) {
            return new String[]{"0", "Код набора не определён (кэш машины пуст — дождитесь первого цикла синхронизации)"};
        }
        String dir = setupDir();
        if (dir == null) {
            return new String[]{"0", "Каталог SetupFileDirectory не настроен в опциях программы"};
        }
        Object[] srv = currentServer();
        if (srv == null) {
            return new String[]{"0", "Сервер приложений не выбран — скачивание недоступно"};
        }
        String ip = (String) srv[0];
        int port = ((Integer) srv[1]).intValue();

        boolean all = "1".equals(form.get("all"));
        List<String> ids = selectedIds(form);
        Vector rows = syncSetupFiles.listServerSet(ip, port, setupId);
        if (rows == null) {
            return new String[]{"0", "Сервер не ответил или вернул ошибку при чтении набора "
                    + setupId + " — подробности в журнале (/log) и в ErrorLog сервера"};
        }
        Vector chosen = new Vector();
        for (Iterator it = rows.iterator(); it.hasNext();) {
            HashMap r = (HashMap) it.next();
            if (all || (r.get("ID") != null && ids.indexOf(String.valueOf(r.get("ID"))) >= 0)) {
                chosen.addElement(r);
            }
        }
        if (chosen.isEmpty()) {
            return new String[]{"0", "Не выбрано ни одной строки набора (или список строк пуст)"};
        }

        utyl u = new utyl();
        int ok = 0, empty = 0, fail = 0;
        StringBuffer failNames = new StringBuffer();
        for (Iterator it = chosen.iterator(); it.hasNext();) {
            HashMap row = (HashMap) it.next();
            Object idv = row.get("ID");
            String name = nvl(row.get("FileName"));
            if (idv == null || name.length() == 0) {
                //строка без ID/имени не скачивается — как в автоскачивании
                fail++;
                failNames.append("(строка без ID/имени) ");
                continue;
            }
            String id = String.valueOf(idv);
            try {
                HashMap data = syncSetupFiles.downloadServerFile(ip, port, id);
                if (data.size() > 0 && data.get("File") != null && data.get("FileName") != null) {
                    u.saveToDisk(data, dir);
                    java.io.File saved = new java.io.File(utyl.setupSavePath(data, dir));
                    if (saved.exists() && saved.length() == (long) ((byte[]) data.get("File")).length) {
                        ok++;
                        WebServer.STATUS.log("INFO",
                                "Файлы набора: принудительная запись " + name
                                        + " (ID " + id + ") → " + saved.getPath(),
                                "Setup set: force write " + name + " (ID " + id + ") -> " + saved.getPath());
                    } else {
                        fail++;
                        failNames.append(name + " (не записался) ");
                        WebServer.STATUS.log("ERROR",
                                "Файлы набора: принудительная запись " + name + " (ID " + id
                                        + ") не выполнена — файл не появился на диске " + saved.getPath(),
                                "Setup set: force write " + name + " (ID " + id + ") failed - file not on disk");
                    }
                } else {
                    empty++;
                    failNames.append(name + (data.get("Error") != null
                            ? " (" + data.get("Error") + ") " : " (нет данных) "));
                    WebServer.STATUS.log("ERROR",
                            "Файлы набора: файл " + name + " (ID " + id
                                    + ") не получен с сервера (строка без данных BLOB или нет связи)",
                            "Setup set: file " + name + " (ID " + id + ") not received from server");
                }
            } catch (Throwable tex) {
                fail++;
                failNames.append(name + " (" + tex + ") ");
                WebServer.STATUS.log("ERROR",
                        "Файлы набора: ошибка записи " + name + " (ID " + id + "): " + tex,
                        "Setup set: write error " + name + " (ID " + id + "): " + tex);
            }
        }
        String summary = "Записано на диск: " + ok + " из " + chosen.size()
                + (empty > 0 ? ", не получено: " + empty : "")
                + (fail > 0 ? ", с ошибкой: " + fail : "")
                + (failNames.length() > 0 ? " — " + failNames.toString().trim() : "")
                + ". Подробности — в журнале (/log).";
        boolean failed = (fail + empty) > 0;
        WebServer.STATUS.log(failed ? "ERROR" : "INFO",
                "Файлы набора " + setupId + ": принудительная запись — " + summary,
                "Setup set " + setupId + ": force write - " + summary);
        return new String[]{failed ? "0" : "1", summary};
    }

    // ------------------------------------------------------------- helpers

    private static String nvl(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    /** Короткий MD5 для таблицы (первые N символов). */
    private static String shorten(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** Размер из строки БД в читаемом виде; нечисловое значение — как есть. */
    private static String fmtSize(String size) {
        try {
            return WebServer.fmtBytes(Long.parseLong(size));
        } catch (NumberFormatException ex) {
            return size;
        }
    }
}
