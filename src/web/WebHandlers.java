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

    static String nav(String page, String username) {
        //Серийный номер установки рядом с названием — на всех страницах с панелью
        String serial = WebServer.serialNumber();
        String brandSub = (serial.length() > 0 ? "установка № " + serial + " · " : "")
                + "синхронизация файлов";
        return ""
                + "<header class=\"topbar\">"
                + "<div class=\"brand\">JavaSync2<span class=\"brand-sub\">" + WebServer.esc(brandSub) + "</span></div>"
                + "<nav class=\"nav\">"
                + "<a href=\"/\"" + ("dashboard".equals(page) ? " class=\"active\"" : "") + ">Обзор</a>"
                + "<a href=\"/w2200\"" + ("w2200".equals(page) ? " class=\"active\"" : "") + ">W2200</a>"
                + "<a href=\"/kh7700\"" + ("kh7700".equals(page) ? " class=\"active\"" : "") + ">KH7700</a>"
                + "<a href=\"/tts100\"" + ("tts100".equals(page) ? " class=\"active\"" : "") + ">TTS-100</a>"
                + "<a href=\"/w5250\"" + ("w5250".equals(page) ? " class=\"active\"" : "") + ">W-5250S</a>"
                + "<a href=\"/kh2200\"" + ("kh2200".equals(page) ? " class=\"active\"" : "") + ">KH2200</a>"
                + "<a href=\"/server\"" + ("server".equals(page) ? " class=\"active\"" : "") + ">Сервер</a>"
                + "<a href=\"/files\"" + ("files".equals(page) ? " class=\"active\"" : "") + ">Файлы</a>"
                + "<a href=\"/setupfiles\"" + ("setupfiles".equals(page) ? " class=\"active\"" : "") + ">Файлы набора</a>"
                + "<a href=\"/settings\"" + ("settings".equals(page) ? " class=\"active\"" : "") + ">Настройки</a>"
                + "<a href=\"/config\"" + ("config".equals(page) ? " class=\"active\"" : "") + ">Конфигурация</a>"
                + "<a href=\"/log\"" + ("log".equals(page) ? " class=\"active\"" : "") + ">Журнал</a>"
                + "</nav>"
                + "<div class=\"userbox\">"
                + "<button class=\"theme-toggle\" onclick=\"toggleTheme()\" title=\"Переключить тему\">◐ тема</button>"
                + "<span class=\"username\">" + WebServer.esc(username) + "</span>"
                + "<a href=\"/logout\" class=\"btn btn-ghost btn-small\">Выход</a>"
                + "</div>"
                + "</header>";
    }

    static String nav(String page) {
        //Без имени пользователя — для страницы входа (панель вырезается)
        return nav(page, "");
    }

    static String page(String title, String pageId, String body, String scripts) {
        return page(title, pageId, "", body, scripts);
    }

    static String page(String title, String pageId, String username, String body, String scripts) {
        return pageFull(title + " — JavaSync2", pageId, username, body, scripts);
    }

    /**
     * Страница с полностью заданным <title> — страница входа использует
     * серийный номер установки вместо названия программы.
     */
    static String pageFull(String fullTitle, String pageId, String username, String body, String scripts) {
        return "<!DOCTYPE html>\n"
                + "<html lang=\"ru\">\n"
                + "<head>\n"
                + "<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>" + WebServer.esc(fullTitle) + "</title>\n"
                + "<link rel=\"stylesheet\" href=\"/static/style.css\">\n"
                + CSS.THEME_JS
                + "</head>\n"
                + "<body>\n"
                + nav(pageId, username)
                + "<main>\n" + body + "\n</main>\n"
                + (scripts == null ? "" : scripts)
                + "\n</body>\n</html>";
    }

    // ------------------------------------------------------------- / обзор

    static String dashboard(String username) {
        WebStatus st = WebServer.STATUS;
        HashMap m = st.toMap();
        HashMap dirs = st.dirCounts();
        Map mon = WebMonitor.snapshot();

        String cards = ""
                + "<div class=\"cards\">"
                + (WebServer.serialNumber().length() > 0
                        ? card("№ " + WebServer.serialNumber(), "Серийный номер установки") : "")
                + w2200Card()
                + kh7700Card()
                + tts100Card()
                + w5250Card()
                + kh2200Card()
                + card(dirs.get("queue") == null ? "—" : String.valueOf(dirs.get("queue")), "Файлов в очереди")
                + card(String.valueOf(m.get("total_sent")), "Отправлено всего")
                + card(String.valueOf(m.get("total_errors")), "Ошибок всего")
                + card(String.valueOf(m.get("total_cycles")), "Циклов синхронизации")
                + card(String.valueOf(mon.get("cpu_system")), "CPU системы")
                + "</div>";

        String syncRows = ""
                + kv("Клиент", "Работает (uptime " + uptime((Long) m.get("uptime_sec")) + ")")
                + kvHtml("Циклы синхронизации", javasync2.SyncController.isRunning()
                        ? "<span class=\"badge badge-ok\">Работают</span>"
                        + " (перезапусков из web: " + javasync2.SyncController.restarts() + ")"
                        : "<span class=\"badge badge-error\">Остановлены</span>")
                + kvHtml("Тип настроек (Setup_M_Type)", st.setupType.length() > 0
                        ? "<b>" + WebServer.esc(st.setupType) + "</b> — код набора файлов установки"
                        + (javasync2.SyncController.setupCyclePending()
                                ? " <span class=\"badge badge-error\" title=\"Цикл файлов установки ещё не запущен: ждёт полной загрузки web-интерфейса\">цикл ждёт загрузки web</span>"
                                : "")
                        : "—")
                + kv("ID / серийный номер", WebServer.esc(String.valueOf(m.get("id"))) + " / " + WebServer.esc(String.valueOf(m.get("serial"))))
                + kv("IP станции", WebServer.esc(String.valueOf(m.get("ip"))))
                + kv("Сервер синхронизации (выбранный)", WebServer.esc(String.valueOf(m.get("server"))))
                + kv("Последний цикл", WebServer.esc(String.valueOf(m.get("last_sync"))))
                + kv("Файлов в архиве", dirs.get("archive") == null ? "—" : String.valueOf(dirs.get("archive")))
                + kv("Активных сессий", String.valueOf(m.get("active_sessions")))
                + kv("Режим входа", WebAuth.modeTitle())
                + kv("Версия", WebServer.esc(String.valueOf(m.get("version"))));

        String resRows = ""
                + kv("CPU системы", String.valueOf(mon.get("cpu_system")) + " (" + String.valueOf(mon.get("cpu_cores")) + " ядер, load " + String.valueOf(mon.get("load_average")) + ")")
                + kv("CPU процесса JavaSync2", String.valueOf(mon.get("cpu_process")))
                + kv("Память системы", String.valueOf(mon.get("ram_used_pct")) + " занято из " + String.valueOf(mon.get("ram_total_gb")) + " ГБ")
                + kv("Память процесса (куча JVM)", String.valueOf(mon.get("heap_used_mb")) + " из " + String.valueOf(mon.get("heap_max_mb")) + " МБ (" + String.valueOf(mon.get("heap_pct")) + ")")
                + kv("Диск (каталог станции)", WebMonitor.diskSummary((Map) mon.get("disks")))
                + kv("ОС / Java / PID", String.valueOf(mon.get("os")) + " / " + String.valueOf(mon.get("java")) + " / " + String.valueOf(mon.get("pid")));

        String body = ""
                + "<div class=\"page-head\"><h1>Обзор</h1><span class=\"muted\">страница обновляется каждые 10 с</span></div>\n"
                + cards + "\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Состояние синхронизации</div>"
                + "<table class=\"kv\">" + syncRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Ресурсы ПК и процесса</div>"
                + "<table class=\"kv\">" + resRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последние события</div>"
                + logTable(st.logCopy(), 12)
                + "</div>";

        String script = "<script>\n"
                + "function refreshStatus(){\n"
                + "  var x=null; if(window.XMLHttpRequest){x=new XMLHttpRequest();}else if(window.ActiveXObject){x=new ActiveXObject('Microsoft.XMLHTTP');}\n"
                + "  if(!x){setTimeout(function(){window.location.reload(true);},10000);return;}\n"
                + "  x.open('GET','/api/status',true);\n"
                + "  x.onreadystatechange=function(){\n"
                + "    if(x.readyState==4){setTimeout(function(){window.location.reload(true);},10000);}\n"
                + "  };\n"
                + "  x.send(null);\n"
                + "}\n"
                + "setTimeout(function(){window.location.reload(true);},10000);\n"
                + "</script>";

        return page("Обзор", "dashboard", username, body, script);
    }

    static String card(String value, String label) {
        return "<div class=\"card\"><div class=\"card-value\">" + WebServer.esc(value) + "</div>"
                + "<div class=\"card-label\">" + WebServer.esc(label) + "</div></div>";
    }

    /** Карточка «Камеры W2200» для страницы «Обзор» (пустая, если данных нет). */
    static String w2200Card() {
        ArrayList ch = javasync2.ScreenShotSync.lastChambers();
        if (ch.isEmpty()) {
            return "";
        }
        int run = 0, warn = 0, err = 0;
        for (int i = 0; i < ch.size(); i++) {
            HashMap r = (HashMap) ch.get(i);
            if ("RUN".equalsIgnoreCase(String.valueOf(r.get("Status")))) {
                run++;
            }
            String a = String.valueOf(r.get("Alarm")).toUpperCase();
            if ("ERROR".equals(a)) {
                err++;
            } else if ("WARNING".equals(a)) {
                warn++;
            }
        }
        String extra = err > 0 ? ", ошибок: " + err
                : (warn > 0 ? ", warning: " + warn : "");
        return card(run + " из " + ch.size(), "Камеры W2200 работают" + extra);
    }

    /** Карточка «Камера KH7700» для страницы «Обзор» (пустая, если данных нет). */
    static String kh7700Card() {
        String state = javasync2.KH7700ShotSync.lastState();
        if (state.length() == 0) {
            return "";
        }
        boolean run = "ACTIVE".equals(state);
        String extra = "";
        if (run) {
            String temp = javasync2.KH7700ShotSync.lastTempText();
            if (temp.length() > 0) {
                extra = ", камера " + temp;
            }
        }
        return card(run ? "Измерение" : "Ожидание", "Камера KH7700" + extra);
    }

    /** Карточка «Камеры TTS-100» для страницы «Обзор» (пустая, если данных нет). */
    static String tts100Card() {
        List cams = javasync2.TTSShotSync.lastCameras();
        if (cams == null || cams.isEmpty()) {
            return "";
        }
        int run = 0, err = 0;
        for (int i = 0; i < cams.size(); i++) {
            HashMap r = (HashMap) cams.get(i);
            if ("RUN".equals(r.get("State"))) {
                run++;
            }
            if ("ERROR".equals(r.get("State"))) {
                err++;
            }
        }
        String label = err > 0 ? "Камеры TTS-100, ошибок: " + err : "Камеры TTS-100 работают";
        return card(run + " из " + cams.size(), label);
    }

    /** Карточка «Установка W-5250S» для страницы «Обзор» (пустая, если данных нет). */
    static String w5250Card() {
        String state = javasync2.W5250ShotSync.lastState();
        if (state.length() == 0) {
            return "";
        }
        String stateRu = javasync2.W5250ShotSync.lastStateRu();
        return card(stateRu, "Установка W-5250S");
    }

    /** Карточка «Установка KH2200» для страницы «Обзор» (пустая, если данных нет). */
    static String kh2200Card() {
        String state = javasync2.KH2200ShotSync.lastState();
        if (state.length() == 0) {
            return "";
        }
        String stateRu = javasync2.KH2200ShotSync.lastStateRu();
        return card(stateRu, "Установка KH2200");
    }

    // ------------------------------------------------------------- /kh7700

    /**
     * Страница «Состояние KH7700»: локальные данные последнего цикла
     * KH7700ShotSync — состояние единственной камеры установки (ACTIVE —
     * измерение идёт / PASSIVE — ожидание; у установки KH7700 только одна
     * камера), температура камеры, файл данных и последний аннотированный
     * скриншот экрана установки. Источник — static-поля
     * javasync2.KH7700ShotSync.
     */
    static String kh7700Page(String username) {
        String state = javasync2.KH7700ShotSync.lastState();
        byte[] shot = javasync2.KH7700ShotSync.lastShot();
        long cycleMs = javasync2.KH7700ShotSync.lastCycleMs();

        // ---- таблица состояния камеры ----
        StringBuffer cams = new StringBuffer();
        cams.append("<table class=\"table\">"
                + "<thead><tr><th>Камера</th><th>Состояние</th><th>Температура камеры</th>"
                + "<th>Файл данных</th><th>Сообщение</th><th>Время</th></tr></thead><tbody>");
        if (state.length() == 0) {
            String why = cycleMs > 0
                    ? "Окно KH7700 на экране не найдено (ПО камеры не запущено?) — см. журнал"
                    : "Данных ещё нет: цикл скриншотов KH7700 не выполнялся — см. журнал";
            cams.append("<tr><td colspan=\"6\" class=\"empty\">" + WebServer.esc(why) + "</td></tr>");
        } else {
            boolean run = "ACTIVE".equals(state);
            String badge = run
                    ? "<span class=\"badge badge-ok\">Измерение (ACTIVE)</span>"
                    : "<span class=\"badge badge-info\">Ожидание (PASSIVE)</span>";
            String temp = javasync2.KH7700ShotSync.lastTempText();
            String file = javasync2.KH7700ShotSync.lastDataFile();
            String message = javasync2.KH7700ShotSync.lastMessage();
            if (!run && message.length() > 0) {
                badge = "<span class=\"badge badge-warn\">Замер завершён</span>";
            }
            cams.append("<tr><td class=\"nowrap\">Камера 1 (одна на установку)</td>")
                    .append("<td>" + badge + "</td>")
                    .append("<td class=\"nowrap\">" + WebServer.esc(temp.length() > 0 ? temp : "—") + "</td>")
                    .append("<td class=\"nowrap\">" + WebServer.esc(file.length() > 0 ? file : "—") + "</td>")
                    .append("<td>" + WebServer.esc(message.length() > 0 ? message : "—") + "</td>")
                    .append("<td class=\"nowrap\">" + WebServer.esc(javasync2.KH7700ShotSync.lastCycleTime()) + "</td></tr>");
        }
        cams.append("</tbody></table>");

        // ---- последний скриншот ----
        String shotHtml;
        if (shot != null && shot.length > 0) {
            shotHtml = "<a href=\"/kh7700/shot.png\" target=\"_blank\" title=\"Открыть в полном размере\">"
                    + "<img src=\"/kh7700/shot.png\" alt=\"Скриншот KH7700\" class=\"shot-img\"></a>"
                    + "<div class=\"muted\" style=\"margin-top:8px\">Снят: "
                    + WebServer.esc(javasync2.KH7700ShotSync.lastCycleTime())
                    + " · размер " + WebServer.fmtBytes(shot.length)
                    + " · клик открывает полноразмерный PNG (аннотирован рамками статуса, "
                    + "температуры камеры и файла данных)</div>";
        } else {
            shotHtml = "<div style=\"text-align:center;color:var(--muted);padding:24px 0\">"
                    + "Скриншот ещё не снят — появится после первого цикла ScreenShotSync "
                    + "(интервал — опция ScreenShotIntervalMin)</div>";
        }

        // ---- отправка на сервер ----
        String infoRows = ""
                + kv("Последний цикл анализа экрана", cycleMs > 0
                        ? WebServer.fmtDateTime(cycleMs) : "—")
                + kv("Отправка состояния на сервер",
                        noteWithTime(javasync2.KH7700ShotSync.lastSendNote(),
                                javasync2.KH7700ShotSync.lastStatusSentMs()))
                + kv("Отправка скриншота на сервер",
                        noteWithTime(javasync2.KH7700ShotSync.lastShotNote(),
                                javasync2.KH7700ShotSync.lastShotSentMs()));

        String body = ""
                + "<div class=\"page-head\"><h1>Состояние установки KH7700</h1>"
                + "<span class=\"muted\">данные клиента (последний цикл ScreenShotSync), обновление каждые 30 с</span></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Камера (распознавание экрана: ACTIVE/PASSIVE)</div>"
                + cams.toString() + "</div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Отправка на сервер</div>"
                + "<table class=\"kv\">" + infoRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последний скриншот экрана установки</div>"
                + shotHtml + "</div>";

        String script = "<script>\n"
                + "setTimeout(function(){window.location.reload(true);},30000);\n"
                + "</script>";
        return page("Состояние KH7700", "kh7700", username, body, script);
    }

    // ------------------------------------------------------------ /tts100

    /**
     * Страница «Состояние TTS-100»: локальные данные последнего цикла
     * TTSShotSync — ДВЕ камеры установки (первая сверху, вторая снизу),
     * состояние каждой определяется по строке сообщения панели
     * (Soaking/Measure/Position = работа, Test complete/Idle = тест
     * завершён/простой, Error = ошибка -> чат и лог), плюс температура
     * камеры и последний аннотированный скриншот экрана. Источник —
     * static-поля javasync2.TTSShotSync.
     */
    static String tts100Page(String username) {
        List cams = javasync2.TTSShotSync.lastCameras();
        byte[] shot = javasync2.TTSShotSync.lastShot();
        long cycleMs = javasync2.TTSShotSync.lastCycleMs();

        // ---- таблица состояния камер ----
        StringBuffer camsHtml = new StringBuffer();
        camsHtml.append("<table class=\"table\">"
                + "<thead><tr><th>Камера</th><th>Состояние</th><th>Сообщение статуса</th>"
                + "<th>Температура</th><th>Тревога</th><th>Время</th></tr></thead><tbody>");
        if (cams == null || cams.isEmpty()) {
            String why = cycleMs > 0
                    ? "Окно TTS-100 на экране не найдено (ПО камеры не запущено?) — см. журнал"
                    : "Данных ещё нет: цикл скриншотов TTS-100 не выполнялся — см. журнал";
            camsHtml.append("<tr><td colspan=\"6\" class=\"empty\">"
                    + WebServer.esc(why) + "</td></tr>");
        } else {
            for (int i = 0; i < cams.size(); i++) {
                HashMap r = (HashMap) cams.get(i);
                String state = String.valueOf(r.get("State"));
                String badge;
                if ("ERROR".equals(state)) {
                    badge = "<span class=\"badge badge-error\">ОШИБКА</span>";
                } else if ("RUN".equals(state)) {
                    badge = "<span class=\"badge badge-ok\">Работаем (RUN)</span>";
                } else if ("IDLE".equals(state)) {
                    badge = "<span class=\"badge badge-info\">Тест завершён (Idle)</span>";
                } else if ("NOT_VISIBLE".equals(state)) {
                    badge = "<span class=\"badge badge-warn\">Стоим (камеры не видны)</span>";
                } else {
                    badge = "<span class=\"badge\">нет данных</span>";
                }
                String msg = String.valueOf(r.get("Message"));
                String temp = String.valueOf(r.get("TempText"));
                String alarm = String.valueOf(r.get("Alarm"));
                camsHtml.append("<tr><td class=\"nowrap\">Камера ")
                        .append(WebServer.esc(String.valueOf(r.get("Camera"))))
                        .append(" (")
                        .append(i == 0 ? "верхняя" : "нижняя")
                        .append(")</td>")
                        .append("<td>" + badge + "</td>")
                        .append("<td>" + WebServer.esc(msg.length() > 0 ? msg : "—") + "</td>")
                        .append("<td class=\"nowrap\">" + WebServer.esc(temp.length() > 0 ? temp : "—") + "</td>")
                        .append("<td>" + WebServer.esc(alarm) + "</td>")
                        .append("<td class=\"nowrap\">" + WebServer.esc(String.valueOf(r.get("DateTime")))
                                + "</td></tr>");
            }
        }
        camsHtml.append("</tbody></table>");

        // ---- последний скриншот ----
        String shotHtml;
        if (shot != null && shot.length > 0) {
            shotHtml = "<a href=\"/tts100/shot.png\" target=\"_blank\" title=\"Открыть в полном размере\">"
                    + "<img src=\"/tts100/shot.png\" alt=\"Скриншот TTS-100\" class=\"shot-img\"></a>"
                    + "<div class=\"muted\" style=\"margin-top:8px\">Снят: "
                    + WebServer.esc(javasync2.TTSShotSync.lastCycleTime())
                    + " · размер " + WebServer.fmtBytes(shot.length)
                    + " · клик открывает полноразмерный PNG (аннотирован рамками состояний "
                    + "камер и температур)</div>";
        } else {
            shotHtml = "<div style=\"text-align:center;color:var(--muted);padding:24px 0\">"
                    + "Скриншот ещё не снят — появится после первого цикла ScreenShotSync "
                    + "(интервал — опция ScreenShotIntervalMin)</div>";
        }

        // ---- отправка на сервер ----
        String infoRows = ""
                + kv("Последний цикл анализа экрана", cycleMs > 0
                        ? WebServer.fmtDateTime(cycleMs) : "—")
                + kv("Отправка состояния на сервер",
                        noteWithTime(javasync2.TTSShotSync.lastSendNote(),
                                javasync2.TTSShotSync.lastStatusSentMs()))
                + kv("Отправка скриншота на сервер",
                        noteWithTime(javasync2.TTSShotSync.lastShotNote(),
                                javasync2.TTSShotSync.lastShotSentMs()));

        String body = ""
                + "<div class=\"page-head\"><h1>Состояние установки TTS-100</h1>"
                + "<span class=\"muted\">данные клиента (последний цикл ScreenShotSync), обновление каждые 30 с</span></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Камеры (распознавание экрана: "
                + "статус по сообщению панели — Soaking/Measure/Position = работа, "
                + "Test complete/Idle = завершено, Error = ошибка)</div>"
                + camsHtml.toString() + "</div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Отправка на сервер</div>"
                + "<table class=\"kv\">" + infoRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последний скриншот экрана установки</div>"
                + shotHtml + "</div>";

        String script = "<script>\n"
                + "setTimeout(function(){window.location.reload(true);},30000);\n"
                + "</script>";
        return page("Состояние TTS-100", "tts100", username, body, script);
    }

    // -------------------------------------------------------------- /w5250

    /**
     * Страница «Состояние W-5250S»: локальные данные последнего цикла
     * W5250ShotSync — старт/стоп установки Saunders W-5250S Plater по
     * строке статуса окна («Ready» — стоит, «Measuring…»/«Plating…»/
     * другое — работа; другие параметры не снимаются) и последний
     * аннотированный скриншот экрана установки. Источник — static-поля
     * javasync2.W5250ShotSync.
     */
    static String w5250Page(String username) {
        String state = javasync2.W5250ShotSync.lastState();
        byte[] shot = javasync2.W5250ShotSync.lastShot();
        long cycleMs = javasync2.W5250ShotSync.lastCycleMs();

        // ---- таблица состояния ----
        StringBuffer cams = new StringBuffer();
        cams.append("<table class=\"table\">"
                + "<thead><tr><th>Установка</th><th>Состояние</th><th>Сообщение статуса</th>"
                + "<th>Время</th></tr></thead><tbody>");
        if (state.length() == 0) {
            String why = cycleMs > 0
                    ? "Окно W-5250S на экране не найдено (ПО установки не запущено?) — см. журнал"
                    : "Данных ещё нет: цикл скриншотов W-5250S не выполнялся — см. журнал";
            cams.append("<tr><td colspan=\"4\" class=\"empty\">" + WebServer.esc(why) + "</td></tr>");
        } else {
            String badge;
            if (javasync2.W5250ScreenAnalyzer.STATE_RUN.equals(state)) {
                badge = "<span class=\"badge badge-ok\">Работаем (RUN)</span>";
            } else if (javasync2.W5250ScreenAnalyzer.STATE_STOP.equals(state)) {
                badge = "<span class=\"badge badge-error\">Стоим (STOP)</span>";
            } else {
                badge = "<span class=\"badge\">Статус не распознан</span>";
            }
            String msg = javasync2.W5250ShotSync.lastMessage();
            cams.append("<tr><td class=\"nowrap\">W-5250S (одна на установку)</td>")
                    .append("<td>" + badge + "</td>")
                    .append("<td>" + WebServer.esc(msg.length() > 0 ? msg : "—") + "</td>")
                    .append("<td class=\"nowrap\">" + WebServer.esc(javasync2.W5250ShotSync.lastCycleTime())
                            + "</td></tr>");
        }
        cams.append("</tbody></table>");

        // ---- последний скриншот ----
        String shotHtml;
        if (shot != null && shot.length > 0) {
            shotHtml = "<a href=\"/w5250/shot.png\" target=\"_blank\" title=\"Открыть в полном размере\">"
                    + "<img src=\"/w5250/shot.png\" alt=\"Скриншот W-5250S\" class=\"shot-img\"></a>"
                    + "<div class=\"muted\" style=\"margin-top:8px\">Снят: "
                    + WebServer.esc(javasync2.W5250ShotSync.lastCycleTime())
                    + " · размер " + WebServer.fmtBytes(shot.length)
                    + " · клик открывает полноразмерный PNG (аннотирован рамками надписи "
                    + "«W-5250S» и строки статуса)</div>";
        } else {
            shotHtml = "<div style=\"text-align:center;color:var(--muted);padding:24px 0\">"
                    + "Скриншот ещё не снят — появится после первого цикла ScreenShotSync "
                    + "(интервал — опция ScreenShotIntervalMin)</div>";
        }

        // ---- отправка на сервер ----
        String infoRows = ""
                + kv("Последний цикл анализа экрана", cycleMs > 0
                        ? WebServer.fmtDateTime(cycleMs) : "—")
                + kv("Отправка состояния на сервер",
                        noteWithTime(javasync2.W5250ShotSync.lastSendNote(),
                                javasync2.W5250ShotSync.lastStatusSentMs()))
                + kv("Отправка скриншота на сервер",
                        noteWithTime(javasync2.W5250ShotSync.lastShotNote(),
                                javasync2.W5250ShotSync.lastShotSentMs()));

        String body = ""
                + "<div class=\"page-head\"><h1>Состояние установки W-5250S</h1>"
                + "<span class=\"muted\">данные клиента (последний цикл ScreenShotSync), обновление каждые 30 с</span></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Установка (распознавание экрана: "
                + "статус по строке статус-бара окна — Ready = стоит, Measuring…/Plating… = работа)</div>"
                + cams.toString() + "</div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Отправка на сервер</div>"
                + "<table class=\"kv\">" + infoRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последний скриншот экрана установки</div>"
                + shotHtml + "</div>";

        String script = "<script>\n"
                + "setTimeout(function(){window.location.reload(true);},30000);\n"
                + "</script>";
        return page("Состояние W-5250S", "w5250", username, body, script);
    }

    // -------------------------------------------------------------- /kh2200

    /**
     * Страница «Состояние KH2200»: локальные данные последнего цикла
     * KH2200ShotSync — старт/стоп установки Kolinker KH2000/KH2200 Ion
     * Etching System (работа — есть зелёные полосы прогресса шагов
     * процесса, стоит — их нет; у установки ОДИН процесс, другие
     * параметры не снимаются) и последний аннотированный скриншот
     * экрана установки. Источник — static-поля javasync2.KH2200ShotSync.
     */
    static String kh2200Page(String username) {
        String state = javasync2.KH2200ShotSync.lastState();
        byte[] shot = javasync2.KH2200ShotSync.lastShot();
        long cycleMs = javasync2.KH2200ShotSync.lastCycleMs();

        // ---- таблица состояния ----
        StringBuffer cams = new StringBuffer();
        cams.append("<table class=\"table\">"
                + "<thead><tr><th>Установка</th><th>Состояние</th><th>Время</th>"
                + "</tr></thead><tbody>");
        if (state.length() == 0) {
            String why = cycleMs > 0
                    ? "Окно KH2200 на экране не найдено (ПО установки не запущено?) — см. журнал"
                    : "Данных ещё нет: цикл скриншотов KH2200 не выполнялся — см. журнал";
            cams.append("<tr><td colspan=\"3\" class=\"empty\">" + WebServer.esc(why) + "</td></tr>");
        } else {
            String badge = javasync2.KH2200ScreenAnalyzer.STATE_RUN.equals(state)
                    ? "<span class=\"badge badge-ok\">Работаем (RUN)</span>"
                    : "<span class=\"badge badge-error\">Стоим (STOP)</span>";
            cams.append("<tr><td class=\"nowrap\">KH2200 (одна на установку)</td>")
                    .append("<td>" + badge + "</td>")
                    .append("<td class=\"nowrap\">" + WebServer.esc(javasync2.KH2200ShotSync.lastCycleTime())
                            + "</td></tr>");
        }
        cams.append("</tbody></table>");

        // ---- последний скриншот ----
        String shotHtml;
        if (shot != null && shot.length > 0) {
            shotHtml = "<a href=\"/kh2200/shot.png\" target=\"_blank\" title=\"Открыть в полном размере\">"
                    + "<img src=\"/kh2200/shot.png\" alt=\"Скриншот KH2200\" class=\"shot-img\"></a>"
                    + "<div class=\"muted\" style=\"margin-top:8px\">Снят: "
                    + WebServer.esc(javasync2.KH2200ShotSync.lastCycleTime())
                    + " · размер " + WebServer.fmtBytes(shot.length)
                    + " · клик открывает полноразмерный PNG (аннотирован рамками шапки окна "
                    + "и полосы прогресса)</div>";
        } else {
            shotHtml = "<div style=\"text-align:center;color:var(--muted);padding:24px 0\">"
                    + "Скриншот ещё не снят — появится после первого цикла ScreenShotSync "
                    + "(интервал — опция ScreenShotIntervalMin)</div>";
        }

        // ---- отправка на сервер ----
        String infoRows = ""
                + kv("Последний цикл анализа экрана", cycleMs > 0
                        ? WebServer.fmtDateTime(cycleMs) : "—")
                + kv("Отправка состояния на сервер",
                        noteWithTime(javasync2.KH2200ShotSync.lastSendNote(),
                                javasync2.KH2200ShotSync.lastStatusSentMs()))
                + kv("Отправка скриншота на сервер",
                        noteWithTime(javasync2.KH2200ShotSync.lastShotNote(),
                                javasync2.KH2200ShotSync.lastShotSentMs()));

        String body = ""
                + "<div class=\"page-head\"><h1>Состояние установки KH2200</h1>"
                + "<span class=\"muted\">данные клиента (последний цикл ScreenShotSync), обновление каждые 30 с</span></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Установка (распознавание экрана: "
                + "работа — зелёные полосы прогресса шагов процесса, стоит — их нет)</div>"
                + cams.toString() + "</div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Отправка на сервер</div>"
                + "<table class=\"kv\">" + infoRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последний скриншот экрана установки</div>"
                + shotHtml + "</div>";

        String script = "<script>\n"
                + "setTimeout(function(){window.location.reload(true);},30000);\n"
                + "</script>";
        return page("Состояние KH2200", "kh2200", username, body, script);
    }

    // ------------------------------------------------------------- /w2200

    /**
     * Страница «Состояние W2200»: локальные данные последнего цикла
     * ScreenShotSync — распознанные камеры (Работаем/Стоим, Set/Actual,
     * Alarm) и последний аннотированный скриншот экрана установки.
     * Источник данных — static-поля javasync2.ScreenShotSync.
     */
    static String w2200Page(String username) {
        ArrayList ch = javasync2.ScreenShotSync.lastChambers();
        byte[] shot = javasync2.ScreenShotSync.lastShot();
        long cycleMs = javasync2.ScreenShotSync.lastCycleMs();

        // ---- таблица камер ----
        StringBuffer cams = new StringBuffer();
        cams.append("<table class=\"table\">"
                + "<thead><tr><th>Камера</th><th>Статус</th><th>Set</th><th>Actual</th>"
                + "<th>|Set-Actual|</th><th>Тревога</th><th>Время</th></tr></thead><tbody>");
        if (ch.isEmpty()) {
            String why = cycleMs > 0
                    ? "Окна W2200 на экране не найдены (ПО камеры не запущено?) — см. журнал"
                    : "Данных ещё нет: цикл скриншотов W2200 не выполнялся — см. журнал";
            cams.append("<tr><td colspan=\"7\" class=\"empty\">" + WebServer.esc(why) + "</td></tr>");
        } else {
            for (int i = 0; i < ch.size(); i++) {
                HashMap r = (HashMap) ch.get(i);
                boolean run = "RUN".equalsIgnoreCase(String.valueOf(r.get("Status")));
                String alarm = String.valueOf(r.get("Alarm")).toUpperCase();
                String alarmBadge;
                if ("ERROR".equals(alarm)) {
                    alarmBadge = "<span class=\"badge badge-error\">ERROR</span>";
                } else if ("WARNING".equals(alarm)) {
                    alarmBadge = "<span class=\"badge badge-warn\">WARNING</span>";
                } else {
                    alarmBadge = "<span class=\"badge badge-ok\">OK</span>";
                }
                String set = nvlStr(r.get("Set"));
                String act = nvlStr(r.get("Actual"));
                String diff = "—";
                try {
                    double s = Double.parseDouble(String.valueOf(r.get("SetTemp")));
                    double a = Double.parseDouble(String.valueOf(r.get("ActualTemp")));
                    diff = String.valueOf(Math.round(Math.abs(s - a) * 10) / 10.0);
                } catch (NumberFormatException ex) {
                    // температуры не распознаны - прочерк
                }
                cams.append("<tr><td class=\"nowrap\">Камера " + WebServer.esc(String.valueOf(r.get("Camera"))) + "</td>")
                        .append("<td>" + (run ? "<span class=\"badge badge-ok\">Работаем</span>"
                                : "<span class=\"badge badge-error\">Стоим</span>") + "</td>")
                        .append("<td class=\"nowrap\">" + WebServer.esc(set) + "</td>")
                        .append("<td class=\"nowrap\">" + WebServer.esc(act) + "</td>")
                        .append("<td class=\"nowrap\">" + WebServer.esc(diff) + "</td>")
                        .append("<td>" + alarmBadge + "</td>")
                        .append("<td class=\"nowrap\">" + WebServer.esc(String.valueOf(r.get("DateTime"))) + "</td></tr>");
            }
        }
        cams.append("</tbody></table>");

        // ---- последний скриншот ----
        String shotHtml;
        if (shot != null && shot.length > 0) {
            shotHtml = "<a href=\"/w2200/shot.png\" target=\"_blank\" title=\"Открыть в полном размере\">"
                    + "<img src=\"/w2200/shot.png\" alt=\"Скриншот W2200\" class=\"shot-img\"></a>"
                    + "<div class=\"muted\" style=\"margin-top:8px\">Снят: "
                    + WebServer.esc(javasync2.ScreenShotSync.lastCycleTime())
                    + " · размер " + WebServer.fmtBytes(shot.length)
                    + " · клик открывает полноразмерный PNG (аннотирован рамками и подписями статуса/температур)</div>";
        } else {
            shotHtml = "<div style=\"text-align:center;color:var(--muted);padding:24px 0\">"
                    + "Скриншот ещё не снят — появится после первого цикла ScreenShotSync "
                    + "(интервал — опция ScreenShotIntervalMin)</div>";
        }

        // ---- отправка на сервер ----
        String infoRows = ""
                + kv("Последний цикл анализа экрана", cycleMs > 0
                        ? WebServer.fmtDateTime(cycleMs) : "—")
                + kv("Отправка состояния на сервер",
                        noteWithTime(javasync2.ScreenShotSync.lastSendNote(),
                                javasync2.ScreenShotSync.lastStatusSentMs()))
                + kv("Отправка скриншота на сервер",
                        noteWithTime(javasync2.ScreenShotSync.lastShotNote(),
                                javasync2.ScreenShotSync.lastShotSentMs()));

        String body = ""
                + "<div class=\"page-head\"><h1>Состояние установки W2200</h1>"
                + "<span class=\"muted\">данные клиента (последний цикл ScreenShotSync), обновление каждые 30 с</span></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Камеры (распознавание экрана)</div>"
                + cams.toString() + "</div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Отправка на сервер</div>"
                + "<table class=\"kv\">" + infoRows + "</table></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последний скриншот экрана установки</div>"
                + shotHtml + "</div>";

        String script = "<script>\n"
                + "setTimeout(function(){window.location.reload(true);},30000);\n"
                + "</script>";
        return page("Состояние W2200", "w2200", username, body, script);
    }

    /** «текст (время)» для строк отправки; пустой текст — «ещё не выполнялась». */
    static String noteWithTime(String note, long ms) {
        String n = note == null ? "" : note;
        if (n.length() == 0) {
            return "ещё не выполнялась";
        }
        return ms > 0 ? n + " (" + WebServer.fmtDateTime(ms) + ")" : n;
    }

    /** Значение HashMap как строка; пустое/«null» — прочерк. */
    static String nvlStr(Object o) {
        String s = o == null ? "" : String.valueOf(o);
        return ("null".equals(s) || s.length() == 0) ? "—" : s;
    }

    static String kv(String k, String v) {
        return "<tr><td>" + WebServer.esc(k) + "</td><td>" + WebServer.esc(v) + "</td></tr>";
    }

    /** Строка таблицы, где значение — уже готовый HTML (badge и т.п.): ключ экранируется, значение нет. */
    static String kvHtml(String k, String v) {
        return "<tr><td>" + WebServer.esc(k) + "</td><td>" + v + "</td></tr>";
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

    // ------------------------------------------------------------- / сервер

    /**
     * Страница «Сервер»: режим выбора (авто/локальный/ручной), выбранный
     * сервер, список доступных, лог подключения.
     */
    static String serverPage(String username, boolean isAdmin, String saved, String error) {
        Map srv = WebSettings.serverInfo();
        WebStatus st = WebServer.STATUS;
        String active = String.valueOf(srv.get("ip")) + ":" + String.valueOf(srv.get("port"));
        String mode = String.valueOf(srv.get("mode"));
        String note = String.valueOf(srv.get("mode_note"));
        String manualKey = String.valueOf(srv.get("manual"));
        if ("null".equals(manualKey)) {
            manualKey = "";
        }
        if ("null".equals(note)) {
            note = "";
        }

        String resultHtml = "";
        if (saved != null && saved.length() > 0) {
            resultHtml = "<div class=\"alert alert-ok\">Режим сохранён (ServerSettings.json). "
                    + WebServer.esc(String.valueOf(srv.get("mode_title")))
                    + (note.length() > 0 ? "<br>" + WebServer.esc(note) : "") + "</div>";
        }
        if (error != null && error.length() > 0) {
            resultHtml += "<div class=\"alert alert-error\">" + WebServer.esc(error) + "</div>";
        }

        // ---- список доступных серверов ----
        StringBuffer sb = new StringBuffer();
        List list = (List) srv.get("list");
        int n = 0;
        sb.append("<table class=\"table\"><thead><tr><th>IP</th><th>Порт</th><th>Online</th><th>Активный</th><th>Время доступа</th><th>Примечание</th></tr></thead><tbody>");
        if (list != null) {
            for (Iterator it = list.iterator(); it.hasNext();) {
                Map s = (Map) it.next();
                n++;
                boolean online = "true".equals(String.valueOf(s.get("online"))) || "1".equals(String.valueOf(s.get("online")));
                // «выбран» — сервер, который клиент реально использует
                // (OptionsSync.getServer()), а не флаг Active из БД списка
                boolean act = "1".equals(String.valueOf(s.get("chosen")));
                String key = String.valueOf(s.get("ip")) + ":" + String.valueOf(s.get("port"));
                boolean isTest = "1".equals(String.valueOf(s.get("test")));
                boolean isManual = "1".equals(String.valueOf(s.get("manual")));
                String marks = "";
                if (isTest) {
                    marks += "<span class=\"badge badge-info\">тестовый (ID=1)</span> ";
                }
                if (isManual) {
                    marks += "<span class=\"badge badge-info\">выбран вручную</span> ";
                }
                if (key.equals(active) && !"—".equals(active)) {
                    marks += "<span class=\"badge badge-ok\">используется</span>";
                }
                sb.append("<tr><td>" + WebServer.esc(String.valueOf(s.get("ip"))) + "</td>")
                        .append("<td>" + WebServer.esc(String.valueOf(s.get("port"))) + "</td>")
                        .append("<td><span class=\"badge " + (online ? "badge-ok" : "badge-error") + "\">" + (online ? "Онлайн" : "Офлайн") + "</span></td>")
                        .append("<td>" + (act ? "<span class=\"badge badge-info\">выбран</span>" : "") + "</td>")
                        .append("<td>" + WebServer.esc(String.valueOf(s.get("access_time"))) + "</td>")
                        .append("<td>" + marks + "</td></tr>");
            }
        }
        if (n == 0) {
            sb.append("<tr><td colspan=\"6\" class=\"empty\">Список серверов не загружен (получается при старте клиента от первого доступного сервера)</td></tr>");
        }
        sb.append("</tbody></table>");

        // ---- панель режима выбора ----
        String modeRows = ""
                + kv("Режим выбора сервера", String.valueOf(srv.get("mode_title")))
                + kv("Выбранный сервер", active)
                + kv("Хранение настройки", "ServerSettings.json — локально, без записи в БД")
                + (note.length() > 0
                        ? kvHtml("Состояние режима", "<span class=\"badge badge-error\">автоматический выбор</span>")
                        : "");
        String noteHtml = note.length() > 0
                ? "<div class=\"alert alert-error\">" + WebServer.esc(note) + "</div>" : "";

        // варианты списка для ручного выбора (select)
        StringBuffer manualOptions = new StringBuffer();
        if (list != null) {
            for (Iterator it = list.iterator(); it.hasNext();) {
                Map s = (Map) it.next();
                String key = String.valueOf(s.get("ip")) + ":" + String.valueOf(s.get("port"));
                boolean online = "true".equals(String.valueOf(s.get("online"))) || "1".equals(String.valueOf(s.get("online")));
                String sel = key.equals(manualKey) ? " selected" : "";
                String test = "1".equals(String.valueOf(s.get("test"))) ? " — тестовый (ID=1)" : "";
                manualOptions.append("<option value=\"" + WebServer.esc(key) + "\"" + sel + ">"
                        + (online ? "" : "(офлайн) ") + WebServer.esc(key) + test + "</option>");
            }
        }
        boolean hasList = manualOptions.length() > 0;

        String modePanel;
        if (isAdmin) {
            String autoChk = "auto".equals(mode) ? " checked" : "";
            String localChk = "local".equals(mode) ? " checked" : "";
            String manualChk = "manual".equals(mode) ? " checked" : "";
            modePanel = ""
                    + "<div class=\"panel\"><div class=\"panel-head\">Режим выбора сервера</div>"
                    + modeRows
                    + "<form method=\"post\" action=\"/server/mode\">"
                    + "<table class=\"kv\">"
                    + "<tr><td>Режим</td><td>"
                    + "<label class=\"mode-opt\"><input type=\"radio\" name=\"mode\" value=\"auto\"" + autoChk + "> Автоматический</label>"
                    + "<div class=\"muted\">как в утилите соединения: первый сервер из Sync.config &rarr; список активных серверов &rarr; самый быстрый</div>"
                    + "<label class=\"mode-opt\"><input type=\"radio\" name=\"mode\" value=\"local\"" + localChk + "> Локальный (тестовый)</label>"
                    + "<div class=\"muted\">сервер с ID=1 из списка (текущий: " + (hasList ? "есть" : "нет в списке") + ")</div>"
                    + "<label class=\"mode-opt\"><input type=\"radio\" name=\"mode\" value=\"manual\"" + manualChk + "> Ручной</label>"
                    + "<div class=\"muted\">принудительный выбор сервера из доступных</div>"
                    + "</td></tr>"
                    + "<tr><td>Сервер для ручного режима</td><td>"
                    + (hasList
                            ? "<select name=\"manual\">" + manualOptions.toString() + "</select>"
                            : "<span class=\"muted\">нет доступных серверов — список не загружен</span>")
                    + "</td></tr>"
                    + "</table>"
                    + "<div class=\"filters\" style=\"margin-top:12px\">"
                    + "<button type=\"submit\" class=\"btn btn-primary\">Применить режим</button> "
                    + "<span class=\"muted\">при недоступности выбранного сервера программа сама переходит на автоматический выбор</span>"
                    + "</div></form>"
                    + "</div>";
        } else {
            modePanel = ""
                    + "<div class=\"panel\"><div class=\"panel-head\">Режим выбора сервера</div>"
                    + modeRows
                    + "<div class=\"muted\">Смена режима доступна Администратору.</div>"
                    + "</div>";
        }

        // лог подключения: события уровня SERVER из общего журнала
        List all = st.logCopy();
        List serverLog = new ArrayList();
        for (int i = all.size() - 1; i >= 0 && serverLog.size() < 50; i--) {
            String[] r = (String[]) all.get(i);
            if ("SERVER".equals(r[1])) {
                serverLog.add(r);
            }
        }

        String cards = ""
                + "<div class=\"cards\">"
                + card(WebServer.esc(String.valueOf(srv.get("mode_title"))), "Режим выбора сервера")
                + card(WebServer.esc(active), "Выбранный сервер")
                + card(String.valueOf(srv.get("access_time")), "Время доступа, мс")
                + card(st.serverPort > 0 ? "Подключён" : "Нет", "Состояние подключения")
                + "</div>";

        String body = ""
                + "<div class=\"page-head\"><h1>Сервер синхронизации</h1><span class=\"muted\">обновляется перезагрузкой страницы</span></div>\n"
                + resultHtml + "\n"
                + cards + "\n"
                + noteHtml + "\n"
                + modePanel + "\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Доступные серверы приложений</div>" + sb.toString() + "</div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Лог подключения к серверу</div>"
                + logTable(serverLog, 50)
                + "</div>";
        return page("Сервер", "server", username, body, null);
    }

    // ------------------------------------------------------------- / настройки

    /** Страница «Настройки»: все опции программы с редактированием (админ). */
    static String settingsPage(String username, boolean isAdmin, WebSettings.SaveResult result, String restart) {
        Map opts = WebSettings.current();

        StringBuffer rows = new StringBuffer();
        if (opts.isEmpty()) {
            rows.append("<tr><td colspan=\"2\" class=\"empty\">Опции не загружены (сервер недоступен?)</td></tr>");
        } else {
            for (Iterator it = opts.entrySet().iterator(); it.hasNext();) {
                Map.Entry e = (Map.Entry) it.next();
                String key = String.valueOf(e.getKey());
                String val = String.valueOf(e.getValue());
                rows.append("<tr><td><code>" + WebServer.esc(key) + "</code></td><td>");
                if (isAdmin) {
                    rows.append("<input type=\"text\" name=\"opt_" + WebServer.esc(key)
                            + "\" value=\"" + WebServer.esc(val) + "\">");
                } else {
                    rows.append(WebServer.esc(val));
                }
                rows.append("</td></tr>");
            }
        }

        String resultHtml = "";
        if (result != null) {
            resultHtml = result.ok
                    ? "<div class=\"alert alert-ok\">" + WebServer.esc(result.message) + "</div>"
                    : "<div class=\"alert alert-error\">" + WebServer.esc(result.message) + "</div>";
        }
        if ("ok".equals(restart)) {
            resultHtml += "<div class=\"alert alert-ok\">Синхронизация перезапущена с новыми настройками: "
                    + WebServer.esc(javasync2.SyncController.lastResult()) + "</div>";
        } else if ("fail".equals(restart)) {
            resultHtml += "<div class=\"alert alert-error\">Перезапуск не удался: "
                    + WebServer.esc(javasync2.SyncController.lastResult()) + "</div>";
        }

        String formOpen = isAdmin ? "<form method=\"post\" action=\"/settings/save\" class=\"opts\">" : "";
        String formClose = isAdmin
                ? "<div class=\"filters\"><button type=\"submit\" class=\"btn btn-primary\">Сохранить на сервер</button></div></form>"
                : "<div class=\"muted\">Редактирование доступно Администратору. Оператор ПСИ видит значения.</div>";

        //Панель перезапуска синхронизации: кнопка активна только для админа
        String syncState = javasync2.SyncController.isRunning()
                ? "<span class=\"badge badge-ok\">Работает</span>"
                : "<span class=\"badge badge-error\">Остановлена</span>";
        String restartInfo = ""
                + "<table class=\"kv\">"
                + kvHtml("Состояние циклов", syncState)
                + kv("Перезапусков из web", String.valueOf(javasync2.SyncController.restarts()))
                + kv("Последний запуск", javasync2.SyncController.lastStartMs() > 0
                        ? WebServer.fmtDateTime(javasync2.SyncController.lastStartMs()) : "—")
                + kv("Результат последнего запуска", javasync2.SyncController.lastResult().length() == 0
                        ? "—" : javasync2.SyncController.lastResult())
                + "</table>";
        String restartPanel = isAdmin
                ? "<div class=\"panel\"><div class=\"panel-head\">Перезапуск синхронизации с новыми настройками</div>"
                + "<p class=\"muted\">Сохраните настройки, затем нажмите кнопку: программа перечитает опции с сервера "
                + "(LoadOptions) и перезапустит циклы с новыми значениями (интервал Time, каталоги, фильтры) — "
                + "без перезапуска самой программы.</p>"
                + restartInfo
                + "<form method=\"post\" action=\"/sync/restart\" class=\"filters\" style=\"margin-top:12px\">"
                + "<button type=\"submit\" class=\"btn btn-primary\" onclick=\"return confirm('Перезапустить синхронизацию с новыми настройками?')\">"
                + "Перезапустить синхронизацию</button>"
                + "<a class=\"btn btn-ghost\" href=\"/log\">Открыть журнал</a>"
                + "</form></div>"
                : "<div class=\"panel\"><div class=\"panel-head\">Синхронизация</div>" + restartInfo + "</div>";

        //Панель режима журнала: сокращённый (по умолчанию) — только ошибки
        //и фактические отправки; полный — все события циклов. Хранится
        //локально (WebLogSettings.properties), без БД сервера.
        boolean fullLog = web.WebStatus.isFullLog();
        String logModePanel;
        if (isAdmin) {
            logModePanel = "<div class=\"panel\"><div class=\"panel-head\">Журнал событий</div>"
                    + "<p class=\"muted\">Сокращённый журнал (по умолчанию) пишет только ошибки и фактические "
                    + "отправки файлов. Полный журнал дополнительно пишет запуск/завершение каждого цикла "
                    + "и смену сервера. Режим хранится локально, без БД.</p>"
                    + "<table class=\"kv\">" + kv("Текущий режим",
                            fullLog ? "Полный журнал" : "Сокращённый журнал") + "</table>"
                    + "<form method=\"post\" action=\"/logmode\" class=\"filters\" style=\"margin-top:12px\">"
                    + "<button type=\"submit\" class=\"btn btn-primary\" onclick=\"return confirm('"
                    + (fullLog ? "Включить сокращённый журнал?" : "Включить полный журнал?")
                    + "')\">" + (fullLog ? "Включить сокращённый журнал" : "Включить полный журнал")
                    + "</button>"
                    + "<a class=\"btn btn-ghost\" href=\"/log\">Открыть журнал</a>"
                    + "</form></div>";
        } else {
            logModePanel = "<div class=\"panel\"><div class=\"panel-head\">Журнал событий</div>"
                    + "<table class=\"kv\">" + kv("Текущий режим",
                            fullLog ? "Полный журнал" : "Сокращённый журнал") + "</table>"
                    + "<div class=\"muted\">Переключение доступно Администратору.</div></div>";
        }

        String body = ""
                + "<div class=\"page-head\"><h1>Настройки программы</h1><span class=\"muted\">хранятся в MySQL на сервере (Program_Options_Service)</span></div>\n"
                + resultHtml + "\n"
                + formOpen
                + "<div class=\"panel\"><div class=\"panel-head\">Опции синхронизации</div>"
                + "<table class=\"table\"><thead><tr><th>Параметр</th><th>Значение</th></tr></thead><tbody>"
                + rows.toString()
                + "</tbody></table></div>\n"
                + formClose + "\n"
                + restartPanel + "\n"
                + logModePanel;
        return page("Настройки", "settings", username, body, null);
    }

    // ------------------------------------------------------------- /login

    static String loginPage(String error, String next) {
        // По ТЕКУЩЕМУ состоянию (serverHostCurrent), без сетевого выбора:
        // страница входа открывается мгновенно, даже если серверы приложений
        // из Sync.config недоступны (запуск в IDE, сбой сети) — раньше здесь
        // был serverHost(), и каждый GET /login синхронно ждал таймауты
        // Connection.TestServers (2026-12-25)
        String modeNote = WebAuth.viaServerEnabled()
                && WebAuth.serverHostCurrent().length() > 0
                ? "Вход по учётным записям сервера приложений (таблица «пользователи»)"
                : "Локальные пользователи: " + WebAuth.localLoginsTitle();
        String body = "<div class=\"login-card\">"
                + "<div class=\"login-logo\">" + WebServer.esc(WebServer.serialTitle()) + "</div>"
                + "<div class=\"login-sub\">Вход в интерфейс синхронизации</div>"
                + "<div class=\"login-mode\">" + WebServer.esc(WebAuth.modeTitle()) + "</div>"
                + (error == null || error.length() == 0 ? "" : "<div class=\"alert alert-error\">" + WebServer.esc(error) + "</div>")
                + "<form method=\"post\" action=\"/login\">"
                + "<input type=\"hidden\" name=\"next\" value=\"" + WebServer.esc(next == null ? "/" : next) + "\">"
                + "<label for=\"username\">Логин</label>"
                + "<input type=\"text\" id=\"username\" name=\"username\" required>"
                + "<label for=\"password\">Пароль</label>"
                + "<input type=\"password\" id=\"password\" name=\"password\" required>"
                + "<button type=\"submit\" class=\"btn btn-primary btn-block\">Войти</button>"
                + "</form>"
                + "<div class=\"login-note\">" + modeNote + "</div>"
                + "</div>";
        // в <title> — серийный номер установки вместо названия программы
        String html = pageFull(WebServer.serialTitle() + " — вход", "", "",
                "<div class=\"login-wrap\">" + body + "</div>", null);
        // без верхней панели на странице входа
        return html.replace(nav(""), "");
    }

    // ------------------------------------------------------------- /files /config /log

    static String filesPage(String username, String filter, String dirKey, int offset, String upmsg) {
        LinkedHashMap conf = OptionsSync.getConfig();
        HashMap opts = LocalRegSettings.getOptions();
        if (opts == null) {
            opts = ClassConstants.get_Options();
        }

        // набор каталогов клиента: все настроенные директории (скачивание)
        java.util.List<String[]> dirs = WebFileTransfer.configuredDirs();
        if (dirKey == null || dirKey.length() == 0) {
            dirKey = dirs.isEmpty() ? "RunFileDirectory" : dirs.get(0)[0];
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
        table.append("<table class=\"table\"><thead><tr><th>Файл</th><th>Размер</th><th>Изменён</th><th></th></tr></thead><tbody>");
        if (rows.isEmpty()) {
            table.append("<tr><td colspan=\"4\" class=\"empty\">Файлов нет (или каталог недоступен)</td></tr>");
        } else {
            for (int i = from; i < Math.min(from + LIMIT, rows.size()); i++) {
                String[] r = (String[]) rows.get(i);
                // скачивание — только для файлов с разрешённым расширением
                String dl = WebFileTransfer.extAllowed(r[0])
                        ? "<a class=\"btn btn-ghost btn-small\" href=\"/files/download?dir=" + dirKey
                        + "&amp;name=" + WebServer.esc(WebRoutes.urlEncode(r[0])) + "\" title=\"Скачать файл\">↓</a>"
                        : "<span class=\"muted\" title=\"Расширение не входит в список разрешённых\">—</span>";
                table.append("<tr><td>" + WebServer.esc(r[0]) + "</td><td class=\"nowrap\">"
                        + WebServer.fmtBytes(Long.parseLong(r[1])) + "</td><td class=\"nowrap\">" + r[2]
                        + "</td><td class=\"nowrap\" style=\"text-align:center\">" + dl + "</td></tr>");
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

        // сообщение о результате загрузки (POST /files/upload)
        String upmsgHtml = "";
        if (upmsg != null && upmsg.length() > 0) {
            boolean ok = upmsg.startsWith("Файл ");
            upmsgHtml = "<div class=\"alert " + (ok ? "alert-ok" : "alert-error") + "\">"
                    + WebServer.esc(upmsg) + "</div>\n";
        }

        // форма загрузки в SetupFileDirectory (только администратору);
        // показывается, когда каталог настроен
        String uploadPanel = "";
        if (WebSessions.isAdminByUser(username)) {
            java.io.File setupDir = WebFileTransfer.dirByKey("SetupFileDirectory");
            if (setupDir != null && setupDir.isDirectory()) {
                uploadPanel = "<div class=\"panel\"><div class=\"panel-head\">Загрузка файла в каталог «Настройки/профили»</div>\n"
                        + "<form method=\"post\" action=\"/files/upload?dir=SetupFileDirectory\" enctype=\"multipart/form-data\" class=\"upload-form\">\n"
                        + "<div class=\"muted\" style=\"margin-bottom:8px\">Каталог: " + WebServer.esc(setupDir.getPath())
                        + " · при совпадении имени существующий файл перезаписывается · разрешённые расширения: "
                        + WebServer.esc(WebFileTransfer.extListForPage()) + " · максимум " + WebFileTransfer.MAX_UPLOAD_MB + " МБ</div>\n"
                        + "<input type=\"file\" name=\"file\" required>\n"
                        + "<button type=\"submit\" class=\"btn btn-primary\">Загрузить в каталог настроек</button>\n"
                        + "</form></div>\n";
            } else {
                uploadPanel = "<div class=\"panel\"><div class=\"panel-head\">Загрузка файла в каталог «Настройки/профили»</div>"
                        + "<div class=\"muted\">Каталог не настроен в опциях программы (SetupFileDirectory) — загрузка недоступна</div></div>\n";
            }
        }

        String body = "<div class=\"page-head\"><h1>Файлы</h1></div>\n"
                + upmsgHtml
                + "<div class=\"filters\">"
                + dirLinks.toString()
                + "<form method=\"get\" action=\"/files\" class=\"inline-form\">"
                + "<input type=\"hidden\" name=\"dir\" value=\"" + dirKey + "\">"
                + "<input type=\"text\" name=\"filter\" placeholder=\"фильтр по имени\" value=\"" + WebServer.esc(filter == null ? "" : filter) + "\">"
                + "<button type=\"submit\" class=\"btn btn-small\">Найти</button>"
                + "</form></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Каталог: " + WebServer.esc(path == null ? "" : path) + "</div>"
                + table.toString() + nav + "</div>"
                + uploadPanel;
        return page("Файлы", "files", username, body, null);
    }

    static String configPage(String username) {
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
        return page("Конфигурация", "config", username, b.toString(), null);
    }

    static String logPage(String username) {
        String body = "<div class=\"page-head\"><h1>Журнал</h1></div>\n"
                + "<div class=\"panel\"><div class=\"panel-head\">Последние события (последние вверху)</div>"
                + logTable(WebServer.STATUS.logCopy(), 500)
                + "</div>";
        return page("Журнал", "log", username, body, null);
    }

    // ------------------------------------------------------------- JSON API

    static String jsonStatus() {
        HashMap m = WebServer.STATUS.toMap();
        HashMap dirs = WebServer.STATUS.dirCounts();
        Map mon = WebMonitor.snapshot();
        StringBuffer b = new StringBuffer("{");
        appendJson(b, "status", m);
        b.append(",\"dirs\":");
        appendJson(b, "", dirs);
        b.append(",\"monitor\":");
        appendJson(b, "", mon);
        b.append("}");
        return b.toString();
    }

    static String jsonServer() {
        Map srv = WebSettings.serverInfo();
        StringBuffer b = new StringBuffer();
        appendJson(b, "", srv);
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
            Object v = e.getValue();
            if (v instanceof Map) {
                // вложенный объект (например, disks) сериализуем рекурсивно
                b.append("\"" + e.getKey() + "\":");
                appendJson(b, "", (Map) v);
            } else if (v instanceof List) {
                b.append("\"" + e.getKey() + "\":\"(" + ((List) v).size() + ")\"");
            } else {
                b.append("\"" + e.getKey() + "\":\"" + WebServer.esc(String.valueOf(v)) + "\"");
            }
        }
        b.append("}");
    }

    static String jsonHealth() {
        return "{\"ok\":true,\"service\":\"JavaSync2 web\"}";
    }

    /** JSON текущей сессии (GET /api/auth/me, как в RocketBot). */
    static String jsonAuthMe(String user, boolean admin, String mode, String role) {
        return "{\"user\":\"" + WebServer.esc(user) + "\",\"admin\":" + admin
                + ",\"mode\":\"" + WebServer.esc(mode) + "\",\"role\":\""
                + WebServer.esc(role) + "\"}";
    }
}
