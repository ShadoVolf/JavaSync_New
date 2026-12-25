/*
 * Локальная копия Options.Operation из библиотеки ConnectUtils.jar
 * (2024 г.). Сигнатуры сохранены: Servers.Apps.Operations наследует
 * этот класс, остальной код клиента не меняется. Добавлена защита
 * конструктора от карты сервера без IP/Port (раньше NPE при создании
 * Operations(server) ронял выбор сервера).
 */
package Options;

import java.util.ArrayList;
import java.util.HashMap;

public abstract class Operation {
    protected final String Host;
    protected final Integer Port;

    public Operation(String host, Integer port) {
        this.Host = host;
        this.Port = port;
    }

    public Operation(HashMap server) {
        Object ip = server == null ? null : server.get("IP");
        Object port = server == null ? null : server.get("Port");
        //пустые IP/Port не роняют создание операции: передаём заведомо
        //нерабочий адрес, запрос по нему не выполнится (Send.Data -> null)
        this.Host = ip == null ? "" : ip.toString();
        this.Port = Integer.valueOf(port == null || port.toString().trim().length() == 0
                ? "0" : port.toString().trim());
    }

    public abstract ArrayList getServerList(String var1);
}
