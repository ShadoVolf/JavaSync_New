package javasync2;

import java.util.HashMap;
import java.util.Timer;
import java.util.TimerTask;

/**
 * Управление циклами синхронизации (Timer-задачами) JavaSync2.
 *
 * Вынесено из JavaSync2.main(), чтобы web-интерфейс мог перезапустить
 * синхронизацию с новыми настройками без перезапуска программы:
 *   SyncController.start(...) — запустить таймеры (как в main);
 *   SyncController.stop()    — остановить;
 *   SyncController.restart() — остановить, перечитать опции с сервера
 *                              (ForceLoadOptions) и запустить заново
 *                              с новым интервалом Time и новыми каталогами.
 *
 * Java 1.6.
 *
 * @author dima
 */
public class SyncController {

    /** Таймер основного цикла синхронизации файлов (SyncFiles). */
    private static Timer syncTimer;
    /** Таймер Run-файлов (Current1.mdb/Current2.mdb/TTSProduction.mdb). */
    private static Timer runsTimer;
    /** Таймер настроек/профилей (syncSetupFiles). */
    private static Timer setupTimer;
    /** Таймер скриншотов W2200 (ScreenShotSync). */
    private static Timer shotTimer;

    private static volatile boolean running = false;
    /** Английский близнец lastResult для консольного лога. */
    private static String lastResultEn = "";
    private static volatile long lastStartMs = 0;
    private static volatile long lastStopMs = 0;
    private static volatile long lastRestartMs = 0;
    private static volatile int restarts = 0;
    private static volatile String lastResult = "";
    /** Сервер (IP:port), с которым запущены текущие таймеры. */
    private static volatile String runningServerKey = "";
    /** Сторож автостарта (раз в минуту). */
    private static Timer autoTimer;
    /** Счётчик неудачных попыток автостарта подряд (для редких логов). */
    private static int autoFailures = 0;

    /** Эпоха отложенного старта цикла файлов установки: stop()/start()
     *  инкрементируют её — поток-ожидатель со старой эпохой не создаёт
     *  таймер после того, как его запуск уже отменён. */
    private static long setupEpoch = 0L;
    /** Цикл файлов установки реально запущен (таймер создан). Отложенный
     *  старт может ещё ждать полной загрузки web-интерфейса. */
    private static volatile boolean setupStarted = false;
    /** Цикл файлов установки включён опцией SetupFilesSyncronization=1
     *  (последний start). Для страниц web: «ждёт загрузки web» показывается
     *  только когда цикл вообще включён. */
    private static volatile boolean setupEnabledFlag = false;

    private SyncController() {
    }

    /** Запущены ли сейчас циклы синхронизации. */
    public static boolean isRunning() {
        return running;
    }

    /** Время последнего запуска (мс, 0 — ещё не запускался). */
    public static long lastStartMs() {
        return lastStartMs;
    }

    /** Время последней остановки (мс, 0 — не останавливался). */
    public static long lastStopMs() {
        return lastStopMs;
    }

    /** Время последнего перезапуска из web (мс, 0 — не было). */
    public static long lastRestartMs() {
        return lastRestartMs;
    }

    /** Сколько было перезапусков из web. */
    public static int restarts() {
        return restarts;
    }

    /** Результат последнего запуска/перезапуска (для страниц web). */
    public static String lastResult() {
        return lastResult;
    }

    /**
     * Результат последнего запуска/перезапуска на английском — для
     * консольного лога (журнал web и страницы показывают lastResult
     * на русском).
     */
    public static String lastResultEn() {
        return lastResultEn;
    }

    /**
     * Останавливает все циклы синхронизации. Возвращает true, если что-то
     * было запущено и остановлено.
     */
    public static synchronized boolean stop() {
        boolean wasRunning = running;
        cancelTimer(syncTimer);
        cancelTimer(runsTimer);
        cancelTimer(setupTimer);
        cancelTimer(shotTimer);
        syncTimer = null;
        runsTimer = null;
        setupTimer = null;
        shotTimer = null;
        //отложенный старт цикла установки (ещё ждёт web) отменяем: поток-
        //ожидатель увидит чужую эпоху и не создаст таймер после stop()
        setupEpoch++;
        setupStarted = false;
        setupEnabledFlag = false;
        running = false;
        lastStopMs = System.currentTimeMillis();
        if (wasRunning) {
            web.WebServer.STATUS.log("INFO", "Циклы синхронизации остановлены",
                    "Sync cycles stopped");
        }
        return wasRunning;
    }

