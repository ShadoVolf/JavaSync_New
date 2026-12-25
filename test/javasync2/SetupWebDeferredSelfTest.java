package javasync2;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Самопроверка отложенного старта цикла файлов установки, вывода типа
 * настроек Setup_M_Type и создания отсутствующих каталогов опций.
 *
 * Сценарии:
 *  A. utyl.ensureOptionDirectories — создаёт отсутствующие каталоги всех
 *     опций-путей, игнорирует null/пустые/"null", не трогает существующие;
 *  B. utyl.printSetupType — тип настроек Setup_M_Type печатается и попадает
 *     в WebStatus.setupType (страница «Обзор», /api/status);
 *  C. Отложенный старт: SyncController.start() при невыгруженном web НЕ
 *     запускает цикл файлов установки (никаких обращений к серверу), после
 *     web.WebServer.loadCompleted=true цикл запускается, заполняет
 *     Setup_M_Type в статусе и пишет в журнал «тип настроек»;
 *  D. Дедлайн (javasync.setup.webwait.ms): web не грузится — цикл всё равно
 *     стартует с WARN;
 *  E. stop() во время ожидания — таймер не создаётся (эпоха устарела).
 *
 * Запуск из ПУСТОГО каталога (как ServerSelectTest):
 *   java -cp ../build/classes:../lib/* javasync2.SetupWebDeferredSelfTest
 */
public class SetupWebDeferredSelfTest {

    /** Счётчик обращений к /Main/getMachineServlet (карта машины). */
    static final AtomicInteger getMachineCalls = new AtomicInteger();

    static String failReason = "";
    static int failed = 0;

    static void check(boolean cond, String ok, String fail) {
        if (cond) {
            System.out.println("[OK]   " + ok);
        } else {
            System.out.println("[FAIL] " + fail);
            failed++;
            if (failReason.length() == 0) {
                failReason = fail;
            }
        }
    }

    /** Условие последнего waitFor — заполняется перед вызовом. */
    static interface Cond {
        boolean value();
    }
    static Cond cond = null;

