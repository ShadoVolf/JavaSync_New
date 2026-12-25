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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Репро-тест приоритета ЛОКАЛЬНЫХ настроек при регистрации нового IP.
 *
 * Сценарий с установки (смена сети -> новый IP): ПК уже имеет сохранённые
 * настройки (RegSettings.json с Options от прежней работы), сервер на
 * getProgramID отвечает ПУСТОЙ строкой (не зарегистрирован), RegProgramID
 * создаёт НОВУЮ регистрацию, и её опции сервер заполняет ШАБЛОНОМ
 * program_options_type.
 *
 * Требуемое поведение (фикс): локальные настройки ИМЕЮТ ПРИОРИТЕТ —
 * проверяем наличие локальных настроек и, если они есть, записываем ИХ
 * в БД нового ID (UpdateOptions) ВМЕСТО шаблона; локальный файл
 * сохраняется с новым ID и локальными опциями; программа сразу работает
 * с ними; статус New -> запускается синхронизация.
 *
 * До фикса: LoadOptions читал с сервера ШАБЛОН и ЗАТИРАЛ им локальный
 * RegSettings.json — установка со сменённым IP теряла все настроенные
 * параметры (каталоги, маски, периоды), а в БД оставался шаблон.
 *
 * Сценарии:
 *   A. Локальные настройки есть, UpdateOptions принят (Status=True):
 *      - UpdateOptions вызван ровно 1 раз с ID новой регистрации;
 *      - в БД уходят ЛОКАЛЬНЫЕ значения (Time=5 вместо шаблонных 20),
 *        локальные параметры (LocalParam) и параметры шаблона, которых
 *        нет в локальном файле (NewTemplateParam — не теряются);
 *      - «\» в значениях удваивается перед отправкой (компенсация
 *        съедания MySQL-литералом на сервере);
 *      - RegSettings.json сохранён с НОВЫМ ID и ЛОКАЛЬНЫМИ опциями
 *        (раньше затирался шаблоном), RegPaths.info НЕ создаётся;
 *      - кэш опций = локальные значения (приоритет), статус New.
 *   B. Локальные настройки есть, сервер НЕ принял UpdateOptions
 *      (Status=False): локальные настройки пишутся в RegPaths.info —
 *      существующий механизм донесёт их до БД при следующем запуске;
 *      RegSettings.json всё равно с новым ID и локальными опциями.
 *   C. Локальных настроек НЕТ (новая установка): опции — шаблон с
 *      сервера (прошлое поведение), UpdateOptions НЕ вызывается,
 *      RegPaths.info создаётся (шаблон), RegSettings.json — шаблон.
 *
 * Java 1.6: без diamond/var/try-with-resources, Atomic* вместо лямбд.
 * Запускать из ПУСТОГО каталога (RegSettings.json в cwd перебивает
 * сценарий — LocalRegSettings пишет в текущий каталог).
 */
public class RegLocalOptionsPriorityTest {

    static final AtomicInteger getProgramIDCalls = new AtomicInteger();
    static final AtomicInteger regProgramIDCalls = new AtomicInteger();
    static final AtomicInteger updateOptionsCalls = new AtomicInteger();
    /** Последний ID в запросе UpdateOptions (сервлет /Programs). */
    static volatile String updateOptionsId = null;
    /** Параметры последнего UpdateOptions: Parametr -> Value (как отправлено). */
    static final HashMap updateOptionsParams = new HashMap();
    /** Ответ сервера на UpdateOptions: true = Status True, false = Status False. */
    static volatile boolean updateOptionsAccepted = true;
    /** Регистрационный ID, который выдаёт RegProgramID. */
    static volatile String nextRegId = "900";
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

    /** Шаблон сервера: опции, которыми RegProgramID заполнил новую регистрацию. */
    static HashMap templateOptions() {
        HashMap opts = new HashMap();
        opts.put("Time", "20");
        opts.put("SetupFilesSyncronization", "0");
        opts.put("RunsFilesSyncronization", "0");
        opts.put("Timing_ON", "0");
        opts.put("AutoUpdate", "0");
        opts.put("NewTemplateParam", "template_value");
        return opts;
    }