    /**
     * ID программы: кэш (ClassConstants), при его отсутствии — как в
     * JavaSync2.main старой версии: запрос серверу getProgramID (карта с
     * серийным номером установки и её IP-адресом — не 127.0.0.1), при
     * отсутствии регистрации — RegProgramID, при недоступности сервера —
     * восстановление из локального RegSettings.json.
     *
     * @return ID либо пустая строка, если получить не удалось
     */
    private static String obtainID() {
        String id = ClassConstants.get_ID();
        if (id != null && id.length() > 0) {
            return id;
        }
        //сервер должен быть выбран (в web-only режиме WebDevMain его могло
        //ещё не быть) — как в JavaSync2.main перед getID()
        if (OptionsSync.getServer() == null) {
            ServerSelect.apply();
        }
        if (OptionsSync.getServer() == null) {
            web.WebServer.STATUS.log("ERROR", "Получение ID программы: серверы приложений недоступны",
                    "Program ID retrieval: application servers unavailable");
            return "";
        }
        try {
            id = new utyl().getID();
        } catch (Throwable ex) {
            web.WebServer.STATUS.log("ERROR", "Получение ID программы: " + ex,
                    "Program ID retrieval: " + ex);
            System.err.println("[SyncController] Program ID retrieval: " + ex);
        }
        return id == null ? "" : id;
    }