    static boolean waitFor(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond != null && cond.value()) {
                return true;
            }
            Thread.sleep(100);
        }
        return cond != null && cond.value();
    }

    /** Сообщение журнала web содержит подстроку. */
    static boolean journalHas(String substr) {
        List copy = web.WebServer.STATUS.logCopy();
        for (Iterator it = copy.iterator(); it.hasNext();) {
            String[] row = (String[]) it.next();
            if (row.length > 2 && row[2] != null && row[2].indexOf(substr) >= 0) {
                return true;
            }
        }
        return false;
    }

    /** Полные опции циклов: каталоги указывают на тестовую папку. */
    static HashMap cycleOptions(File base) {
        HashMap opts = new HashMap();
        opts.put("Time", "1");
        opts.put("SetupFilesSyncronization", "1");
        opts.put("RunsFilesSyncronization", "0");
        opts.put("ScreenShotSyncronization", "0");
        opts.put("AutoUpdate", "0");
        opts.put("Timing_ON", "0");
        opts.put("SetupFileDirectory", new File(base, "setup").getAbsolutePath());
        opts.put("SetupFiltr", ".+\\.qcc");
        opts.put("TempProfileFiltr", null);
        opts.put("CallibrationFiltr", null);
        opts.put("CalibratonDirectory", new File(base, "cal").getAbsolutePath());
        opts.put("RunFileDirectory", new File(base, "queue").getAbsolutePath());
        opts.put("Filtr", ".+\\.nothing");
        opts.put("ServerFileDirectory", "W2200_test");
        return opts;
    }

    public static void main(String[] args) throws Exception {
        final File base = new File("setupweb-test-dirs").getAbsoluteFile();
        deleteRecursively(base);
        base.mkdirs();
        final File runDir = new File(base, "queue");
        runDir.mkdirs(); // существует ДО ensureOptionDirectories

        // ------------------------------------------------------------------
        // Mock-сервер /Main/*
        // ------------------------------------------------------------------
        final HttpServer mock = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mock.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            public void handle(com.sun.net.httpserver.HttpExchange t) {
                try {
                    String path = t.getRequestURI().getPath();
                    ObjectInputStream ois = new ObjectInputStream(t.getRequestBody());
                    try {
                        ois.readObject();
                    } finally {
                        ois.close();
                    }
                    Object out = "True";
                    if (path.endsWith("/getMachineServlet")) {
                        getMachineCalls.incrementAndGet();
                        HashMap machine = new HashMap();
                        machine.put("Type", "1");
                        machine.put("M_ID", "11");
                        machine.put("Setup_Type", "27");
                        out = machine;
                    } else if (path.endsWith("/LoadOptions")) {
                        out = cycleOptions(base);
                    } else if (path.endsWith("/get_File_Type")) {
                        out = "1";
                    } else if (path.endsWith("/TestSetupFilesServlet")
                            || path.endsWith("/Get_Setup_Files_Table")
                            || path.endsWith("/isNew")) {
                        out = new java.util.Vector();
                    } else if (path.endsWith("/getProgramID")) {
                        out = "555";
                    } else if (path.endsWith("/ListServers")) {
                        ArrayList list = new ArrayList();
                        HashMap row = new HashMap();
                        row.put("IP", "127.0.0.1");
                        row.put("Port", String.valueOf(mock.getAddress().getPort()));
                        row.put("Active", "1");
                        list.add(row);
                        out = list;
                    }
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    ObjectOutputStream oos = new ObjectOutputStream(buf);
                    oos.writeObject(out);
                    oos.close();
                    byte[] data = buf.toByteArray();
                    t.getResponseHeaders().add("Content-Type",
                            "application/x-java-serialized-object");
                    t.sendResponseHeaders(200, data.length);
                    OutputStream os = t.getResponseBody();
                    os.write(data);
                    os.close();
                } catch (Exception ex) {
                    ex.printStackTrace();
                }
            }
        });
        mock.start();
        int port = mock.getAddress().getPort();

        try {
            // Конфиг клиента: mock — единственный сервер приложений
            java.util.LinkedHashMap conf = new java.util.LinkedHashMap();
            conf.put("Application_Server_Main_IP", "127.0.0.1");
            conf.put("Application_Server_Main_Port", String.valueOf(port));
            conf.put("Application_Server_Reserv_IP", "127.0.0.1");
            conf.put("Application_Server_Reserv_Port", String.valueOf(port));
            conf.put("Serial#", "72739");
            conf.put("Equipment", "W2200");
            conf.put("WebEnabled", "0");
            conf.put("AutoSelectServer", "1");
            OptionsSync.setConfig(conf);
            HashMap srv = new HashMap();
            srv.put("IP", "127.0.0.1");
            srv.put("Port", String.valueOf(port));
            OptionsSync.setServerList(new ArrayList());
            OptionsSync.setServer(srv);
            ClassConstants.set_ID("555");

            // ==============================================================
            System.out.println("=== Сценарий A: создание отсутствующих каталогов ===");
            // ==============================================================
            HashMap optA = new HashMap();
            optA.put("SetupFileDirectory", new File(base, "setup/sub").getAbsolutePath()); // нет → создать
            optA.put("RunFileDirectory", runDir.getAbsolutePath());                        // есть → не трогать
            optA.put("ArchiveLocalDirectory", "null");                                     // "null" → пропустить
            optA.put("CalibratonDirectory", new File(base, "cal").getAbsolutePath());      // нет → создать
            optA.put("RunFile", "");                                                       // пусто → пропустить
            optA.put("MeasureFilesDirectory", new File(base, "measure").getAbsolutePath());// нет → создать
            optA.put("OptionsFileDirectory", new File(base, "opts").getAbsolutePath());   // нет → создать
            int created = utyl.ensureOptionDirectories(optA);
            check(created == 4,
                    "создано ровно 4 отсутствующих каталога (создано: " + created + ")",
                    "БАГ: ensureOptionDirectories создал " + created + " каталогов вместо 4");
            check(new File(base, "setup/sub").exists(),
                    "вложенный каталог setup/sub создан (mkdirs)",
                    "БАГ: каталог setup/sub не создан");
            check(new File(base, "cal").exists() && new File(base, "measure").exists()
                            && new File(base, "opts").exists(),
                    "каталоги cal/measure/opts созданы",
                    "БАГ: не все каталоги созданы");
            check(utyl.ensureOptionDirectories(null) == 0,
                    "null-опции не падают (0 созданных)",
                    "БАГ: ensureOptionDirectories(null) упал/вернул не 0");
            check(utyl.ensureOptionDirectories(new HashMap()) == 0,
                    "пустые опции — 0 созданных",
                    "БАГ: пустые опции создали каталоги");
            int createdAgain = utyl.ensureOptionDirectories(optA);
            check(createdAgain == 0,
                    "повторный вызов ничего не создаёт (каталоги уже есть)",
                    "БАГ: повторный вызов создал " + createdAgain + " каталогов");

            // ==============================================================
            System.out.println("\n=== Сценарий B: тип настроек Setup_M_Type"
                    + " при загрузке ===");
            // ==============================================================
            ClassConstants.set_Machine(null); // карта машины ещё не в кэше
            String setupType = new utyl().printSetupType("555");
            check("27".equals(setupType),
                    "printSetupType вернул Setup_M_Type=27 (Setup_Type с сервера)",
                    "БАГ: printSetupType вернул '" + setupType + "' вместо 27");
            check("27".equals(web.WebServer.STATUS.setupType),
                    "тип настроек заполнен в WebStatus.setupType (страница «Обзор»)",
                    "БАГ: WebStatus.setupType='"
                            + web.WebServer.STATUS.setupType + "' вместо 27");
            check(journalHas("Setup_M_Type=27"),
                    "тип настроек Setup_M_Type=27 записан в журнал web (консоль)",
                    "БАГ: в журнале нет строки Setup_M_Type=27");

            // ==============================================================
            System.out.println("\n=== Сценарий C: цикл файлов установки ждёт"
                    + " полной загрузки web ===");
            // ==============================================================
            web.WebServer.loadCompleted = false; // web ещё не загружен
            ClassConstants.set_Options(cycleOptions(base));
            ClassConstants.set_Machine(null);    // цикл сам запросит карту машины
            web.WebServer.STATUS.setupType = ""; // заполнит именно цикл
            getMachineCalls.set(0);

            String res = SyncController.start();
            System.out.println("start(): " + res);
            check(SyncController.isRunning(),
                    "циклы синхронизации запущены (файловый цикл работает)",
                    "БАГ: циклы не запущены: " + res);
            check(!SyncController.setupCycleStarted(),
                    "цикл файлов установки НЕ запущен до загрузки web",
                    "БАГ: цикл файлов установки запущен до загрузки web");
            check(SyncController.setupCyclePending(),
                    "цикл файлов установки в состоянии ожидания (бейдж на «Обзоре»)",
                    "БАГ: setupCyclePending=false — состояние ожидания не отражено");
            check(res.indexOf("после полной загрузки web-интерфейса") >= 0,
                    "сообщение запуска упоминает перенос старта цикла установки",
                    "БАГ: сообщение не упоминает отложенный старт: " + res);
            Thread.sleep(1500); // больше интервала опроса (200 мс) и пары тактов
            check(!SyncController.setupCycleStarted(),
                    "через 1,5 с ожидания цикл всё ещё не запущен",
                    "БАГ: цикл файлов установки запустился, не дождавшись web");
            check(getMachineCalls.get() == 0,
                    "за время ожидания цикл не обращался к серверу (тихое ожидание)",
                    "БАГ: за время ожидания было " + getMachineCalls.get()
                            + " обращений к getMachineServlet");

            // web-интерфейс полностью загрузился
            web.WebServer.loadCompleted = true;
            cond = new Cond() {
                public boolean value() {
                    return SyncController.setupCycleStarted();
                }
            };
            boolean started = waitFor(4000);
            check(started,
                    "после загрузки web цикл файлов установки запущен",
                    "БАГ: после loadCompleted=true цикл не запустился за 4 с");
            cond = new Cond() {
                public boolean value() {
                    return getMachineCalls.get() > 0;
                }
            };
            check(waitFor(4000),
                    "цикл файлов установки обратился за картой машины (реально работает)",
                    "БАГ: цикл установки не запросил карту машины после запуска");
            check("27".equals(web.WebServer.STATUS.setupType),
                    "цикл заполнил тип настроек Setup_M_Type=27 в статусе web",
                    "БАГ: WebStatus.setupType='"
                            + web.WebServer.STATUS.setupType + "' после цикла");
            check(journalHas("Цикл файлов установки запущен"),
                    "в журнале отмечен запуск цикла после загрузки web",
                    "БАГ: в журнале нет записи о запуске цикла установки");
            check(journalHas("тип настроек Setup_M_Type=27"),
                    "цикл записал в журнал тип настроек Setup_M_Type=27",
                    "БАГ: цикл не записал тип настроек в журнал");
            check(journalHas("скан") || journalHas("Скан"),
                    "результат скана локальных файлов виден в журнале",
                    "БАГ: результат скана не виден в журнале");
            check(!journalHas("аварийно завершён"),
                    "цикл файлов установки не падал",
                    "БАГ: в журнале есть аварийное завершение цикла установки");

            SyncController.stop();

            // ==============================================================
            System.out.println("\n=== Сценарий D: web не грузится — старт"
                    + " по дедлайну ===");
            // ==============================================================
            System.setProperty("javasync.setup.webwait.ms", "1000");
            web.WebServer.loadCompleted = false;
            SyncController.start();
            cond = new Cond() {
                public boolean value() {
                    return SyncController.setupCycleStarted();
                }
            };
            check(waitFor(5000),
                    "web не загрузился за 1 с — цикл запущен по дедлайну",
                    "БАГ: цикл не запущен по дедлайну (web не грузится)");
            check(journalHas("без ожидания"),
                    "старт по дедлайну отмечен WARN в журнале",
                    "БАГ: WARN о старте без web отсутствует в журнале");
            System.clearProperty("javasync.setup.webwait.ms");
            SyncController.stop();

            // ==============================================================
            System.out.println("\n=== Сценарий E: stop() отменяет отложенный"
                    + " старт ===");
            // ==============================================================
            web.WebServer.loadCompleted = false;
            SyncController.start();   // цикл установки ждёт web
            SyncController.stop();    // отменяем ДО загрузки web
            web.WebServer.loadCompleted = true;
            Thread.sleep(1200);       // больше интервала опроса ожидания
            check(!SyncController.setupCycleStarted(),
                    "после stop() отложенный таймер не создаётся",
                    "БАГ: после stop() отложенный цикл установки всё же запустился");

        } finally {
            mock.stop(0);
            SyncController.stop();
            deleteRecursively(base);
            System.out.println(failed == 0
                    ? "\nSELFTEST OK — цикл файлов установки стартует после полной"
                    + " загрузки web, Setup_M_Type виден в журнале и статусе,"
                    + " отсутствующие каталоги создаются"
                    : "\nFAILED (" + failed + "): " + failReason);
            //System.exit обязателен: таймеры циклов — не-демон потоки
            System.exit(failed == 0 ? 0 : 1);
        }
    }

    static void deleteRecursively(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        File[] children = f.listFiles();
        if (children != null) {
            for (int i = 0; i < children.length; i++) {
                deleteRecursively(children[i]);
            }
        }
        f.delete();
    }
}
