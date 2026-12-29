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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Репро-тест бага «регистрация на новом IP не происходит автоматически».
 *
 * Сценарий с реальной установки (лог из задачи): сервер после фикса
 * Main/7aa2dff на getProgramID незарегистрированного IP отвечает
 * ПУСТОЙ СТРОКОЙ (раньше — null / обрыв соединения). Клиент utyl.getID()
 * проверял только «te != null» — пустая строка принималась за валидный
 * ID: OptionsSync.setStatusID("Work"), Options Table пустая (LoadOptions
 * с ID=""), Update check падал NPE, циклы не стартовали, watchdog каждые
 * 30 с писал «Client is not registered (program ID unknown)».
 *
 * Тест поднимает mock-сервер /Main/*, который:
 *   getProgramID  → "" (незарегистрированный IP — как сервер после фикса),
 *   RegProgramID  → "900" (регистрация выполняется),
 *   LoadOptions   → {Time:20, ...} (опции новой регистрации),
 *   ListServers   → список с самим mock-сервером,
 *   TestServer    → "True", Log/Error → "OK".
 * Клиент обязан: НЕ принять пустой ID, вызвать RegProgramID, получить
 * ID 900, загрузить опции и сохранить их локально (RegSettings.json).
 *
 * До фикса: getID() возвращает "" со статусом Work (пустая строка
 * «валидна»), RegProgramID не вызывается ни разу, опции не загружаются.
 *
 * Java 1.6: без diamond/var/try-with-resources, Atomic* вместо лямбд.
 * Запускать из ПУСТОГО каталога (RegSettings.json в cwd перебивает
 * сценарий — LocalRegSettings пишет в текущий каталог).
 */
public class GetIdEmptyResponseTest {

    static final AtomicInteger getProgramIDCalls = new AtomicInteger();
    static final AtomicInteger regProgramIDCalls = new AtomicInteger();
    static final AtomicInteger loadOptionsCalls = new AtomicInteger();
    static final AtomicInteger loadOptionsWithEmptyId = new AtomicInteger();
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