    /**
     * Запускает циклы синхронизации с текущими опциями. Логика повторяет
     * JavaSync2.main(): Runs_Sync (если RunsFilesSyncronization=1 и тип
     * станции не 8), syncSetupFiles (если SetupFilesSyncronization=1) и
     * основной цикл SyncFiles; интервал — опция Time (сек).
     *
     * @return сообщение о результате
     */
    public static synchronized String start() {
        //Сервер по режиму (ServerSettings.json: auto/local/manual);
        //недоступный сервер режима заменяется автоматическим выбором
        HashMap server = ServerSelect.apply();
        if (server == null || server.get("IP") == null || server.get("Port") == null) {
            lastResult = "Серверы приложений недоступны (проверьте Sync.config и страницу «Сервер»)";
        lastResultEn = "Application servers unavailable (check Sync.config and the Server page)";
            web.WebServer.STATUS.log("ERROR", "Запуск синхронизации: " + lastResult,
                    "Sync start: " + lastResultEn);
            return lastResult;
        }
        //ID программы: как в JavaSync2.main (старая версия) — запрос серверу
        //getProgramID с серийным номером и IP установки; при отсутствии
        //регистрации — RegProgramID; при недоступности сервера — локальный
        //RegSettings.json
        String id = obtainID();
        if (id == null || id.length() == 0) {
            lastResult = "Клиент не зарегистрирован (ID программы неизвестен)";
        lastResultEn = "Client is not registered (program ID unknown)";
            web.WebServer.STATUS.log("ERROR", "Запуск синхронизации: " + lastResult,
                    "Sync start: " + lastResultEn);
            return lastResult;
        }
        String serverIP = String.valueOf(server.get("IP"));
        int serverPort;
        try {
            serverPort = Integer.parseInt(String.valueOf(server.get("Port")).trim());
        } catch (NumberFormatException ex) {
            serverPort = 0;
        }
        //запоминаем, с каким сервером запускаем таймеры: сторож автостарта
        //сравнивает это значение с текущим активным сервером
        runningServerKey = serverIP + ":" + serverPort;

        // Опции: серверные, при недоступности — локальный JSON
        HashMap options = ClassConstants.get_Options();
        if (options == null) {
            options = LocalRegSettings.getOptions();
        }
        if (options == null || options.isEmpty()) {
            //Опций нет ни в кэше, ни локально: подтягиваем с сервера — иначе
            //автостарт падал бы с «Опции не загружены» до ручного запуска
            //из web (раньше это умел только restart())
            HashMap fresh = refreshOptions(id);
            if (fresh != null && !fresh.isEmpty()) {
                options = fresh;
            }
        }
        if (options == null || options.isEmpty()) {
            lastResult = "Опции не загружены (сервер недоступен, локального файла нет)";
        lastResultEn = "Options not loaded (server unavailable, no local file)";
            web.WebServer.STATUS.log("ERROR", "Запуск синхронизации: " + lastResult,
                    "Sync start: " + lastResultEn);
            return lastResult;
        }

        int timeSec;
        try {
            timeSec = Integer.parseInt(String.valueOf(options.get("Time")).trim());
            if (timeSec < 1) {
                timeSec = 1;
            }
        } catch (Exception ex) {
            timeSec = 20;
        }

        cancelTimer(syncTimer);
        cancelTimer(runsTimer);
        cancelTimer(setupTimer);
        cancelTimer(shotTimer);
        syncTimer = null;
        runsTimer = null;
        setupTimer = null;
        shotTimer = null;

        int startedCycles = 0;
        String startError = "";

        // Run-файлы: не для типа станции 8
        String runsEnabled = String.valueOf(options.get("RunsFilesSyncronization"));
        if ("1".equals(runsEnabled)) {
            try {
                //без блокирующей проверки типа установки: new utyl() +
                //getMachineType ходили в сеть и могли задержать старт
                //таймеров; тело Runs_Sync само пропускает Type=8
                runsTimer = new Timer();
                runsTimer.schedule(new Runs_Sync(id, serverIP, serverPort),
                        0, timeSec * 1000L * 10L);
                startedCycles++;
            } catch (Exception ex) {
                startError = String.valueOf(ex);
                web.WebServer.STATUS.log("ERROR", "Запуск Runs_Sync: " + ex,
                        "Runs_Sync start: " + ex);
            }
        }

        // Настройки/профили: первый цикл стартует ТОЛЬКО после ПОЛНОЙ
        // загрузки web-интерфейса (WebServer.loadCompleted): большой объём
        // записи первого цикла (скачивание/выгрузка набора файлов) не должен
        // мешать загрузке интерфейса и молотить диск до того, как журнал и
        // страницы станут доступны. Раньше таймер стартовал с задержкой 0
        // ещё до web.WebServer.start() — при смене шаблонных путей первый
        // цикл грузил/выгружал большие объёмы молча (подробный лог SETUP
        // виден только в полном журнале), и программа выглядела зависшей
        // на загрузке без единой строки в консоли.
        String setupEnabled = String.valueOf(options.get("SetupFilesSyncronization"));
        boolean setupDeferred = false;
        if ("1".equals(setupEnabled)) {
            setupEnabledFlag = true;
            try {
                //каталоги из опций создаются при отсутствии — цикл не должен
                //наткнуться на «Error path not found» по шаблонным путям
                utyl.ensureOptionDirectories(options);
                setupEpoch++;
                setupStarted = false;
                final long mySetupEpoch = setupEpoch;
                final String setupId = id;
                final String setupServer = serverIP;
                final int setupPort = serverPort;
                final int setupPeriodSec = timeSec;
                setupDeferred = !web.WebServer.loadCompleted;
                Thread deferredStart = new Thread(new Runnable() {
                    public void run() {
                        waitWebAndStartSetupCycle(mySetupEpoch, setupId,
                                setupServer, setupPort, setupPeriodSec);
                    }
                }, "setup-sync-deferred");
                deferredStart.setDaemon(true);
                deferredStart.start();
                startedCycles++;
            } catch (Exception ex) {
                startError = String.valueOf(ex);
                web.WebServer.STATUS.log("ERROR", "Запуск syncSetupFiles: " + ex,
                        "syncSetupFiles start: " + ex);
            }
        }

        // Основной цикл файлов
        try {
            syncTimer = new Timer();
            //старт сразу (задержка 0): первый цикл синхронизации выполняется
            //сразу при запуске программы
            syncTimer.schedule(new SyncFiles(id, serverIP, serverPort),
                    0, timeSec * 1000L);
            startedCycles++;
        } catch (Exception ex) {
            syncTimer = null;
            startError = String.valueOf(ex);
            web.WebServer.STATUS.log("ERROR", "Запуск SyncFiles: " + ex,
                    "SyncFiles start: " + ex);
        }

        // Скриншоты W2200/KH7700: цикл ScreenShotSync (анализ камер W2200,
        // при их отсутствии — KH7700 (одна камера на установку) + отправка
        // на сервер). Включается опцией ScreenShotSyncronization=1; период —
        // ScreenShotIntervalMin (мин, по умолчанию 5). Первая итерация —
        // через 10 секунд после старта, чтобы не мешать старту синхронизации.
        String shotEnabled = String.valueOf(options.get("ScreenShotSyncronization"));
        if ("1".equals(shotEnabled)) {
            int shotMin;
            try {
                shotMin = Integer.parseInt(String.valueOf(options.get("ScreenShotIntervalMin")).trim());
                if (shotMin < 1) {
                    shotMin = 1;
                }
            } catch (Exception ex) {
                shotMin = 5;
            }
            try {
                shotTimer = new Timer();
                shotTimer.schedule(new ScreenShotSync(id, serverIP, serverPort),
                        10000L, shotMin * 60L * 1000L);
                startedCycles++;
                web.WebServer.STATUS.log("INFO", "Цикл скриншотов W2200/KH7700 запущен "
                        + "(каждые " + shotMin + " мин)",
                        "W2200/KH7700 screenshot cycle started (every " + shotMin + " min)");
            } catch (Exception ex) {
                shotTimer = null;
                startError = String.valueOf(ex);
                web.WebServer.STATUS.log("ERROR", "Запуск ScreenShotSync: " + ex,
                        "ScreenShotSync start: " + ex);
            }
        }

        if (startedCycles == 0) {
            //Ни один цикл не запущен (например, сервер не отдал карточку
            //установки getMachineServlet) — честная ошибка вместо обрыва
            //соединения
            running = false;
            lastResult = "Циклы синхронизации не запущены"
                    + (startError.length() > 0 ? " (" + startError + ")" : "");
            lastResultEn = "Sync cycles not started"
                    + (startError.length() > 0 ? " (" + startError + ")" : "");
            web.WebServer.STATUS.log("ERROR", "Запуск синхронизации: " + lastResult,
                    "Sync start: " + lastResultEn);
            return lastResult;
        }

        running = true;
        lastStartMs = System.currentTimeMillis();
        web.WebServer.STATUS.serverIP = serverIP;
        web.WebServer.STATUS.serverPort = serverPort;
        lastResult = "Запущено циклов: " + startedCycles + " (интервал " + timeSec + " с"
                + (setupDeferred ? "; цикл файлов установки — после полной загрузки web-интерфейса" : "") + ")";
        lastResultEn = startedCycles + " cycles started (interval " + timeSec + " s"
                + (setupDeferred ? "; setup files cycle - after the web UI is fully loaded" : "") + ")";
        if (setupDeferred) {
            web.WebServer.STATUS.log("INFO", "Цикл файлов установки будет запущен после полной загрузки web-интерфейса (большой объём записи первого цикла не должен мешать загрузке)",
                    "Setup files cycle will start after the web UI is fully loaded (large write volume of the first cycle must not block UI loading)");
        }
        web.WebServer.STATUS.log("INFO", "Циклы синхронизации запущены: "
                + startedCycles + " таймеров, интервал " + timeSec + " с, сервер "
                + serverIP + ":" + serverPort,
                "Sync cycles started: " + startedCycles + " timers, interval "
                + timeSec + " s, server " + serverIP + ":" + serverPort);
        return lastResult;
    }

