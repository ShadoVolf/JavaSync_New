/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;

/**
 * Выбор сервера приложений по режиму из ServerSettings.json (Java 1.6).
 *
 *   auto (по умолчанию) — автоматический выбор, как в утилите соединения
 *        (Connection.TestServers): первый сервер из Sync.config ->
 *        соединение и запрос списка активных серверов -> активным становится
 *        сервер с наименьшим временем доступа. Тот же сервер используется
 *        web-авторизацией: сервер синхронизации и сервер авторизации — один
 *        и тот же сервер;
 *   local — локальный (тестовый) сервер: запись с ID == 1 в списке серверов;
 *   manual — сервер, выбранный вручную из доступных (ManualIP/ManualPort).
 *
 * Если сервер выбранного режима (local/manual) недоступен, работает
 * автоматический выбор: сам режим в ServerSettings.json при этом НЕ меняется,
 * чтобы после восстановления сервера вернуться к выбранному режиму.
 * Причина последнего фолбэка видна в web (ServerSelect.lastNote()).
 *
 * Серверы приложений и сервер авторизации получают один и тот же выбранный
 * сервер: выбранный сервер устанавливается активным
 * (OptionsSync.setServer), поэтому весь существующий код (utyl,
 * SyncController, WebAuth) продолжает читать OptionsSync.getServer().
 *
 * @author dima
 */
public class ServerSelect {

    /** Кэш-время проверки доступности сервера, мс */
    private static final long ALIVE_CACHE_MS = 30000L;

    /** Сервер, который проверяли последним (для кэша доступности) */
    private static HashMap lastChecked = null;
    private static long lastCheckMs = 0;
    private static boolean lastAlive = false;
    /** Причина последнего перехода на автоматический выбор (для web) */
    private static volatile String lastNote = "";

    private ServerSelect() {
    }

    /**
     * Выбирает сервер приложений по режиму из ServerSettings.json и делает
     * его активным (OptionsSync.setServer). Вызывается при старте
     * (JavaSync2.main), при запуске/перезапуске циклов синхронизации
     * (SyncController) и при смене режима из web-интерфейса.
     *
     * @return выбранный сервер HashMap {IP, Port, ...} либо null, если
     *         доступных серверов нет (все не ответили)
     */
    public static synchronized HashMap apply() {
        lastNote = "";
        String mode = ServerSettings.getMode();
        if (ServerSettings.MODE_LOCAL.equals(mode)) {
            HashMap srv = OptionsSync.getLocalServer();
            if (srv != null && alive(srv)) {
                // собственная проверка клиента прошла — фиксируем результат в
                // строке списка: она могла быть получена от другого сервера
                // с Online=0 в его БД (web показывал бы «Офлайн» без причины)
                srv.put("Online", Boolean.TRUE);
                OptionsSync.setServer(srv);
                return srv;
            }
            if (srv != null) {
                srv.put("Online", Boolean.FALSE); // проверка не прошла — честно отражаем в списке
            }
            lastNote = "Локальный (тестовый) сервер недоступен — работает автоматический выбор";
            OptionsSync.setServer(null); // авто-выбор должен выбрать заново
        } else if (ServerSettings.MODE_MANUAL.equals(mode)) {
            HashMap srv = ServerSettings.getManualServer();
            if (srv != null && alive(srv)) {
                srv.put("Online", Boolean.TRUE); // как в режиме «Локальный»
                OptionsSync.setServer(srv);
                return srv;
            }
            if (srv != null) {
                srv.put("Online", Boolean.FALSE);
            }
            lastNote = "Выбранный вручную сервер (" + manualTitle() + ") недоступен —"
                    + " работает автоматический выбор";
            OptionsSync.setServer(null); // авто-выбор должен выбрать заново
        }
        return autoServer();
    }

    /**
     * Автоматический выбор: активный сервер (выбран ранее), при его
     * отсутствии — Connection.TestServers по Sync.config (первый сервер ->
     * список активных -> второй сервер).
     *
     * @return сервер либо null
     */
    private static HashMap autoServer() {
        HashMap srv = OptionsSync.getServer();
        if (srv == null || srv.get("IP") == null) {
            resolveActive();
            srv = OptionsSync.getServer();
        }
        return srv;
    }

