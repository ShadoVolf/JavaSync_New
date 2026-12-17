package web;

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

    public WebStatus() {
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
        synchronized (log) {
            if (log.size() >= 500) {
                log.subList(0, log.size() - 500).clear();
            }
            log.add(new StatusEntry(level, message, System.currentTimeMillis()));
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
        List<StatusEntry> all = logCopy();
        for (int i = all.size() - 1; i >= 0 && out.size() < limit; i--) {
            StatusEntry e = all.get(i);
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
