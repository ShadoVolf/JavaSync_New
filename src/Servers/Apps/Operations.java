/*
 * Локальная копия Servers.Apps.Operations из библиотеки ConnectUtils.jar
 * (2024 г.); функциональность та же (вызовы через Send.Data, который
 * теперь с таймаутами), добавлена защита от пустых значений IP/Port.
 *
 * Оригинал падал NullPointerException при отсутствии ключа IP/Port в
 * карте сервера (server.get("IP").toString()): строка ServerList с пустым
 * полем роняла весь цикл проверки серверов. Теперь такой сервер просто
 * считается недоступным (testServer -> false).
 */
package Servers.Apps;

import Options.Operation;
import Options.ServerList;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;

public class Operations extends Operation {

    public Operations(String host, Integer port) {
        super(host, port);
    }

    public Operations(HashMap server) {
        super(server);
    }

    public ArrayList getServerList(String Type) {
        ArrayList result = (ArrayList) Send.Data(Type, "ListServers", this.Host, this.Port);
        return result;
    }

    public static boolean testServer(HashMap server) {
        boolean result = false;
        Object hostObj = server.get("IP");
        Object portObj = server.get("Port");
        if (hostObj == null || portObj == null
                || hostObj.toString().trim().length() == 0
                || portObj.toString().trim().length() == 0) {
            //пустая строка ServerList - сервер недоступен, а не NPE всего цикла
            server.put("Online", Boolean.FALSE);
            server.put("AccessTime", Long.valueOf(99999L));
            return false;
        }
        String host = hostObj.toString();
        Date date1 = new Date();
        Integer port = Integer.valueOf(portObj.toString());
        String res = (String) Send.Data("Test", "TestServer", host, port);
        Date date2 = new Date();
        long ml = date2.getTime() - date1.getTime();
        server.put("AccessTime", Long.valueOf(ml));
        result = res != null ? res.equals("True") : false;
        return result;
    }

    public static void testServerList(boolean Active) {
        ArrayList temp = ServerList.getServerList("Application");
        if (temp == null) {
            return; //список ещё не получен - проверять нечего (было NPE)
        }
        for (Object key : temp) {
            HashMap server = (HashMap) key;
            if (Active) {
                if (!server.get("Active").toString().equals("1")) continue;
                server.put("Online", Operations.testServer(server));
                continue;
            }
            server.put("Online", Operations.testServer(server));
        }
        ServerList.setServerList("Application", temp);
    }
}
