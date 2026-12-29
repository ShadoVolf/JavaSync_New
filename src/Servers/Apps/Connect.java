/*
 * Локальная копия Servers.Apps.Connect из библиотеки ConnectUtils.jar
 * (2024 г.), дополненная сетевыми таймаутами.
 *
 * ДО ФИКСА: URLConnection открывался БЕЗ setConnectTimeout/setReadTimeout.
 * Зависший сервер приложений (полуоткрытое TCP-соединение, зависший поток
 * Tomcat, firewall молча отбрасывает пакеты) держал поток клиента ВЕЧНО:
 * getOutputStream()/getInputStream()/readObject() блокируются без ограничения,
 * исключение не выбрасывается никогда. Клиент при этом мог быть в пути
 * регистрации по новому IP (getProgramID -> RegProgramID -> LoadOptions):
 * цикл запуска вис на первом же зависшем запросе, программа не отвечала,
 * помогал только перезапуск.
 *
 * ТЕПЕРЬ: connectTimeout 15 с / readTimeout 120 с (как в ServletCom:
 * CONNECT_TIMEOUT_MS/READ_TIMEOUT_MS). Значения можно переопределить
 * системными свойствами appserver.connectTimeout / appserver.readTimeout
 * (мс), например для медленных каналов установок.
 *
 * Классы этого пакета в src/ КОПИРУЮТ jar: при сборке src компилируется
 * в build/classes, который идёт в classpath ПЕРЕД lib/ConnectUtils.jar,
 * поэтому загрузчик берёт эти версии. Состав и сигнатуры методов
 * (Connect.Connect, Send.Data, Send.Image, Operations.getServerList/
 * testServer/testServerList, Options.Operation, Options.ServerList)
 * повторяют декомпилированный оригинал - весь остальной код клиента
 * работает без изменений.
 */
package Servers.Apps;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;

public class Connect {

    /** Таймаут установки соединения (мс). */
    public static final int CONNECT_TIMEOUT_MS = intProperty(
            "appserver.connectTimeout", 15000);

    /** Таймаут чтения ответа (мс). */
    public static final int READ_TIMEOUT_MS = intProperty(
            "appserver.readTimeout", 120000);

    /** Читает целочисленное системное свойство с значением по умолчанию. */
    private static int intProperty(String name, int def) {
        try {
            String v = System.getProperty(name);
            if (v != null && v.trim().length() > 0) {
                return Integer.parseInt(v.trim());
            }
        } catch (Throwable ignore) {
            //невалидное значение - используем default
        }
        return def;
    }

    public static URLConnection Connect(String servlet, String Host, Integer Port)
            throws MalformedURLException, IOException {
        String servletpath = "/Main/" + servlet;
        URL urlServlet = new URL("http", Host, Port, servletpath);
        URLConnection con = urlServlet.openConnection();
        con.setDoInput(true);
        con.setDoOutput(true);
        con.setUseCaches(false);
        con.setRequestProperty("Content-Type", "application/x-java-serialized-object");
        //ДОБАВЛЕНО: таймауты соединения и чтения. Без них зависший сервер
        //держал поток вечно (см. комментарий класса).
        con.setConnectTimeout(CONNECT_TIMEOUT_MS);
        con.setReadTimeout(READ_TIMEOUT_MS);
        return con;
    }
}
