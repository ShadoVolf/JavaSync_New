package javasync2;

/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;

/**
 *
 * @author User
 */
public class ServletCom {
    private final String servlet;
    private final String Host;
    private final Integer Port;

    static {
        //Переиспользование keep-alive соединений на старых JRE даёт
        //«SocketException: Unexpected end of file from server»: клиент берёт
        //из кэша сокет, который сервер уже закрыл, и POST автоматически не
        //повторяется — запрос умирает с НУЛЁМ байтов ответа (проявлялось как
        //«TestSetupFilesServlet: сравнение вернуло 0» и «строк: 0» при живом
        //сервере, тогда как соседние вызовы проходили). Все запросы идут на
        //СВЕЖЕМ соединении; вернуть можно явно:
        //System.setProperty("http.keepAlive", "true") до старта клиента
        if (System.getProperty("http.keepAlive") == null) {
            System.setProperty("http.keepAlive", "false");
        }
    }

    /** Connect timeout (ms). */
    private static final int CONNECT_TIMEOUT_MS = 15000;
    /** Read timeout (ms) — large files / slow DB. */
    private static final int READ_TIMEOUT_MS = 180000;

    public ServletCom(String serv, String host, Integer port) {
        servlet = serv;
        Host = host;
        Port = port;
    }

    private URLConnection getServletConnection()
            throws MalformedURLException, IOException {

        String servletpath = "/Main/" + servlet;
        URL urlServlet = new URL("http", Host, Port, servletpath);
        URLConnection con = urlServlet.openConnection();

        con.setDoInput(true);
        con.setDoOutput(true);
        con.setUseCaches(false);
        con.setRequestProperty(
                "Content-Type",
                "application/x-java-serialized-object");
        con.setConnectTimeout(CONNECT_TIMEOUT_MS);
        con.setReadTimeout(READ_TIMEOUT_MS);

        return con;
    }

    public String onSendDataStringString(String d) {
        String result;
        Object temp = SendData(d);
        if (temp != null) {
            result = temp.toString();
        } else {
            result = "";
        }
        return result;
    }

    /**
     * Sends a serialized object to the servlet and reads the response object.
     * Always flushes/closes streams. Logs exceptions to stderr (and optionally via utyl if available).
     * Logs request duration when JavaSync2.TimingEnabled is true.
     *
     * @return response object, or null on network/serialization error
     */
    public Object SendData(Object temp) {
        Object result = null;
        ObjectOutputStream oos = null;
        ObjectInputStream ois = null;
        long t0 = System.currentTimeMillis();
        String target = servlet + " @ " + Host + ":" + Port;
        try {
            URLConnection con = getServletConnection();
            OutputStream outstream = con.getOutputStream();
            oos = new ObjectOutputStream(outstream);
            oos.writeObject(temp);
            oos.flush();
            // Important: finish the request body before reading the response
            oos.close();
            oos = null;

            InputStream instr = con.getInputStream();
            ois = new ObjectInputStream(instr);
            result = ois.readObject();
        } catch (IOException ex) {
            System.err.println("[ServletCom] IO error calling " + target
                    + " — " + ex.getClass().getSimpleName()
                    + ": " + ex.getMessage());
            ex.printStackTrace(System.err);
        } catch (ClassNotFoundException ex) {
            System.err.println("[ServletCom] ClassNotFound reading response from " + servlet
                    + " — " + ex.getMessage());
            ex.printStackTrace(System.err);
        } catch (Exception ex) {
            System.err.println("[ServletCom] Unexpected error calling " + target
                    + " — " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            ex.printStackTrace(System.err);
        } finally {
            if (oos != null) {
                try { oos.close(); } catch (IOException ignore) { }
            }
            if (ois != null) {
                try { ois.close(); } catch (IOException ignore) { }
            }
            long dt = System.currentTimeMillis() - t0;
            if (JavaSync2.TimingEnabled) {
                System.out.println("[TIMING] +" + (System.currentTimeMillis() - JavaSync2.ProgramStartMs)
                        + " ms | request " + dt + " ms → " + target
                        + (result == null ? " (null/error)" : " OK"));
            }
        }
        return result;
    }

    /**
     * SendData с ОДНИМ автоматическим повтором — только для безопасных
     * (только читающих) вызовов: обрыв соединения без ответа
     * («Unexpected end of file from server») не должен оставлять цикл
     * файлов установки без набора. Повтор идёт по свежему соединению
     * (http.keepAlive=false). Записывающие вызовы (Write_Setup_Files,
     * выгрузки) повтору не подлежат — возможен двойной перенос.
     *
     * @return ответ, либо null, если оба попытки не получили ответа
     */
    public Object SendDataRead(Object temp) {
        Object res = SendData(temp);
        if (res == null) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return null;
            }
            System.err.println("[ServletCom] повтор читающего запроса " + servlet
                    + " @ " + Host + ":" + Port + " — первый не получил ответа");
            res = SendData(temp);
        }
        return res;
    }
}
