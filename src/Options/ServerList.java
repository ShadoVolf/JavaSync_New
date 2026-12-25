/*
 * Локальная копия Options.ServerList из библиотеки ConnectUtils.jar
 * (2024 г.). Сигнатуры сохранены. Добавлена только защита getServerList
 * от ещё не установленного списка (возвращается пустой список, а не null:
 * callers итерируют результат).
 */
package Options;

import java.util.ArrayList;

public class ServerList {
    private static ArrayList APPSList;
    private static ArrayList FTPList;
    private static ArrayList MySQLList;
    private static ArrayList MSSQLServer;

    public static ArrayList getServerList(String Type) {
        ArrayList result = new ArrayList();
        if (Type.equals("Application")) {
            result = APPSList;
        } else if (Type.equals("FTP")) {
            result = FTPList;
        } else if (Type.equals("MySQL")) {
            result = MySQLList;
        } else if (Type.equals("MSSQL")) {
            result = MSSQLServer;
        }
        if (result == null) {
            //список этого типа ещё не запрашивался: пустой список вместо
            //null (итерация по null роняла testServerList)
            result = new ArrayList();
        }
        return result;
    }

    public static void setServerList(String Type, ArrayList list) {
        if (Type.equals("Application")) {
            APPSList = list;
        } else if (Type.equals("FTP")) {
            FTPList = list;
        } else if (Type.equals("MySQL")) {
            MySQLList = list;
        } else if (Type.equals("MSSQL")) {
            MSSQLServer = list;
        }
    }
}
