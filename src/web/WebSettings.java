package web;

import javasync2.ClassConstants;
import javasync2.LocalRegSettings;
import javasync2.OptionsSync;
import javasync2.utyl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Управление настройками клиента из web-интерфейса (Java 6).
 *
 * Опции программы хранятся на сервере Main в MySQL (таблицы
 * Program_Options_Service / Program_Options_Parameters). Клиент читает их
 * сервлетом /Main/LoadOptions и обновляет /Main/Programs (Command=
 * "UpdateOptions") — тот же путь, что обновление из RegPaths.info
 * (utyl.UpdateOptions). WebSettings использует те же методы utyl.
 *
 * @author dima
 */
public class WebSettings {

    private WebSettings() {
    }

    /** Результат сохранения настроек. */
    public static class SaveResult {

        public final boolean ok;
        public final String message;

        public SaveResult(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    /** Текущие опции: серверные, при недоступности — локальные из JSON. */
    public static Map current() {
        HashMap o = ClassConstants.get_Options();
        if (o == null) {
            o = LocalRegSettings.getOptions();
        }
        Map m = new TreeMap(String.CASE_INSENSITIVE_ORDER);
        if (o != null) {
            for (Iterator it = o.entrySet().iterator(); it.hasNext();) {
                Map.Entry e = (Map.Entry) it.next();
                m.put(String.valueOf(e.getKey()),
                        e.getValue() == null ? "" : String.valueOf(e.getValue()));
            }
        }
        return m;
    }

    /**
     * Сохраняет опции на сервер (MySQL через /Main/Programs) и обновляет
     * локальный кэш (ForceLoadOptions).
     */
    public static SaveResult save(Map newValues) {
        Map cur = current();
        int changed = 0;
        ArrayList data = new ArrayList();
        for (Iterator it = newValues.entrySet().iterator(); it.hasNext();) {
            Map.Entry e = (Map.Entry) it.next();
            String k = String.valueOf(e.getKey());
            if (k.length() == 0 || e.getValue() == null) {
                continue;
            }
            String v = String.valueOf(e.getValue());
            if (!cur.containsKey(k) || !String.valueOf(cur.get(k)).equals(v)) {
                changed++;
            }
            HashMap row = new HashMap();
            row.put("Parametr", k);
            row.put("Value", v);
            data.add(row);
        }
        if (changed == 0) {
            return new SaveResult(true, "Нет изменений");
        }
        try {
            utyl u = new utyl();
            String id = ClassConstants.get_ID();
            if (id == null || id.length() == 0) {
                id = LocalRegSettings.getValue(LocalRegSettings.KEY_ID);
            }
            if (id == null || id.length() == 0) {
                return new SaveResult(false, "Неизвестен ID программы (клиент не зарегистрирован)");
            }
            boolean ok = u.UpdateOptions(id, data);
            if (ok) {
                u.ForceLoadOptions(id); // обновляем кэш, чтобы страницы видели новые значения
                WebServer.STATUS.log("INFO", "Настройки сохранены на сервер (" + changed + " полей)",
                        "Settings saved to server (" + changed + " fields)");
                return new SaveResult(true, "Сохранено на сервер (" + changed + " полей)");
            }
            WebServer.STATUS.log("ERROR", "Ошибка сохранения настроек: сервер вернул False",
                    "Settings save error: server returned False");
            return new SaveResult(false, "Сервер отклонил обновление (UpdateOptions = False)");
        } catch (Exception ex) {
            WebServer.STATUS.log("ERROR", "Ошибка сохранения настроек: " + ex,
                    "Settings save error: " + ex);
            return new SaveResult(false, "Ошибка: " + ex);
        }
    }

    /**
     * Сервер синхронизации: режим выбора (ServerSettings.json), выбранный
     * сервер, ручной сервер и полный список доступных.
     */
    public static Map serverInfo() {
        Map m = new HashMap();
        m.put("mode", javasync2.ServerSettings.getMode());
        m.put("mode_title", javasync2.ServerSelect.modeTitle());
        m.put("mode_note", javasync2.ServerSelect.lastNote());
        HashMap manual = javasync2.ServerSettings.getManualServer();
        String manualKey = manual == null ? ""
                : String.valueOf(manual.get("IP")) + ":" + String.valueOf(manual.get("Port"));
        m.put("manual", manualKey);

        HashMap active = OptionsSync.getServer();
        if (active != null) {
            m.put("ip", String.valueOf(active.get("IP")));
            m.put("port", String.valueOf(active.get("Port")));
            Object at = active.get("AccessTime");
            m.put("access_time", at == null ? "—" : String.valueOf(at));
        } else {
            m.put("ip", "—");
            m.put("port", "—");
            m.put("access_time", "—");
        }
        List list = new ArrayList();
        ArrayList servers = OptionsSync.getServerList();
        if (servers != null) {
            for (Iterator it = servers.iterator(); it.hasNext();) {
                Object row = it.next();
                if (!(row instanceof HashMap)) {
                    continue;
                }
                HashMap sr = (HashMap) row;
                Map s = new HashMap();
                s.put("ip", String.valueOf(sr.get("IP")));
                s.put("port", String.valueOf(sr.get("Port")));
                s.put("online", String.valueOf(sr.get("Online")));
                s.put("active", String.valueOf(sr.get("Active")));
                Object at = sr.get("AccessTime");
                s.put("access_time", at == null ? "—" : String.valueOf(at));
                // отмечаем тестовый (ID=1) и выбранный вручную серверы
                Object id = sr.get("ID");
                s.put("test", id != null && "1".equals(String.valueOf(id)) ? "1" : "0");
                String key = String.valueOf(sr.get("IP")) + ":" + String.valueOf(sr.get("Port"));
                s.put("manual", key.equals(manualKey) ? "1" : "0");
                // реально используемый сервер (OptionsSync.getServer()) — не
                // путать с флагом Active из БД, который у всех строк может
                // быть "1" и не означает выбор клиента
                String activeKey = active == null ? "" :
                        String.valueOf(active.get("IP")) + ":" + String.valueOf(active.get("Port"));
                s.put("chosen", key.equals(activeKey) ? "1" : "0");
                list.add(s);
            }
        }
        m.put("list", list);
        return m;
    }
}
