package web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;

/**
 * Тест режимов выбора сервера (ServerSelect/ServerSettings, Java 6).
 *
 * Мок-сервер приложений отвечает на /Main/ListServers (список из двух
 * серверов, как в проекте Main) и /Main/TestServer (True) — тот же протокол
 * java-сериализации, что в утилите соединения.
 *
 * Проверяется: режим по умолчанию auto, выбор local (ID=1) и manual,
 * сохранение/чтение ServerSettings.json, откат на автоматический выбор при
 * недоступном сервере режима (настройка при этом не меняется) и возврат
 * текущего активного сервера без похода в сеть.
 */
public class ServerSelectTest {

    static int failed = 0;

    static void check(boolean cond, String name) {
        System.out.println((cond ? "[OK] " : "[FAIL] ") + name);
        if (!cond) {
            failed++;
        }
    }

    static String ip(HashMap srv) {
        return srv == null ? "" : String.valueOf(srv.get("IP"));
    }

    static int port(HashMap srv) {
        return srv == null ? 0 : Integer.parseInt(String.valueOf(srv.get("Port")));
    }

    public static void main(String[] args) throws Exception {
        final int[] mockPort = new int[1];
        HttpServer mock = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mock.createContext("/", new HttpHandler() {
            public void handle(HttpExchange t) throws IOException {
                String path = t.getRequestURI().getPath();
                if (path.endsWith("/ListServers") || path.endsWith("/TestServer")) {
                    try {
                        ObjectInputStream in = new ObjectInputStream(t.getRequestBody());
                        in.readObject();
                        in.close();
                    } catch (ClassNotFoundException e) {
                    }
                    Object out;
                    if (path.endsWith("/ListServers")) {
                        // два доступных сервера: ID=1 (тестовый) и ID=2
                        ArrayList list = new ArrayList();
                        HashMap s1 = new HashMap();
                        s1.put("ID", "1");
                        s1.put("IP", "127.0.0.1");
                        s1.put("Port", String.valueOf(mockPort[0]));
                        s1.put("Online", "1");
                        s1.put("Active", "1");
                        s1.put("AccessTime", "1000");
                        list.add(s1);
                        HashMap s2 = new HashMap();
                        s2.put("ID", "2");
                        s2.put("IP", "127.0.0.1");
                        s2.put("Port", String.valueOf(mockPort[0]));
                        s2.put("Online", "1");
                        s2.put("Active", "1");
                        s2.put("AccessTime", "1000");
                        list.add(s2);
                        out = list;
                    } else {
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
                    return;
                }
                t.sendResponseHeaders(404, -1);
                t.close();
            }
        });
        mock.start();
        mockPort[0] = mock.getAddress().getPort();

        LinkedHashMap conf = new LinkedHashMap();
        conf.put("Application_Server_Main", "127.0.0.1");
        conf.put("Application_Server_Main_Port", String.valueOf(mockPort[0]));
        conf.put("Application_Server_Reserv", "127.0.0.1");
        conf.put("Application_Server_Reserv_Port", String.valueOf(mockPort[0]));
        javasync2.OptionsSync.setConfig(conf);
        javasync2.ServerSettings.getFile().delete();
        reset();

        // --- режим по умолчанию: автоматический выбор ---
        check(javasync2.ServerSettings.MODE_AUTO.equals(javasync2.ServerSettings.getMode()),
                "default mode is auto");
        check("Автоматический выбор".equals(javasync2.ServerSelect.modeTitle()),
                "auto mode title");

        // --- авто: apply() выбирает по алгоритму (первый из конфига -> список -> активный) ---
        HashMap srv = javasync2.ServerSelect.apply();
        check(srv != null && "127.0.0.1".equals(ip(srv)) && port(srv) == mockPort[0],
                "auto apply resolves server via ListServers");
        check(javasync2.ServerSelect.lastNote().length() == 0, "no fallback note in auto");

        // --- local: сервер ID=1 из списка ---
        check(javasync2.ServerSettings.save(javasync2.ServerSettings.MODE_LOCAL, "", "", ""),
                "save local mode");
        check(javasync2.ServerSettings.getFile().exists(), "ServerSettings.json created");
        javasync2.ServerSelect.resetCache();
        srv = javasync2.ServerSelect.apply();
        check(srv != null && "127.0.0.1".equals(ip(srv)) && port(srv) == mockPort[0],
                "local apply returns test server (ID=1)");
        check("Локальный (тестовый) сервер".equals(javasync2.ServerSelect.modeTitle()),
                "local mode title");

        // --- manual: сервер, выбранный вручную из доступных ---
        HashMap inList = javasync2.ServerSelect.findInList("127.0.0.1", String.valueOf(mockPort[0]));
        check(inList != null, "findInList finds available server");
        check(javasync2.ServerSelect.findInList("10.9.9.9", "9") == null,
                "findInList rejects unknown server");
        check(javasync2.ServerSettings.save(javasync2.ServerSettings.MODE_MANUAL,
                "2", "127.0.0.1", String.valueOf(mockPort[0])), "save manual mode");
        javasync2.ServerSelect.resetCache();
        srv = javasync2.ServerSelect.apply();
        check(srv != null && "127.0.0.1".equals(ip(srv)) && port(srv) == mockPort[0],
                "manual apply returns chosen server");
        check("2".equals(String.valueOf(srv.get("ID"))), "manual server ID from settings");
        HashMap manualRead = javasync2.ServerSettings.getManualServer();
        check(manualRead != null && "2".equals(String.valueOf(manualRead.get("ID")))
                && String.valueOf(manualRead.get("Port")).equals(String.valueOf(mockPort[0])),
                "manual server persisted in ServerSettings.json (round-trip)");

        // --- manual: недоступен -> автоматический выбор, настройка не меняется ---
        javasync2.ServerSettings.save(javasync2.ServerSettings.MODE_MANUAL,
                "9", "127.0.0.1", "1"); // закрытый порт — соединение отклоняется сразу
        javasync2.ServerSelect.resetCache();
        srv = javasync2.ServerSelect.apply();
        check(srv != null && "127.0.0.1".equals(ip(srv)) && port(srv) == mockPort[0],
                "dead manual server falls back to auto (via config/ListServers)");
        check(javasync2.ServerSelect.lastNote().indexOf("недоступен") > 0,
                "note explains fallback to auto");
        check(javasync2.ServerSettings.MODE_MANUAL.equals(javasync2.ServerSettings.getMode()),
                "mode setting NOT changed by fallback");

        // --- local: списка серверов нет -> автоматический выбор ---
        javasync2.ServerSettings.save(javasync2.ServerSettings.MODE_LOCAL, "", "", "");
        reset();
        srv = javasync2.ServerSelect.apply();
        check(srv != null && port(srv) == mockPort[0],
                "local without server list falls back to auto");
        check(javasync2.ServerSelect.lastNote().indexOf("недоступен") > 0,
                "local fallback note");

        // --- auto: активный уже выбран — возвращается без хождения по сети ---
        javasync2.ServerSettings.save(javasync2.ServerSettings.MODE_AUTO, "", "", "");
        HashMap preset = new HashMap();
        preset.put("ID", "7");
        preset.put("IP", "10.5.5.5");
        preset.put("Port", "9090");
        preset.put("Online", "1");
        preset.put("Active", "1");
        preset.put("AccessTime", "1");
        javasync2.OptionsSync.setServer(preset);
        javasync2.ServerSelect.resetCache();
        srv = javasync2.ServerSelect.apply();
        check("10.5.5.5".equals(ip(srv)) && port(srv) == 9090,
                "auto returns current active without probing");

        // --- неизвестный режим нормализуется в auto ---
        javasync2.ServerSettings.save("bogus", "", "", "");
        check(javasync2.ServerSettings.MODE_AUTO.equals(javasync2.ServerSettings.getMode()),
                "unknown mode normalized to auto");

        javasync2.ServerSettings.getFile().delete();
        mock.stop(0);
        System.out.println(failed == 0 ? "SERVERSELECT TESTS PASSED"
                : ("SERVERSELECT TESTS FAILED: " + failed));
        System.exit(failed == 0 ? 0 : 1);
    }

    static void reset() {
        javasync2.OptionsSync.setServer(null);
        javasync2.OptionsSync.setServerList(null);
        javasync2.ServerSelect.resetCache();
    }
}
