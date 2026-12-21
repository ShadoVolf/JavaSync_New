package javasync2;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.HashMap;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/**
 * Интеграционный тест отправки скриншота W2200 «как в бою»:
 * реальный ServletCom (тот же класс, которым шлёт ScreenShotSync.sendMap)
 * по HTTP к локальному серверу, повторяющему логику сервлета
 * UploadScreenShot (десериализация HashMap, запись PNG на диск,
 * ответ {Status: True}).
 *
 * Сценарии:
 *   A) status-запрос (без ScreenShot)  -> Status True, файл НЕ пишется;
 *   B) скриншот (byte[] PNG)           -> Status True, файл на диске
 *                                         побайтно равен отправленному;
 *   C) несуществующий сервлет (404)    -> SendData null (это и есть
 *      «Не удалось отправить скриншот на сервер»: маппинга нет в web.xml).
 *
 * Запуск: java -cp ... javasync2.W2200SendIntegrationTest
 * Код возврата 0 — все сценарии прошли.
 */
public class W2200SendIntegrationTest {

    static int passed = 0, failed = 0;
    static File screensDir = new File("/tmp/w2200_it_screens");

    public static void main(String[] args) throws Exception {
        screensDir.mkdirs();
        // чистый старт
        File[] old = screensDir.listFiles();
        if (old != null) { for (int i = 0; i < old.length; i++) old[i].delete(); }

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 18099), 0);
        server.createContext("/Main/UploadScreenShot", new UploadHandler());
        server.createContext("/Main/NoSuchServlet", new NotFoundHandler()); // 404 по умолчанию
        server.start();
        int port = server.getAddress().getPort();
        System.out.println("test server on 127.0.0.1:" + port);

        try {
            // --- A) статус (как sendMap(status, "UploadScreenShot")) ---
            HashMap status = new HashMap();
            status.put("ID", "TEST-ID");
            status.put("IP", "127.0.0.1");
            status.put("Type", "Sync");
            status.put("DateTime", "21.12.26 10:00:00");
            status.put("ScreenW", "1440");
            status.put("ScreenH", "900");
            HashMap rA = send(port, status);
            check("A: статус принят (Status=True)", "True".equals(rA.get("Status")));
            check("A: файл НЕ пишется для статуса", screensDir.listFiles().length == 0);

            // --- B) скриншот (byte[] PNG, как res.annotatedPng) ---
            byte[] png = makePng();
            HashMap shot = new HashMap();
            shot.put("ID", "TEST-ID");
            shot.put("IP", "127.0.0.1");
            shot.put("DateTime", "21.12.26 10:05:00");
            shot.put("FileName", "W2200_20261221_100500.png");
            shot.put("ScreenShot", png);
            HashMap rB = send(port, shot);
            check("B: скриншот принят (Status=True)", "True".equals(rB.get("Status")));
            File stored = new File(screensDir, "W2200_20261221_100500.png");
            check("B: файл записан на диск", stored.isFile());
            check("B: содержимое побайтно то же", bytesEqual(png, stored));

            // --- C) 404: маппинга нет (до деплоя web.xml) ---
            Object rC = new ServletCom("NoSuchServlet", "127.0.0.1", port).SendData(shot);
            check("C: 404 -> SendData=null (клиент видит «не удалось отправить»)", rC == null);
        } finally {
            server.stop(0);
        }
        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** Отправка реальным ServletCom + разбор ответа как в sendMap(). */
    static HashMap send(int port, HashMap data) throws Exception {
        Object resp = new ServletCom("UploadScreenShot", "127.0.0.1", port).SendData(data);
        if (resp instanceof HashMap) {
            return (HashMap) resp;
        }
        throw new AssertionError("не HashMap: " + resp);
    }

    /** Генерация маленького PNG (1x1) — как annotatedPng, но без AWT. */
    static byte[] makePng() throws Exception {
        java.awt.image.BufferedImage im =
                new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(im, "png", bos);
        return bos.toByteArray();
    }

    static boolean bytesEqual(byte[] a, File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            if (off != a.length) return false;
            for (int i = 0; i < a.length; i++) {
                if (a[i] != b[i]) return false;
            }
            return true;
        } finally {
            in.close();
        }
    }

    static void check(String name, boolean ok) {
        System.out.println((ok ? "  [OK]   " : "  [FAIL] ") + name);
        if (ok) passed++; else failed++;
    }

    /** Логика как в UploadScreenShot.processRequest + запись на диск как W2200Status.storeScreen. */
    static class UploadHandler implements HttpHandler {
        public void handle(HttpExchange ex) throws java.io.IOException {
            try {
                InputStream in = ex.getRequestBody();
                ObjectInputStream oin = new ObjectInputStream(in);
                HashMap echo = (HashMap) oin.readObject();
                oin.close();
                HashMap out = new HashMap();
                Object screen = echo.get("ScreenShot");
                if (screen instanceof byte[]) {
                    byte[] png = (byte[]) screen;
                    String name = new File(String.valueOf(echo.get("FileName"))).getName();
                    File outf = new File(screensDir, name);
                    FileOutputStream fos = new FileOutputStream(outf); // как storeScreen
                    try { fos.write(png); } finally { fos.close(); }
                    out.put("Status", "True");
                    out.put("Message", "Screenshot stored");
                } else {
                    out.put("Status", "True");
                    out.put("Message", "status stored");
                }
                ex.getResponseHeaders().set("Content-Type", "application/x-java-serialized-object");
                ex.sendResponseHeaders(200, 0);
                OutputStream os = ex.getResponseBody();
                ObjectOutputStream oos = new ObjectOutputStream(os);
                oos.writeObject(out);
                oos.close();
            } catch (ClassNotFoundException e) {
                ex.sendResponseHeaders(500, 0);
                ex.close();
            }
        }
    }

    static class NotFoundHandler implements HttpHandler {
        public void handle(HttpExchange ex) throws java.io.IOException {
            ex.sendResponseHeaders(404, 0);
            ex.close();
        }
    }
}
