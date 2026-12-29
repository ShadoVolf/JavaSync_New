package web;

import java.util.LinkedHashMap;

/**
 * Мини-обёртка для ручного запуска web-сервера без клиента (для отладки/теста).
 *
 * Сначала читает Sync.config из текущего каталога — как основной клиент
 * (ConfigUtils.ReadConfig.Read("Sync", "")). Без этого ключи WebAuth*
 * (сервер приложений) и WebLocalLogin/WebLocalPassword (локальный вход),
 * Serial# и остальные настройки не попадают в программу: проверка идёт
 * только по встроенным admin/admin и operator/operator, а вход под
 * реальными логинами (например «Прокофьев Д.В.») — через сервер
 * приложений — не настроен и отклоняется с честной причиной.
 *
 * Поверх файла накладываются только dev-настройки: WebEnabled=1 и
 * порт 18080, если в файле не задан WebPort. Serial# и Equipment
 * подставляются в STATUS (серийный номер в заголовке входа и на
 * «Обзоре»). Сам файл не пересоздаётся и не изменяется; если конфига
 * нет, dev-режим работает по-прежнему со встроенными настройками.
 *
 * @author dima
 */
public class WebDevMain {

    public static void main(String[] args) throws Exception {
        //До любого AWT-вызова (см. javasync2.JavaSync2.main)
        javasync2.W2200ScreenAnalyzer.prepareAwt();
        LinkedHashMap conf = new LinkedHashMap();
        String path = ConfigUtils.WriteConfig.GetFullPath("Sync", "");
        try {
            LinkedHashMap file = ConfigUtils.ReadConfig.Read("Sync", "");
            conf.putAll(file);
            System.out.println("[WebDevMain] Sync.config loaded: " + path
                    + " (keys: " + file.size() + ")");
        } catch (Exception ex) {
            System.out.println("[WebDevMain] Sync.config not read (" + ex
                    + ") - only built-in dev-mode settings are active");
        }
        conf.put(WebServer.PARAM_ENABLED, "1");
        Object port = conf.get(WebServer.PARAM_PORT);
        if (port == null || String.valueOf(port).trim().length() == 0
                || !String.valueOf(port).trim().matches("[0-9]+")) {
            conf.put(WebServer.PARAM_PORT, "18080");
        }
        javasync2.OptionsSync.setConfig(conf);

        Object serial = conf.get("Serial#");
        if (serial != null && String.valueOf(serial).trim().length() > 0
                && String.valueOf(serial).indexOf("###") < 0) {
            WebServer.STATUS.serial = String.valueOf(serial).trim();
        }
        WebServer.STATUS.id = "TEST-ID";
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

        //Автостарт синхронизации: как в JavaSync2.main — при запуске
        //dev-сервера циклы должны стартовать сами, без ручного запуска
        //из web. Раньше здесь запускался только web-сервер и статус
        //синхронизации оставался «Остановлено» до перезапуска со страницы.
        String syncResult;
        try {
            syncResult = javasync2.SyncController.start();
        } catch (Throwable ex) {
            syncResult = "Ошибка автостарта: " + ex;
            System.err.println("[WebDevMain] " + syncResult);
        }
        //сторож автостарта: если сервер/ID/опции были недоступны при
        //запуске — сам доинициализирует и запустит циклы (проверка раз в 30 с)
        javasync2.SyncController.startAutoWatchdog();
        //реальный ID программы (если получен) — вместо TEST-ID
        String realId = javasync2.ClassConstants.get_ID();
        if (realId != null && realId.trim().length() > 0) {
            WebServer.STATUS.id = realId.trim();
        }
        WebServer.STATUS.log("INFO", "Автостарт синхронизации (dev): " + syncResult,
                "Sync autostart (dev): " + javasync2.SyncController.lastResultEn());

        System.out.println("server running, press Ctrl+C to stop");
        Object lock = new Object();
        synchronized (lock) {
            while (true) {
                lock.wait();
            }
        }
    }
}