    /**
     * Connection.TestServers(config) с защитой: утилита читает ключи
     * Application_Server_* без проверок, поэтому подставляем резервный
     * сервер равным первому, если он не задан, и не даём исключению
     * остановить программу.
     */
    private static void resolveActive() {
        LinkedHashMap conf = OptionsSync.getConfig();
        if (conf == null || conf.get("Application_Server_Main") == null
                || conf.get("Application_Server_Main_Port") == null) {
            return; // серверы приложений в конфиге не описаны
        }
        try {
            LinkedHashMap safe = new LinkedHashMap(conf);
            if (safe.get("Application_Server_Reserv") == null) {
                safe.put("Application_Server_Reserv", safe.get("Application_Server_Main"));
                safe.put("Application_Server_Reserv_Port", safe.get("Application_Server_Main_Port"));
            }
            if (safe.get("Application_Server_Reserv_Port") == null) {
                safe.put("Application_Server_Reserv_Port", safe.get("Application_Server_Main_Port"));
            }
            Connection.TestServers(safe);
        } catch (Throwable ex) {
            System.err.println("[ServerSelect] Application server check failed: " + ex);
        }
    }

    /**
     * Доступен ли сервер (вызов /Main/TestServer, как в утилите соединения).
     * Результат кэшируется на ALIVE_CACHE_MS, чтобы не ходить по сети при
     * каждом запуске циклов.
     *
     * @param server HashMap с IP и Port
     * @return true если сервер отвечает
     */
    static boolean alive(HashMap server) {
        if (server == null || server.get("IP") == null || server.get("Port") == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastCheckMs < ALIVE_CACHE_MS && lastChecked != null && same(lastChecked, server)) {
            return lastAlive;
        }
        boolean ok = false;
        try {
            ok = Servers.Apps.Operations.testServer(server);
        } catch (Throwable ex) {
            ok = false;
        }
        lastChecked = server;
        lastCheckMs = now;
        lastAlive = ok;
        return ok;
    }

    /** Сбрасывает кэш доступности (после смены режима из web). */
    public static synchronized void resetCache() {
        lastChecked = null;
        lastCheckMs = 0;
        lastAlive = false;
    }

    /**
     * Причина последнего перехода на автоматический выбор (пустая строка —
     * режим работает штатно). Показывается на странице «Сервер».
     */
    public static String lastNote() {
        return lastNote == null ? "" : lastNote;
    }

    /** Человекочитаемое имя режима для web и журнала. */
    public static String modeTitle() {
        String mode = ServerSettings.getMode();
        if (ServerSettings.MODE_LOCAL.equals(mode)) {
            return "Локальный (тестовый) сервер";
        }
        if (ServerSettings.MODE_MANUAL.equals(mode)) {
            return "Ручной выбор (" + manualTitle() + ")";
        }
        return "Автоматический выбор";
    }

    /**
     * modeTitle на английском — для консольного лога (страница «Сервер»
     * и журнал web показывают modeTitle на русском).
     */
    public static String modeTitleEn() {
        String mode = ServerSettings.getMode();
        if (ServerSettings.MODE_LOCAL.equals(mode)) {
            return "Local (test) server";
        }
        if (ServerSettings.MODE_MANUAL.equals(mode)) {
            return "Manual selection (" + manualTitle() + ")";
        }
        return "Automatic selection";
    }

    /** Ручной сервер из настроек в виде IP:Port ("—" если не задан). */
    public static String manualTitle() {
        HashMap srv = ServerSettings.getManualServer();
        if (srv == null) {
            return "не задан";
        }
        return String.valueOf(srv.get("IP")) + ":" + String.valueOf(srv.get("Port"));
    }

    private static boolean same(HashMap a, HashMap b) {
        return String.valueOf(a.get("IP")).equals(String.valueOf(b.get("IP")))
                && String.valueOf(a.get("Port")).equals(String.valueOf(b.get("Port")));
    }

    /**
     * Ищет сервер в списке доступных по IP:Port (для валидации ручного выбора
     * из web: выбирать можно только из доступных серверов).
     *
     * @param ip IP сервера
     * @param port порт сервера
     * @return найденный сервер либо null
     */
    public static HashMap findInList(String ip, String port) {
        ArrayList list = OptionsSync.getServerList();
        if (list == null || ip == null || port == null) {
            return null;
        }
        for (int i = 0; i < list.size(); i++) {
            Object row = list.get(i);
            if (!(row instanceof HashMap)) {
                continue;
            }
            HashMap srv = (HashMap) row;
            if (ip.equals(String.valueOf(srv.get("IP")))
                    && port.equals(String.valueOf(srv.get("Port")))) {
                return srv;
            }
        }
        return null;
    }
}
