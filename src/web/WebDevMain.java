package web;

import java.util.LinkedHashMap;

/**
 * Мини-обёртка для ручного запуска web-сервера без клиента (для отладки/теста).
 */
public class WebDevMain {

    public static void main(String[] args) throws Exception {
        LinkedHashMap conf = new LinkedHashMap();
        conf.put(WebServer.PARAM_ENABLED, "1");
        conf.put(WebServer.PARAM_PORT, "18080");
        javasync2.OptionsSync.setConfig(conf);

        WebServer.STATUS.id = "TEST-ID";
        WebServer.STATUS.serial = "SER123";
        WebServer.STATUS.ip = "127.0.0.1";
        WebServer.STATUS.serverIP = "192.168.0.1";
        WebServer.STATUS.serverPort = 8081;
        WebServer.STATUS.version = "1.0-test";
        WebServer.STATUS.log("INFO", "dev main started");

        WebServer.start();
        if (!WebServer.started) {
            System.out.println("server not started");
            System.exit(1);
        }
        System.out.println("server running, press Ctrl+C to stop");
        Object lock = new Object();
        synchronized (lock) {
            while (true) {
                lock.wait();
            }
        }
    }
}
