package web;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Живое состояние клиента синхронизации для web-интерфейса (Java 17).
 * Обновляется из циклов SyncFiles через mark*().
 *
 * Журнал без потерь: каждое событие, кроме кольцевого буфера в памяти
 * (макс. 500), дозаписывается в локальный файл web_journal.log в рабочем
 * каталоге — переживает перезапуск процесса. При недоступности диска
 * событие остаётся хотя бы в памяти. В отличие от почтового лога TCH2200
 * (событие теряется при ошибке SMTP, например 535 5.7.8), локальная
 * дозапись не зависит от внешних сервисов.
 *
 * @author dima
 */
public final class WebStatus {

    public record StatusEntry(String level, String message, long at) {
        public String time() {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(at));
        }
    }

    public volatile long startedMs = System.currentTimeMillis();
    public volatile String id = "";
    public volatile String serial = "";
    public volatile String ip = "";
    public volatile String version = "";
    public volatile String serverIP = "";
    public volatile int serverPort = 0;

    public volatile long lastSyncStartMs = 0;
    public volatile long lastSyncEndMs = 0;
    public volatile int lastSent = 0;
    public volatile int lastErrors = 0;
    public volatile int totalSent = 0;
    public volatile int totalErrors = 0;
    public volatile long totalCycles = 0;
    public volatile String lastError = "";
    public volatile String lastFile = "";
    public volatile long lastFileMs = 0;

    /** Кольцевой журнал событий (макс. 500). */
    private final List<StatusEntry> log = Collections.synchronizedList(new ArrayList<>());

    /** Имя файла журнала (каждое событие, дозапись; переживает рестарт). */
    public static final String JOURNAL_FILE = "web_journal.log";
    /** Сколько последних строк файла показывать на странице журнала. */
    private static final int FILE_TAIL = 200;

    /** Последние записи файла журнала, загруженные при старте. */
    private final List<StatusEntry> fileTail = Collections.synchronizedList(new ArrayList<>());

    public WebStatus() {
        loadFileTail();
    }

    public void markCycleStart() {
        lastSyncStartMs = System.currentTimeMillis();
        log("INFO", "Цикл синхронизации начат");
    }

    public void markCycleEnd(int sent, int errors) {
        lastSyncEndMs = System.currentTimeMillis();
        lastSent = sent;
        lastErrors = errors;
        totalSent += sent;
        totalErrors += errors;
        totalCycles++;
        log(errors > 0 ? "ERROR" : "INFO",
                "Цикл завершён: отправлено " + sent + ", ошибок " + errors);
    }

    public void markFile(String name, boolean ok) {
        lastFile = name;
        lastFileMs = System.currentTimeMillis();
        log(ok ? "INFO" : "ERROR", (ok ? "Отправлен файл " : "Ошибка отправки файла ") + name);
    }

    public void log(String level, String message) {
        StatusEntry e = new StatusEntry(level, message, System.currentTimeMillis());
        synchronized (log) {
            if (log.size() >= 500) {
                log.subList(0, log.size() - 500).clear();
            }
            log.add(e);
        }
        appendToFile(e);
    }

    /** Дозапись события в web_journal.log (сбой записи не бросается). */
    private static void appendToFile(StatusEntry e) {
        PrintWriter out = null;
        try {
            out = new PrintWriter(new OutputStreamWriter(
                    new FileOutputStream(JOURNAL_FILE, true), StandardCharsets.UTF_8));
            out.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(e.at()))
                    + " " + e.level() + " " + e.message().replace('\n', ' '));
            out.flush();
        } catch (Exception ignore) {
            // диск недоступен: событие остаётся в кольцевом буфере
        } finally {
            if (out != null) {
                out.close();
            }
        }
    }

    /**
     * Читает последние FILE_TAIL строк web_journal.log в fileTail — события
     * прошлого запуска видны на странице журнала сразу после старта.
     */
    private void loadFileTail() {
        try {
            File f = new File(JOURNAL_FILE);
            if (!f.isFile()) {
                return;
            }
            List<String> lines = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String s;
                while ((s = r.readLine()) != null) {
                    if (!s.isBlank()) {
                        lines.add(s);
                    }
                }
            }
            SimpleDateFormat p = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            synchronized (fileTail) {
                fileTail.clear();
                for (int i = Math.max(0, lines.size() - FILE_TAIL); i < lines.size(); i++) {
                    String line = lines.get(i);
                    // формат: yyyy-MM-dd HH:mm:ss LEVEL message
                    StatusEntry parsed = parseLine(p, line);
                    if (parsed != null) {
                        fileTail.add(parsed);
                    }
                    if (fileTail.size() >= FILE_TAIL) {
                        break;
                    }
                }
            }
        } catch (Exception ignore) {
            // нет файла — пустой хвост
        }
    }

    /** Разбор строки файла: "yyyy-MM-dd HH:mm:ss LEVEL сообщение". */
    private static StatusEntry parseLine(SimpleDateFormat p, String line) {
        try {
            if (line.length() < 21) {
                return null;
            }
            Date d = p.parse(line.substring(0, 19));
            String rest = line.substring(20).trim();
            int sp = rest.indexOf(' ');
            String level = sp < 0 ? rest : rest.substring(0, sp);
            String msg = sp < 0 ? "" : rest.substring(sp + 1).trim();
            return new StatusEntry(level, msg, d.getTime());
        } catch (ParseException ex) {
            return null;
        }
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("serial", serial);
        m.put("ip", ip);
        m.put("version", version);
        m.put("uptime_sec", (System.currentTimeMillis() - startedMs) / 1000L);
        m.put("server", serverIP + ":" + serverPort);
        m.put("last_sync", lastSyncEndMs > 0 ? WebUtil.fmtDateTime(lastSyncEndMs) : "");
        m.put("last_file", lastFile);
        m.put("last_sent", lastSent);
        m.put("last_errors", lastErrors);
        m.put("total_sent", totalSent);
        m.put("total_errors", totalErrors);
        m.put("total_cycles", totalCycles);
        m.put("active_sessions", WebSessions.active());
        return m;
    }

    /** Счётчики файлов каталогов клиента. */
    public Map<String, Object> dirCounts() {
        Map<String, Object> m = new HashMap<>();
        try {
            Map<String, String> opts = optsOrNull();
            if (opts != null) {
                m.put("queue", countFiles(opts.get("RunFileDirectory")));
                m.put("archive", countFiles(opts.get("ArchiveLocalDirectory")));
            }
        } catch (Exception ex) {
            // каталоги могут отсутствовать
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> optsOrNull() {
        var o = javasync2.LocalRegSettings.getOptions();
        if (o == null) {
            o = javasync2.ClassConstants.get_Options();
        }
        if (o == null) {
            return null;
        }
        Map<String, String> m = new HashMap<>();
        for (Object e : o.entrySet()) {
            var en = (Map.Entry<String, Object>) e;
            m.put(String.valueOf(en.getKey()), String.valueOf(en.getValue()));
        }
        return m;
    }

    static int countFiles(String path) {
        if (path == null || path.isBlank() || "null".equals(path)) {
            return 0;
        }
        var d = new java.io.File(path);
        var names = d.list();
        return names == null ? 0 : names.length;
    }

    public List<StatusEntry> logCopy() {
        synchronized (log) {
            return new ArrayList<>(log);
        }
    }

    public List<StatusEntry> logCopy(String level, String text, int limit) {
        List<StatusEntry> out = new ArrayList<>();
        // хвост файла прошлого запуска + текущий буфер, от новых к старым
        List<StatusEntry> tail;
        synchronized (fileTail) {
            tail = new ArrayList<>(fileTail);
        }
        List<StatusEntry> all = logCopy();
        List<StatusEntry> merged = new ArrayList<>(tail.size() + all.size());
        merged.addAll(tail);
        merged.addAll(all);
        for (int i = merged.size() - 1; i >= 0 && out.size() < limit; i--) {
            StatusEntry e = merged.get(i);
            if (level != null && !level.isBlank() && !e.level().equalsIgnoreCase(level)) {
                continue;
            }
            if (text != null && !text.isBlank()
                    && !e.message().toLowerCase().contains(text.toLowerCase())) {
                continue;
            }
            out.add(e);
        }
        return out;
    }
}