    public static void main(String[] args) throws Exception {
        // Страховка: если запустили не в пустом каталоге — RegSettings.json
        // исказит сценарий восстановления. Удаляем только СВОИ артефакты
        // теста (RegSettings.json/RegPaths.info), остальное не трогаем.
        new File("RegSettings.json").delete();
        new File("RegPaths.info").delete();

        // 1. Mock-сервер: getProgramID="" (новый IP), RegProgramID="900"
        final HttpServer mock = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mock.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            public void handle(com.sun.net.httpserver.HttpExchange t) {
                try {
                    String path = t.getRequestURI().getPath();
                    Object req = null;
                    ObjectInputStream ois = new ObjectInputStream(t.getRequestBody());
                    try {
                        req = ois.readObject();
                    } finally {
                        ois.close();
                    }
                    Object out = "OK";
                    if (path.endsWith("/getProgramID")) {
                        getProgramIDCalls.incrementAndGet();
                        // Как сервер Main после фикса 7aa2dff: для
                        // незарегистрированного IP — ПУСТАЯ строка
                        out = "";
                    } else if (path.endsWith("/RegProgramID")) {
                        regProgramIDCalls.incrementAndGet();
                        out = "900";
                    } else if (path.endsWith("/LoadOptions")) {
                        loadOptionsCalls.incrementAndGet();
                        if (req != null && req.toString().trim().length() == 0) {
                            loadOptionsWithEmptyId.incrementAndGet();
                        }
                        HashMap opts = new HashMap();
                        opts.put("Time", "20");
                        opts.put("SetupFilesSyncronization", "0");
                        opts.put("RunsFilesSyncronization", "0");
                        opts.put("Timing_ON", "0");
                        opts.put("AutoUpdate", "0");
                        out = opts;
                    } else if (path.endsWith("/ListServers")) {
                        // список серверов: сам mock-сервер, Active=1
                        ArrayList list = new ArrayList();
                        HashMap row = new HashMap();
                        row.put("IP", "127.0.0.1");
                        row.put("Port", String.valueOf(
                                mock.getAddress().getPort()));
                        row.put("Active", "1");
                        list.add(row);
                        out = list;
                    } else if (path.endsWith("/TestServer")) {
                        out = "True";
                    }
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    ObjectOutputStream oos = new ObjectOutputStream(buf);
                    oos.writeObject(out);
                    oos.close();
                    byte[] data = buf.toByteArray();
                    t.getResponseHeaders().add("Content-Type", "application/x-java-serialized-object");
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
            // 2. Конфиг клиента: mock как основной и резервный сервер
            java.util.LinkedHashMap conf = new java.util.LinkedHashMap();
            conf.put("Application_Server_Main_IP", "127.0.0.1");
            conf.put("Application_Server_Main_Port", String.valueOf(port));
            conf.put("Application_Server_Reserv_IP", "127.0.0.1");
            conf.put("Application_Server_Reserv_Port", String.valueOf(port));
            conf.put("Serial#", "72739");
            conf.put("WebEnabled", "0");
            conf.put("AutoSelectServer", "1");
            OptionsSync.setConfig(conf);
            HashMap srv = new HashMap();
            srv.put("IP", "127.0.0.1");
            srv.put("Port", String.valueOf(port));
            OptionsSync.setServerList(new ArrayList());
            OptionsSync.setServer(srv);
            ClassConstants.set_ID(null);
            ClassConstants.set_Options(null);

            // 3. getID() — тестируемый вызов
            System.out.println("=== getID() с пустым ответом сервера (новый IP) ===");
            String id = new utyl().getID();
            System.out.println("getID() returned: '" + id + "'");
            System.out.println("getProgramID calls: " + getProgramIDCalls.get()
                    + ", RegProgramID calls: " + regProgramIDCalls.get()
                    + ", LoadOptions calls: " + loadOptionsCalls.get());
            System.out.println("StatusID: " + OptionsSync.getStatusID());

            System.out.println("\n=== Проверки ===");
            check(regProgramIDCalls.get() > 0,
                    "RegProgramID вызван (" + regProgramIDCalls.get()
                    + " раз) — авт-регистрация выполнена",
                    "БАГ: RegProgramID не вызван — пустой ответ сервера принят за валидный ID");
            check("900".equals(id),
                    "getID() вернул ID регистрации 900",
                    "getID() вернул '" + id + "' вместо ID 900");
            check(!("Work".equals(OptionsSync.getStatusID()) && regProgramIDCalls.get() == 0),
                    "статус не «Work без регистрации»",
                    "БАГ: статус Work при отсутствии регистрации");
            check(loadOptionsCalls.get() == 0 || loadOptionsWithEmptyId.get() == 0,
                    "опции запрошены с непустым ID (пустых запросов: 0)",
                    "опции запрошены с ПУСТЫМ ID (" + loadOptionsWithEmptyId.get()
                    + " из " + loadOptionsCalls.get() + ")");
            HashMap cached = ClassConstants.get_Options();
            check(cached != null && cached.size() >= 4,
                    "опции в кэше ClassConstants ("
                    + (cached == null ? 0 : cached.size()) + " полей)",
                    "опции не загружены в кэш ("
                    + (cached == null ? "null" : cached.size() + " полей") + ")");
            check(new File("RegSettings.json").exists(),
                    "RegSettings.json сохранён локально",
                    "RegSettings.json не сохранён");

            // 4. Повторный getID() — ID теперь кэширован
            String id2 = new utyl().getID();
            check("900".equals(id2),
                    "повторный getID() из кэша вернул 900",
                    "повторный getID() вернул '" + id2 + "'");
        } finally {
            mock.stop(0);
            // чистим артефакты теста
            new File("RegSettings.json").delete();
            new File("RegPaths.info").delete();
            System.out.println(failed == 0
                    ? "\nALL PASS — пустой ответ сервера не принимается за ID,"
                    + " авт-регистрация по новому IP выполняется"
                    : "\nFAILED (" + failed + "): " + failReason);
            if (failed != 0) {
                System.exit(1);
            }
        }
    }
}
