package javasync2;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Smoke-тест ЗАПУСКА dist/JavaSync2.jar БЕЗ lib/ConnectUtils.jar:
 * функциональность ConnectUtils встроена в jar (классы Servers/Apps/*,
 * Options/* внутри JavaSync2.jar). Поднимает mock-сервер /Main/*, пишет
 * Sync.config на mock и запускает сам jar (java -jar) как отдельный
 * процесс: программа должна пройти полный путь — чтение конфига,
 * выбор сервера (ListServers/TestServer), getProgramID → "" (новый IP),
 * RegProgramID → "900", LoadOptions, сохранение RegSettings.json —
 * и запустить web-интерфейс. Если бы классы Servers.Apps.* были
 * НЕ встроены, сразу упало бы NoClassDefFoundError: Servers/Apps/Send.
 *
 * Критерий PASS: в выводе процесса есть «[getID] Program registered, ID 900»
 * и файл RegSettings.json с "ID": "900" создан; отсутствует
 * NoClassDefFoundError/ClassNotFoundException.
 *
 * Java 1.6 совместимо (запускается текущей JVM из dist jar).
 */
public class JarStandaloneSmokeTest {

    static String workDir;

    public static void main(String[] args) throws Exception {
        workDir = args.length > 0 ? args[0] : ".";
        final AtomicInteger regCalls = new AtomicInteger();

        final HttpServer mock = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mock.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            public void handle(com.sun.net.httpserver.HttpExchange t) {
                try {
                    String path = t.getRequestURI().getPath();
                    Object req = null;
                    ObjectInputStream ois = new ObjectInputStream(t.getRequestBody());
                    try { req = ois.readObject(); } finally { ois.close(); }
                    Object out = "OK";
                    if (path.endsWith("/getProgramID")) {
                        out = "";
                    } else if (path.endsWith("/RegProgramID")) {
                        regCalls.incrementAndGet();
                        out = "900";
                    } else if (path.endsWith("/LoadOptions")) {
                        HashMap opts = new HashMap();
                        opts.put("Time", "20");
                        opts.put("SetupFilesSyncronization", "0");
                        opts.put("RunsFilesSyncronization", "0");
                        opts.put("Timing_ON", "0");
                        opts.put("AutoUpdate", "0");
                        out = opts;
                    } else if (path.endsWith("/ListServers")) {
                        ArrayList list = new ArrayList();
                        HashMap row = new HashMap();
                        row.put("IP", "127.0.0.1");
                        row.put("Port", String.valueOf(mock.getAddress().getPort()));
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

        // Sync.config на mock-сервер (серверы именами не резолвятся —
        // используем IP прямо; утилита соединения делает ListServers
        // по Application_Server_Main_IP:Port)
        java.io.PrintWriter cfg = new java.io.PrintWriter(
                new java.io.FileWriter(workDir + "/Sync.config"), true);
        cfg.println("Equipment:W2200");
        cfg.println("Serial#:72739");
        cfg.println("Application_Server_Main:127.0.0.1");
        cfg.println("Application_Server_Main_Port:" + port);
        cfg.println("Application_Server_Reserv:127.0.0.1");
        cfg.println("Application_Server_Reserv_Port:" + port);
        cfg.println("WebEnabled:1");
        cfg.println("WebPort:18123");
        cfg.println("WebLocalLogin:admin");
        cfg.println("WebLocalPassword:admin");
        cfg.close();

        System.out.println("Mock server on 127.0.0.1:" + port + ", workdir: " + workDir);

        // Запуск dist/JavaSync2.jar как отдельного процесса
        // (абсолютный путь: ProcessBuilder меняет cwd процесса на workDir)
        String jarPath = new java.io.File(workDir + "/dist/JavaSync2.jar").getAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder("java",
                "-Dappserver.connectTimeout=3000", "-Dappserver.readTimeout=8000",
                "-jar", jarPath);
        pb.directory(new java.io.File(workDir).getAbsoluteFile());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(p.getInputStream()));
        StringBuilder log = new StringBuilder();
        String line;
        long deadline = System.currentTimeMillis() + 90000;
        boolean registered = false;
        boolean noClassDef = false;
        while (System.currentTimeMillis() < deadline) {
            line = r.readLine();
            if (line == null) {
                break;
            }
            log.append(line).append('\n');
            if (line.contains("Program registered, ID 900")) {
                registered = true;
            }
            if (line.contains("NoClassDefFoundError") || line.contains("ClassNotFoundException")) {
                noClassDef = true;
            }
            if (registered && line.contains("Sync client started")) {
                break;
            }
        }
        p.destroy();
        mock.stop(0);

        System.out.println("=== вывод процесса (последние строки) ===");
        String[] lines = log.toString().split("\n");
        for (int i = Math.max(0, lines.length - 25); i < lines.length; i++) {
            System.out.println(lines[i]);
        }
        System.out.println();
        // чтение RegSettings.json ПОТОКОМ (FileInputStream): тест заявлен
        // Java 1.6 совместимым, а java.nio.file.Files.readAllBytes и
        // File.toPath() — API Java 7 (на стенде с библиотеками 1.6
        // компиляция падала «не находится библиотека»)
        ByteArrayOutputStream regBuf = new ByteArrayOutputStream();
        java.io.FileInputStream regIn = new java.io.FileInputStream(
                new java.io.File(workDir + "/RegSettings.json"));
        try {
            byte[] b = new byte[8192];
            int n;
            while ((n = regIn.read(b)) > 0) {
                regBuf.write(b, 0, n);
            }
        } finally {
            regIn.close();
        }
        String reg = new String(regBuf.toByteArray(), "UTF-8");
        boolean ok = registered && !noClassDef && reg.contains("\"900\"");
        System.out.println("registered=" + registered + " noClassDef=" + noClassDef
                + " regSettingsHas900=" + reg.contains("\"900\""));
        System.out.println(regCalls.get() > 0
                ? "RegProgramID calls: " + regCalls.get()
                : "RegProgramID: НЕ ВЫЗВАН");
        System.out.println(ok
                ? "ALL PASS — jar работает без ConnectUtils.jar (классы встроены)"
                : "FAILED — см. вывод процесса выше");
        System.exit(ok ? 0 : 1);
    }
}