    /**
     * Ожидает полной загрузки web-интерфейса и запускает цикл файлов
     * установки (таймер с периодом timeSec*5, как раньше — задержка 0 после
     * ожидания). Вызывается из потока-демона setup-sync-deferred.
     *
     * Ограничение по времени (setupWebWaitMs, по умолчанию 60 с): если
     * web-интерфейс так и не поднялся (отключён конфигурацией при позднем
     * старте, ошибка порта), цикл запускается всё равно — синхронизация
     * важнее ожидания: web поднимается в main сразу после SyncController.start().
     *
     * @param myEpoch эпоха запуска (устаревшая — таймер не создаём)
     * @param id ID программы
     * @param serverIP адрес сервера
     * @param serverPort порт сервера
     * @param timeSec интервал опций Time (сек)
     */
    private static void waitWebAndStartSetupCycle(long myEpoch, String id,
            String serverIP, int serverPort, int timeSec) {
        long deadline = System.currentTimeMillis() + setupWebWaitMs();
        while (!web.WebServer.loadCompleted && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(200L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        synchronized (SyncController.class) {
            if (myEpoch != setupEpoch || !running) {
                //пока ждали, циклы остановили/перезапустили — этот запуск
                //устарел, таймер не создаём (новый создаст новый поток)
                return;
            }
            setupTimer = new Timer();
            //старт сразу после загрузки web (задержка 0): первый цикл
            //синхронизации файлов установки выполняется сразу
            setupTimer.schedule(new syncSetupFiles(id, serverIP, serverPort),
                    0, timeSec * 1000L * 5L);
            setupStarted = true;
            if (!web.WebServer.loadCompleted) {
                web.WebServer.STATUS.log("WARN", "Web-интерфейс не загрузился за "
                        + (setupWebWaitMs() / 1000) + " с — цикл файлов установки запущен без ожидания",
                        "Web UI did not load within " + (setupWebWaitMs() / 1000)
                        + " s - setup files cycle started without waiting");
            } else {
                web.WebServer.STATUS.log("INFO", "Цикл файлов установки запущен (web-интерфейс загружен)",
                        "Setup files cycle started (web UI loaded)");
            }
        }
    }

    /**
     * Максимальное ожидание полной загрузки web-интерфейса перед стартом
     * цикла файлов установки, мс. Системное свойство
     * javasync.setup.webwait.ms (для тестов), по умолчанию 60 с.
     */
    static long setupWebWaitMs() {
        long v = 60000L;
        String p = System.getProperty("javasync.setup.webwait.ms");
        if (p != null) {
            try {
                v = Long.parseLong(p.trim());
            } catch (NumberFormatException ignore) {
                //оставляем значение по умолчанию
            }
        }
        return v;
    }

    /** Цикл файлов установки реально запущен (таймер создан; до этого —
     *  отложенный старт ждёт полной загрузки web-интерфейса). */
    public static boolean setupCycleStarted() {
        return setupStarted;
    }

    /** Цикл файлов установки включён, но ещё не запущен (отложенный старт
     *  ждёт полной загрузки web-интерфейса). Для бейджа на странице «Обзор». */
    public static boolean setupCyclePending() {
        return setupEnabledFlag && !setupStarted;
    }

    /**
     * Перезапуск с новыми настройками: остановка, принудительное чтение
     * опций с сервера (ForceLoadOptions — те же, что сохраняет страница
     * «Настройки») и запуск таймеров заново. Вызывается кнопкой на
     * странице «Настройки» (POST /sync/restart, только Администратор).
     *
     * @return сообщение о результате для страницы
     */
    public static synchronized String restart() {
        restarts++;
        lastRestartMs = System.currentTimeMillis();
        stop();
        //ID программы: при отсутствии — запрос серверу и регистрация,
        //как в JavaSync2.main (старая версия)
        String id = obtainID();
        if (id == null || id.length() == 0) {
            lastResult = "Клиент не зарегистрирован (ID программы неизвестен)";
        lastResultEn = "Client is not registered (program ID unknown)";
            web.WebServer.STATUS.log("ERROR", "Перезапуск синхронизации: " + lastResult,
                    "Sync restart: " + lastResultEn);
            return lastResult;
        }
        // перечитываем опции с сервера — страница «Настройки» сохраняет их туда же
        HashMap fresh = refreshOptions(id);
        if (fresh == null || fresh.isEmpty()) {
            lastResult = "Сервер не отдал опции — перезапуск с локальными настройками";
            lastResultEn = "Server returned no options — restarting with local settings";
            web.WebServer.STATUS.log("ERROR", "Перезапуск: " + lastResult,
                    "Restart: " + lastResultEn);
            // продолжаем с локальными (start() сам возьмёт LocalRegSettings)
        } else {
            lastResult = "Опции перечитаны с сервера";
        }
        return start();
    }

    /**
     * Читает опции с сервера (ForceLoadOptions — те же, что сохраняет
     * страница «Настройки») и кладёт в локальный кэш. Используется
     * перезапуском из web и автостартом: без этого запуск после старта
     * программы при недоступном сервере не происходил никогда —
     * start() умеет только читать готовые кэши.
     *
     * @return карта опций либо null
     */
    private static HashMap refreshOptions(String id) {
        try {
            utyl u = new utyl();
            HashMap fresh = u.ForceLoadOptions(id);
            if (fresh != null && !fresh.isEmpty()) {
                String serial = "";
                if (OptionsSync.getConfig() != null
                        && OptionsSync.getConfig().get("Serial#") != null) {
                    serial = String.valueOf(OptionsSync.getConfig().get("Serial#"));
                }
                LocalRegSettings.save(id, serial,
                        utyl.getIPLocal(), "JavaSync2", fresh);
                web.WebServer.STATUS.log("INFO", "Опции загружены с сервера ("
                        + fresh.size() + " полей)",
                        "Options loaded from server (" + fresh.size() + " fields)");
                return fresh;
            }
        } catch (Throwable ex) {
            System.err.println("[SyncController] options load failed: " + ex);
        }
        return null;
    }

    private static void cancelTimer(Timer t) {
        if (t != null) {
            try {
                t.cancel();
            } catch (Throwable ignore) {
                // уже отменён
            }
        }
    }

    /**
     * Запускает сторож автостарта: раз в минуту проверяет, что циклы
     * синхронизации работают с текущим активным сервером:
     *   - циклы не запущены (например, при старте программы сервер был
     *     недоступен, а появился позже) — запускает их;
     *   - активный сервер сменился (таймеры держат IP/порт на момент
     *     создания) — перезапускает их с новым адресом.
     * Вызывается из JavaSync2.main() сразу после первого start().
     */
    public static synchronized void startAutoWatchdog() {
        if (autoTimer != null) {
            return;
        }
        autoTimer = new Timer("sync-autowatchdog", true);
        autoTimer.schedule(new TimerTask() {
            public void run() {
                try {
                    autoCheck();
                } catch (Throwable t) {
                    //сторож не должен умирать ни при каких условиях
                    System.err.println("[SyncController] autostart watchdog error: " + t);
                }
            }
        }, 30000, 30000);
        web.WebServer.STATUS.log("INFO", "Сторож автостарта синхронизации включён (проверка раз в 30 с)",
                "Sync autostart watchdog enabled (check every 30 s)");
    }

    /** Одна проверка сторожа автостарта. */
    private static synchronized void autoCheck() {
        HashMap srv = OptionsSync.getServer();
        if (srv == null || srv.get("IP") == null || srv.get("Port") == null) {
            //сервер ещё не выбран — пробуем выбрать сами. Раньше здесь был
            //молчаливый возврат: если при старте программы выбор не удался,
            //сервер уже никто никогда не выбирал и синхронизация не
            //запускалась до ручного перезапуска из web
            srv = ServerSelect.apply();
        }
        if (srv == null || srv.get("IP") == null || srv.get("Port") == null) {
            autoFailures++;
            //шум в журнал не чаще раза в 10 минут
            if (autoFailures % 20 == 1) {
                web.WebServer.STATUS.log("INFO",
                        "Автостарт синхронизации: серверы приложений недоступны (проверка раз в 30 с)",
                        "Sync autostart: application servers unavailable (check every 30 s)");
            }
            return;
        }
        String key = String.valueOf(srv.get("IP")) + ":" + String.valueOf(srv.get("Port"));
        if (running && key.equals(runningServerKey)) {
            autoFailures = 0;
            return;
        }
        if (running && !key.equals(runningServerKey)) {
            //активный сервер сменился — таймеры держат старый адрес
            web.WebServer.STATUS.log("INFO", "Активный сервер сменился (" + runningServerKey
                    + " → " + key + ") — перезапуск циклов синхронизации",
                    "Active server changed (" + runningServerKey + " -> " + key
                    + ") - restarting sync cycles");
            restart();
            return;
        }
        //циклы не запущены — запускаем автоматически; при пустых кэшах
        //опций start() сам подтянет их с сервера (refreshOptions)
        String result = start();
        if (running) {
            autoFailures = 0;
            web.WebServer.STATUS.log("INFO", "Синхронизация запущена автоматически после установки сервера "
                    + key,
                    "Sync started automatically after server became available: " + key);
            System.out.println("[SyncController] " + lastResultEn);
        } else {
            autoFailures++;
            //причина видна в lastResult; шум в журнал пишем не чаще раза
            //в 10 минут
            if (autoFailures % 10 == 1) {
                web.WebServer.STATUS.log("INFO", "Автостарт синхронизации пока не удался: " + result,
                        "Sync autostart has not succeeded yet: " + lastResultEn);
            }
        }
    }
}
