/*
 * Локальная копия Servers.Apps.Send из библиотеки ConnectUtils.jar
 * (2024 г.), дополненная таймаутами (через Servers.Apps.Connect),
 * корректным закрытием потоков и диагностикой ошибок.
 *
 * ДО ФИКСА (декомпилированный оригинал):
 *  - oos.writeObject(temp) без flush()/close() перед чтением ответа:
 *    тело запроса могло не дойти до сервера (буфер ObjectOutputStream),
 *    ответ читался до фактической отправки запроса;
 *  - потоки не закрывались: на длинных циклах копились открытые
 *    дескрипторы сокетов;
 *  - все исключения глотались ПУСТЫМИ catch: вызывающий код видел
 *    только null без причины (в логе клиента не было НИЧЕГО).
 *
 * ТЕПЕРЬ:
 *  - flush()+close() запроса до чтения ответа (как в ServletCom);
 *  - потоки закрываются в finally;
 *  - IOException/ClassNotFoundException печатаются в stderr с именем
 *    сервлета и адресом сервера - причина зависания/отказа видна в логе;
 *  - таймауты из Servers.Apps.Connect (15 с соединение / 120 с чтение):
 *    зависший сервер больше не держит поток вечно, клиент получает
 *    исключение по таймауту и уходит на резервный сервер.
 */
package Servers.Apps;

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.URLConnection;
import java.util.Vector;
import javax.imageio.ImageIO;

public class Send {
    public static Object Data(Object temp, String servlet, String Host, Integer Port) {
        Object result = null;
        ObjectOutputStream oos = null;
        ObjectInputStream ois = null;
        String target = servlet + " @ " + Host + ":" + Port;
        try {
            URLConnection con = Connect.Connect(servlet, Host, Port);
            OutputStream outstream = con.getOutputStream();
            oos = new ObjectOutputStream(outstream);
            oos.writeObject(temp);
            //закрываем тело запроса ДО чтения ответа: без flush сервер
            //может не получить данные (буфер), ответ - обрыв соединения
            oos.flush();
            oos.close();
            oos = null;
            InputStream instr = con.getInputStream();
            ois = new ObjectInputStream(instr);
            result = ois.readObject();
        }
        catch (IOException ex) {
            System.err.println("[ConnectUtils] IO error calling " + target + " - "
                    + ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
        catch (ClassNotFoundException ex) {
            System.err.println("[ConnectUtils] ClassNotFound reading response from " + target
                    + " - " + ex.getMessage());
        }
        catch (Exception ex) {
            System.err.println("[ConnectUtils] Unexpected error calling " + target
                    + " - " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
        finally {
            if (oos != null) {
                try { oos.close(); } catch (IOException ignore) { }
            }
            if (ois != null) {
                try { ois.close(); } catch (IOException ignore) { }
            }
        }
        return result;
    }

    public static Image Image(Vector d, String servlet, String Host, Integer Port) {
        BufferedImage result = null;
        try {
            URLConnection con = Connect.Connect(servlet, Host, Port);
            OutputStream outstream = con.getOutputStream();
            ObjectOutputStream oos = new ObjectOutputStream(outstream);
            oos.writeObject(d);
            oos.flush();
            oos.close();
            InputStream instr = con.getInputStream();
            result = ImageIO.read(instr);
            instr.close();
        }
        catch (IOException ex) {
            System.err.println("[ConnectUtils] Image IO error calling " + servlet
                    + " @ " + Host + ":" + Port + " - " + ex.getMessage());
        }
        return result;
    }
}
