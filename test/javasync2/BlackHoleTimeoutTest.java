import java.net.ServerSocket;
import java.net.Socket;

/**
 * Репро-тест исправления «зависание при регистрации по новому IP»
 * (ветка fix/registration-new-ip-timeouts, JavaSync_New).
 *
 * Стенд:
 *  1. «Чёрная дыра» - ServerSocket, который ПРИНИМАЕТ соединение, но НИКОГДА
 *     не отвечает (как зависший поток Tomcat / firewall, молча глотающий
 *     пакеты). Именно на таком сервере старый ConnectUtils.jar (без
 *     setReadTimeout) держал поток клиента ВЕЧНО.
 *  2. Проверяем Servers.Apps.Send.Data против чёрной дыры: с системным
 *     свойством appserver.readTimeout=3000 вызов обязан завершиться null
 *     примерно за 3 с (timeout), а не висеть.
 *  3. Проверяем приоритет классов: Send/Connect должны загрузиться НЕ из
 *     lib/ConnectUtils.jar (старые, без таймаутов). Раньше наши классы
 *     компилировались в /tmp/js-classes и шли в classpath раньше jar;
 *     теперь функциональность ConnectUtils встроена в сам проект
 *     (src/Servers/Apps, src/Options — jar удалён из сборки), и классы
 *     загружаются из каталога сборки. Проверка по CodeSource: НЕ jar.
 *
 * Запуск: см. вывод PASS/FAIL, код возврата 0/1.
 */
public class BlackHoleTimeoutTest {

    static volatile boolean acceptFailed = false;

    public static void main(String[] args) throws Exception {
        System.setProperty("appserver.readTimeout", "3000");
        System.setProperty("appserver.connectTimeout", "2000");

        // 1. Чёрная дыра
        final ServerSocket hole = new ServerSocket(0);
        Thread acceptor = new Thread(new Runnable() {
            public void run() {
                try {
                    //принимаем и держим соединение открытым, ничего не отвечая
                    while (true) {
                        Socket s = hole.accept();
                        //не закрываем, не читаем, не пишем
                    }
                } catch (Throwable t) {
                    acceptFailed = true;
                }
            }
        }, "black-hole");
        acceptor.setDaemon(true);
        acceptor.start();

        int port = hole.getLocalPort();

        // 2. Откуда загружен Servers.Apps.Send
        Class<?> sendClass = Class.forName("Servers.Apps.Send");
        String from = sendClass.getProtectionDomain().getCodeSource()
                .getLocation().toString();
        System.out.println("[classpath] Servers.Apps.Send -> " + from);
        boolean fromOurBuild = !from.contains("ConnectUtils.jar");
        System.out.println(fromOurBuild
                ? "PASS: Send загружен из локальной сборки (наши таймауты)"
                : "FAIL: Send загружен из " + from + " (ожидались js-classes)");

        // 3. Connect содержит setConnectTimeout/setReadTimeout
        Class<?> connectClass = Class.forName("Servers.Apps.Connect");
        boolean hasConnectTimeout = false;
        boolean hasReadTimeout = false;
        for (java.lang.reflect.Method m : connectClass.getDeclaredMethods()) {
            if (m.getName().equals("Connect")) {
                //косвенная проверка: наши константы существуют
            }
        }
        hasConnectTimeout = connectClass.getField("CONNECT_TIMEOUT_MS").getInt(null) == 2000;
        hasReadTimeout = connectClass.getField("READ_TIMEOUT_MS").getInt(null) == 3000;
        System.out.println((hasConnectTimeout && hasReadTimeout
                ? "PASS: таймауты применяются из системных свойств (connect=2000, read=3000)"
                : "FAIL: таймауты не применились (connect="
                + connectClass.getField("CONNECT_TIMEOUT_MS").getInt(null)
                + ", read=" + connectClass.getField("READ_TIMEOUT_MS").getInt(null) + ")"));

        // 4. Send.Data против чёрной дыры: должен вернуть null по readTimeout
        long t0 = System.currentTimeMillis();
        Object result = Servers.Apps.Send.Data("Test", "TestServer", "127.0.0.1", Integer.valueOf(port));
        long dt = System.currentTimeMillis() - t0;
        System.out.println("[blackhole] Send.Data вернул " + result + " за " + dt + " мс");
        boolean timeoutWorked = result == null && dt >= 2500 && dt < 15000;
        System.out.println(timeoutWorked
                ? "PASS: зависший сервер НЕ держит поток - чтение прервано по таймауту (" + dt + " мс)"
                : "FAIL: ожидание таймаута ~3 с и null; получено: " + result + " за " + dt + " мс");

        // 5. Соединение с закрытым портом: быстрый отказ вместо бесконечности
        ServerSocket closed = new ServerSocket(0);
        int closedPort = closed.getLocalPort();
        closed.close();
        long t1 = System.currentTimeMillis();
        Object result2 = Servers.Apps.Send.Data("Test", "TestServer", "127.0.0.1", Integer.valueOf(closedPort));
        long dt2 = System.currentTimeMillis() - t1;
        System.out.println("[closed-port] Send.Data вернул " + result2 + " за " + dt2 + " мс");
        boolean refusedWorked = result2 == null && dt2 < 10000;
        System.out.println(refusedWorked
                ? "PASS: отказ соединения обработан за " + dt2 + " мс (null, без зависания)"
                : "FAIL: закрытый порт: " + result2 + " за " + dt2 + " мс");

        boolean all = fromOurBuild && hasConnectTimeout && hasReadTimeout && timeoutWorked && refusedWorked;
        System.out.println(all ? "ALL PASS" : "FAILED");
        hole.close();
        System.exit(all ? 0 : 1);
    }
}