    /** Локальные настройки установки (то, что было настроено на ПК). */
    static HashMap localOptions() {
        HashMap opts = new HashMap();
        opts.put("Time", "5");
        opts.put("SetupFilesSyncronization", "1");
        opts.put("RunsFilesSyncronization", "1");
        opts.put("Timing_ON", "0");
        opts.put("LocalParam", "local_value");
        // значение с «\»: в БД должно уйти удвоенным (C:\\Dir как строка)
        opts.put("RunFileDirectory", "C:\\Dir");
        return opts;
    }

    /** Локальный RegSettings.json «прошлой жизни» установки (старый ID). */
    static void writeLocalRegSettings() {
        HashMap local = new HashMap();
        local.putAll(localOptions());
        LocalRegSettings.save("228", "72739", "192.168.1.50", "JavaSync2", local);
    }

    public static void main(String[] args) throws Exception {
        // Страховка: если запустили не в пустом каталоге — RegSettings.json
        // исказит сценарий. Удаляем только СВОИ артефакты теста.
        new File("RegSettings.json").delete();
        new File("RegPaths.info").delete();

        // 1. Mock-сервер /Main/*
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
                        // Новый IP: сервер не знает такую пару Serial+IP
                        out = "";
                    } else if (path.endsWith("/RegProgramID")) {
                        regProgramIDCalls.incrementAndGet();
                        out = nextRegId;
                    } else if (path.endsWith("/LoadOptions")) {
                        // Шаблон program_options_type новой регистрации
                        out = templateOptions();
                    } else if (path.endsWith("/Programs")) {
                        // UpdateOptions: захватываем отправленные опции
                        updateOptionsCalls.incrementAndGet();
                        synchronized (updateOptionsParams) {
                            updateOptionsParams.clear();
                            if (req instanceof HashMap) {
                                HashMap h = (HashMap) req;
                                Object id = h.get("ID");
                                updateOptionsId = (id == null ? null : id.toString());
                                Object list = h.get("Options");
                                if (list instanceof ArrayList) {
                                    Iterator it = ((ArrayList) list).iterator();
                                    while (it.hasNext()) {
                                        Object row = it.next();
                                        if (row instanceof HashMap) {
                                            HashMap r = (HashMap) row;
                                            updateOptionsParams.put(
                                                    String.valueOf(r.get("Parametr")),
                                                    String.valueOf(r.get("Value")));
                                        }
                                    }
                                }
                            }
                        }
                        HashMap resp = new HashMap();
                        resp.put("Status", updateOptionsAccepted ? "True" : "False");
                        out = resp;
                    } else if (path.endsWith("/ListServers")) {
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
            // Конфиг клиента: mock как основной и резервный сервер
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

            // ============================================================
            System.out.println("=== Сценарий A: локальные настройки есть, "
                    + "UpdateOptions принят ===");
            // ============================================================
            writeLocalRegSettings();
            ClassConstants.set_ID(null);
            ClassConstants.set_Options(null);
            updateOptionsCalls.set(0);
            updateOptionsAccepted = true;
            nextRegId = "900";
            regProgramIDCalls.set(0);

            String id = new utyl().getID();
            System.out.println("getID() returned: '" + id + "'");
            System.out.println("RegProgramID calls: " + regProgramIDCalls.get()
                    + ", UpdateOptions calls: " + updateOptionsCalls.get());

            System.out.println("\n=== Проверки сценария A ===");
            check(regProgramIDCalls.get() > 0,
                    "RegProgramID вызван (" + regProgramIDCalls.get() + " раз)",
                    "БАГ: RegProgramID не вызван");
            check("900".equals(id),
                    "getID() вернул ID регистрации 900",
                    "getID() вернул '" + id + "' вместо 900");
            check(updateOptionsCalls.get() == 1,
                    "UpdateOptions вызван ровно 1 раз (локальные настройки пишутся в БД)",
                    "БАГ: UpdateOptions вызван " + updateOptionsCalls.get()
                            + " раз (ожидался 1) — локальные настройки не записываются в БД");
            check("900".equals(updateOptionsId),
                    "UpdateOptions отправлен с ID новой регистрации 900",
                    "UpdateOptions отправлен с ID '" + updateOptionsId + "' вместо 900");
            synchronized (updateOptionsParams) {
                check("5".equals(updateOptionsParams.get("Time")),
                        "в БД уходит ЛОКАЛЬНОЕ Time=5 (шаблонное 20 перекрыто)",
                        "БАГ: в БД уходит Time=" + updateOptionsParams.get("Time")
                                + " — шаблон не перекрыт локальным значением 5");
                check("1".equals(updateOptionsParams.get("SetupFilesSyncronization")),
                        "в БД уходит ЛОКАЛЬНОЕ SetupFilesSyncronization=1",
                        "БАГ: SetupFilesSyncronization="
                                + updateOptionsParams.get("SetupFilesSyncronization")
                                + " — шаблонное значение не перекрыто");
                check("local_value".equals(updateOptionsParams.get("LocalParam")),
                        "локальный параметр LocalParam есть в записи в БД",
                        "БАГ: локальный параметр LocalParam потерян при записи в БД");
                check("template_value".equals(updateOptionsParams.get("NewTemplateParam")),
                        "параметр шаблона NewTemplateParam (нет в локальном файле) сохранён",
                        "параметр шаблона NewTemplateParam потерян (нет в UpdateOptions)");
                check("C:\\\\Dir".equals(updateOptionsParams.get("RunFileDirectory")),
                        "«\\» в значениях удвоен перед отправкой (C:\\\\Dir)",
                        "БАГ: «\\» не удвоен: RunFileDirectory="
                                + updateOptionsParams.get("RunFileDirectory"));
                check(!"20".equals(updateOptionsParams.get("Time")),
                        "шаблонное значение Time=20 НЕ в записи в БД",
                        "БАГ: шаблонное Time=20 попало в БД вместо локального");
            }
            HashMap cached = ClassConstants.get_Options();
            check(cached != null && "5".equals(cached.get("Time"))
                            && "local_value".equals(cached.get("LocalParam"))
                            && "template_value".equals(cached.get("NewTemplateParam")),
                    "программа сразу работает с локальными настройками (кэш: Time=5)",
                    "БАГ: кэш опций не содержит локальные значения (Time="
                            + (cached == null ? "null" : cached.get("Time")) + ")");
            check(new File("RegSettings.json").exists(),
                    "RegSettings.json сохранён",
                    "RegSettings.json не сохранён");
            check("900".equals(LocalRegSettings.getValue(LocalRegSettings.KEY_ID)),
                    "RegSettings.json содержит НОВЫЙ ID 900",
                    "RegSettings.json содержит ID '"
                            + LocalRegSettings.getValue(LocalRegSettings.KEY_ID)
                            + "' вместо 900");
            HashMap savedOptions = LocalRegSettings.getOptions();
            check(savedOptions != null && "5".equals(savedOptions.get("Time"))
                            && "local_value".equals(savedOptions.get("LocalParam")),
                    "локальные настройки НЕ затёрты шаблоном (Time=5, LocalParam на месте)",
                    "БАГ: локальные настройки затёрты шаблоном (Time="
                            + (savedOptions == null ? "null" : savedOptions.get("Time")) + ")");
            check(!new File("RegPaths.info").exists(),
                    "RegPaths.info не создаётся (UpdateOptions принят)",
                    "RegPaths.info создан, хотя UpdateOptions принят сервером");
            check("New".equals(OptionsSync.getStatusID()),
                    "статус New — после регистрации запускается синхронизация",
                    "статус '" + OptionsSync.getStatusID() + "' вместо New");

            // ============================================================
            System.out.println("\n=== Сценарий B: локальные настройки есть, "
                    + "сервер НЕ принял UpdateOptions ===");
            // ============================================================
            writeLocalRegSettings();
            ClassConstants.set_ID(null);
            ClassConstants.set_Options(null);
            updateOptionsCalls.set(0);
            updateOptionsAccepted = false;
            nextRegId = "901";
            new File("RegPaths.info").delete();

            String id2 = new utyl().getID();
            System.out.println("getID() returned: '" + id2 + "'");

            System.out.println("\n=== Проверки сценария B ===");
            check("901".equals(id2),
                    "getID() вернул ID регистрации 901",
                    "getID() вернул '" + id2 + "' вместо 901");
            check(updateOptionsCalls.get() == 1,
                    "UpdateOptions попытался записать локальные настройки",
                    "UpdateOptions не вызван (локальные настройки не отправлялись)");
            check(new File("RegPaths.info").exists(),
                    "RegPaths.info создан — локальные настройки будут записаны в БД при следующем запуске",
                    "RegPaths.info НЕ создан — при сбое UpdateOptions настройки теряются");
            ArrayList regPaths = CSV.readOptions("RegPaths.info");
            HashMap rp = new HashMap();
            for (Iterator it = regPaths.iterator(); it.hasNext();) {
                HashMap row = (HashMap) it.next();
                rp.put(String.valueOf(row.get("Parametr")), String.valueOf(row.get("Value")));
            }
            check("5".equals(rp.get("Time")) && "local_value".equals(rp.get("LocalParam")),
                    "RegPaths.info содержит ЛОКАЛЬНЫЕ значения (Time=5, LocalParam)",
                    "БАГ: RegPaths.info содержит шаблон (Time=" + rp.get("Time") + ")");
            check("901".equals(LocalRegSettings.getValue(LocalRegSettings.KEY_ID)),
                    "RegSettings.json с новым ID 901",
                    "RegSettings.json с ID '"
                            + LocalRegSettings.getValue(LocalRegSettings.KEY_ID)
                            + "' вместо 901");
            HashMap savedB = LocalRegSettings.getOptions();
            check(savedB != null && "5".equals(savedB.get("Time")),
                    "локальные настройки сохранены (не затёрты шаблоном)",
                    "БАГ: локальные настройки затёрты (Time="
                            + (savedB == null ? "null" : savedB.get("Time")) + ")");

            // ============================================================
            System.out.println("\n=== Сценарий C: локальных настроек НЕТ "
                    + "(новая установка) ===");
            // ============================================================
            new File("RegSettings.json").delete();
            new File("RegPaths.info").delete();
            //кэш LocalRegSettings держит настройки сценария B — сбрасываем,
            //иначе getOptions() вернул бы их несмотря на удалённый файл
            LocalRegSettings.resetCache();
            ClassConstants.set_ID(null);
            ClassConstants.set_Options(null);
            updateOptionsCalls.set(0);
            updateOptionsAccepted = true;
            nextRegId = "902";
            regProgramIDCalls.set(0);

            String id3 = new utyl().getID();
            System.out.println("getID() returned: '" + id3 + "'");

            System.out.println("\n=== Проверки сценария C ===");
            check("902".equals(id3),
                    "getID() вернул ID регистрации 902",
                    "getID() вернул '" + id3 + "' вместо 902");
            check(updateOptionsCalls.get() == 0,
                    "UpdateOptions НЕ вызван (локальных настроек нет — писать в БД нечего)",
                    "БАГ: UpdateOptions вызван без локальных настроек");
            HashMap cachedC = ClassConstants.get_Options();
            check(cachedC != null && "20".equals(cachedC.get("Time"))
                            && "template_value".equals(cachedC.get("NewTemplateParam")),
                    "новая установка получает ШАБЛОН с сервера (Time=20)",
                    "БАГ: новая установка не получила шаблон (Time="
                            + (cachedC == null ? "null" : cachedC.get("Time")) + ")");
            check(new File("RegSettings.json").exists(),
                    "RegSettings.json сохранён (шаблон новой регистрации)",
                    "RegSettings.json не сохранён");
            check("New".equals(OptionsSync.getStatusID()),
                    "статус New — синхронизация запускается",
                    "статус '" + OptionsSync.getStatusID() + "' вместо New");
        } finally {
            mock.stop(0);
            // чистим артефакты теста
            new File("RegSettings.json").delete();
            new File("RegPaths.info").delete();
            System.out.println(failed == 0
                    ? "\nALL PASS — при регистрации нового IP локальные настройки"
                    + " записываются в БД вместо шаблона (приоритет локальной машины)"
                    : "\nFAILED (" + failed + "): " + failReason);
            if (failed != 0) {
                System.exit(1);
            }
        }
    }
}
