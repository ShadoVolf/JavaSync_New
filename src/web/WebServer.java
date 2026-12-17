package web;

import javasync2.OptionsSync;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

/**
 * Встроенный HTTP-сервер web-интерфейса JavaSync2 (Java 17).
 * Использует com.sun.net.httpserver (без внешних зависимостей), но с
 * современным кодом: switch-выражения, records, var.
 *
 * @author dima
 */
public final class WebServer {

    public static final int DEFAULT_PORT = 8080;
    public static final String PARAM_PORT = "WebPort";
    public static final String PARAM_ENABLED = "WebEnabled";

    public static volatile boolean started = false;
    public static volatile WebStatus STATUS = new WebStatus();
    static com.sun.net.httpserver.HttpServer INSTANCE;

    private WebServer() {
    }

    /** Запускает web-сервер, если WebEnabled=1 в Sync.config. */
    public static void start() {
        var conf = OptionsSync.getConfig();
        if (conf == null) {
            return;
        }
        if (!"1".equals(String.valueOf(conf.get(PARAM_ENABLED)))) {
            System.out.println("[WebServer] disabled (WebEnabled != 1)");
            return;
        }
        int port = DEFAULT_PORT;
        try {
            port = Integer.parseInt(String.valueOf(conf.get(PARAM_PORT)).strip());
        } catch (NumberFormatException | NullPointerException ex) {
            System.err.println("[WebServer] bad WebPort, using default " + DEFAULT_PORT);
        }
        try {
            var server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress(port), 0);
            var router = new WebRouter();
            server.createContext("/", router::handle);
            server.setExecutor(Executors.newFixedThreadPool(8));
            server.start();
            INSTANCE = server;
            started = true;
            System.out.println("[WebServer] started on port " + port
                    + " (http://" + javasync2.utyl.getIPLocal() + ":" + port + "/)");
        } catch (IOException ex) {
            System.err.println("[WebServer] start failed on port " + port + ": " + ex);
        }
    }

    public static void stop() {
        if (INSTANCE != null) {
            INSTANCE.stop(0);
        }
        started = false;
    }
}
