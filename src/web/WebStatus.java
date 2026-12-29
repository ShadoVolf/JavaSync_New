package web;

import javasync2.ClassConstants;
import javasync2.LocalRegSettings;
import javasync2.OptionsSync;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Живое состояние клиента синхронизации для web-интерфейса.
 * Обновляется из циклов SyncFiles/Runs_Sync/syncSetupFiles через mark*().
 *
 * @author dima
 */
public class WebStatus {

    // --- общие ---
    public volatile long startedMs = System.currentTimeMillis();
    public volatile String id = "";
    public volatile String serial = "";
    public volatile String ip = "";
    public volatile String version = "";

    /**
     * Режим журнала: false — сокращённый (по умолчанию; только ошибки и
     * фактические отправки, без «Цикл начат»/«Цикл завершён 0,0» и служебных
     * сообщений), true — полный. Хранится локально (Properties-файл рядом
     * с RegSettings.json), без БД сервера.
     */
    private static volatile boolean fullLog = false;
    private static final String LOG_MODE_FILE = "WebLogSettings.properties";
    private static final java.util.HashMap skipLastMs = new java.util.HashMap();

    static {
        try {
            java.util.Properties p = new java.util.Properties();
            File f = new File(LOG_MODE_FILE);
            if (f.exists()) {
                p.load(new java.io.FileInputStream(f));
                fullLog = "true".equalsIgnoreCase(String.valueOf(p.getProperty("fullLog", "false")).trim());
            }
        } catch (Exception ignore) {
            fullLog = false;
        }
    }

    public static boolean isFullLog() {
        return fullLog;
    }

    /** Переключение режима журнала из web-настроек; сохраняется локально. */
    public static void setFullLog(boolean value) {
        fullLog = value;
        try {
            java.util.Properties p = new java.util.Properties();
            p.setProperty("fullLog", String.valueOf(value));
            java.io.FileOutputStream out = new java.io.FileOutputStream(LOG_MODE_FILE);
            try {
                p.store(out, "JavaSync web log mode: fullLog=true - полный журнал");
            } finally {
                out.close();
            }
        } catch (Exception ignore) {
            //нет прав на запись — режим действует до перезапуска программы
        }
        logStatic(fullLog ? "INFO" : "INFO",
                fullLog ? "Включён ПОЛНЫЙ журнал (все события циклов)"
                        : "Включён сокращённый журнал (только ошибки и фактические отправки)");
    }

    private static void logStatic(String level, String message) {
        if (STATUS != null) {
            STATUS.log(level, message);
        } else {
            WebLog.line(level, message);
        }
    }

    // --- серверы ---
    public volatile String serverIP = "";
    public volatile int serverPort = 0;

    // --- тип настроек ---
    /** Код набора файлов установки Setup_M_Type (machines.Setup_M_Type ??
     *  M_Type): заполняется при загрузке настроек (utyl.printSetupType) и
     *  каждым циклом файлов установки (syncSetupFiles). Отображается на
     *  странице «Обзор» и в /api/status (setup_type). */
    public volatile String setupType = "";

    // --- циклы синхронизации файлов ---
    public volatile long lastSyncStartMs = 0;
    public volatile long lastSyncEndMs = 0;
    public volatile int lastSent = 0;
    public volatile int lastErrors = 0;
    public volatile int totalSent = 0;
    public volatile int totalErrors = 0;
    public volatile long totalCycles = 0;
    public volatile String lastError = "";

    // --- журнал (кольцевой буфер на 500 событий) ---
    public final List<String[]> log = new ArrayList<String[]>() {
        {
            add(new String[]{"", "", ""});
        }
    };

    /** Ссылка на себя для статических методов (инициализируется в WebServer). */
    static WebStatus STATUS;

    public WebStatus() {
        STATUS = this;
    }

    public void markCycleStart() {
        //время старта фиксируется всегда, но запись в журнал — только
        //в полном режиме: «Цикл начат» на каждый запуск засорял журнал
        lastSyncStartMs = System.currentTimeMillis();
        if (fullLog) {
            log("INFO", "Цикл синхронизации начат");
        }
    }

    public void markCycleEnd(int sent, int errors) {
        lastSyncEndMs = System.currentTimeMillis();
        lastSent = sent;
        lastErrors = errors;
        totalSent += sent;
        totalErrors += errors;
        totalCycles++;
        //в сокращённом режиме пишем итог только если есть что показать:
        //фактические отправки или ошибки; «отправлено 0, ошибок 0» — молча
        if (fullLog || sent > 0 || errors > 0) {
            log(errors > 0 ? "ERROR" : "INFO",
                    "Цикл завершён: отправлено " + sent + ", ошибок " + errors);
        }
        if (errors > 0 && lastError.length() == 0) {
            lastError = "ошибок: " + errors;
        }
    }

    /**
     * Событие только для полного журнала (служебные сообщения: смена
     * сервера и т.п.). В сокращённом режиме не пишется.
     */
    public void logVerbose(String level, String message) {
        if (fullLog) {
            log(level, message);
        }
    }

    /**
     * Повторяющиеся события (пропуски циклов) в сокращённом режиме
     * пишутся не чаще раза в минуту на ключ — иначе занятый цикл
     * засорял журнал сообщением на каждом срабатывании таймера.
     */
    public void logThrottled(String key, String level, String message) {
        if (fullLog) {
            log(level, message);
            return;
        }
        long now = System.currentTimeMillis();
        Long last;
        synchronized (skipLastMs) {
            last = (Long) skipLastMs.get(key);
            skipLastMs.put(key, Long.valueOf(now));
        }
        if (last == null || now - last.longValue() >= 60000L) {
            log(level, message);
        }
    }

    public void log(String level, String message) {
        synchronized (log) {
            if (log.size() > 500) {
                log.subList(0, log.size() - 500).clear();
            }
            log.add(new String[]{new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()), level, message});
        }
        //Консольный лог как у основного приложения javasync2: событие журнала
        //web-интерфейса дублируется в консоль (12:34:56 [INFO] сообщение)
        WebLog.line(level, message);
    }

    /**
     * Событие журнала с отдельным текстом консольной строки: журнал
     * (страница «Журнал») хранит message — на русском, а в консоль
     * печатается consoleMessage — на английском. Консольный лог ведётся
     * на английском, журнал web-интерфейса остаётся на русском.
     */
    public void log(String level, String message, String consoleMessage) {
        synchronized (log) {
            if (log.size() > 500) {
                log.subList(0, log.size() - 500).clear();
            }
            log.add(new String[]{new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()), level, message});
        }
        WebLog.line(level, consoleMessage);
    }

    /**
     * Краткий статус сервера (для /api/status).
     */
    public HashMap toMap() {
        HashMap m = new HashMap();
        m.put("id", id);
        m.put("serial", serial);
        m.put("ip", ip);
        m.put("version", version);
        m.put("uptime_sec", Long.valueOf((System.currentTimeMillis() - startedMs) / 1000L));
        m.put("server", serverIP + ":" + serverPort);
        m.put("setup_type", setupType);
        m.put("last_sync", lastSyncEndMs > 0 ? WebServer.fmtDateTime(lastSyncEndMs) : "");
        m.put("last_sent", Integer.valueOf(lastSent));
        m.put("last_errors", Integer.valueOf(lastErrors));
        m.put("total_sent", Integer.valueOf(totalSent));
        m.put("total_errors", Integer.valueOf(totalErrors));
        m.put("total_cycles", Long.valueOf(totalCycles));
        m.put("active_sessions", Integer.valueOf(WebSessions.active()));
        //Состояние циклов синхронизации (управляются SyncController/web)
        m.put("sync_running", Boolean.valueOf(javasync2.SyncController.isRunning()));
        m.put("sync_restarts", Integer.valueOf(javasync2.SyncController.restarts()));
        m.put("sync_last_restart", javasync2.SyncController.lastRestartMs() > 0
                ? WebServer.fmtDateTime(javasync2.SyncController.lastRestartMs()) : "");
        return m;
    }

    /** Количество файлов в очереди (RunFileDirectory) и в архиве. */
    public HashMap dirCounts() {
        HashMap m = new HashMap();
        try {
            HashMap opts = null;
            if (OptionsSync.getConfig() != null) {
                opts = (HashMap) LocalRegSettings.getOptions();
            }
            if (opts == null) {
                opts = ClassConstants.get_Options();
            }
            if (opts != null) {
                m.put("queue", Integer.valueOf(countFiles(String.valueOf(opts.get("RunFileDirectory")))));
                m.put("archive", Integer.valueOf(countFiles(String.valueOf(opts.get("ArchiveLocalDirectory")))));
            }
        } catch (Exception ex) {
            // каталоги могут отсутствовать
        }
        return m;
    }

    private static int countFiles(String path) {
        if (path == null || path.length() == 0 || "null".equals(path)) {
            return 0;
        }
        File d = new File(path);
        String[] names = d.list();
        return names == null ? 0 : names.length;
    }

    /** Копия журнала для страницы /log. */
    public List<String[]> logCopy() {
        synchronized (log) {
            return new ArrayList<String[]>(log);
        }
    }
}
