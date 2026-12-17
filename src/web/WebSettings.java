package web;

import javasync2.ClassConstants;
import javasync2.LocalRegSettings;
import javasync2.OptionsSync;
import javasync2.utyl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Управление настройками клиента из web-интерфейса (Java 17).
 *
 * Опции программы хранятся на сервере Main в MySQL (таблицы
 * Program_Options_Service / Program_Options_Parameters). Клиент читает их
 * сервлетом /Main/LoadOptions и обновляет /Main/Programs (Command=
 * "UpdateOptions") — тот же путь, что использует утилита обновления из
 * RegPaths.info (utyl.UpdateOptions).
 *
 * WebSettings дергает те же методы utyl, поэтому сохранение из web-интерфейса
 * и обновление с сервера идут по одному протоколу Java-сериализации.
 *
 * @author dima
 */
public final class WebSettings {

    private WebSettings() {
    }

    /**
     * Текущие опции: серверные (ClassConstants), при недоступности —
     * локальная копия из RegSettings.json.
     */
    public static Map<String, String> current() {
        HashMap<String, Object> o = ClassConstants.get_Options();
        if (o == null) {
            o = LocalRegSettings.getOptions();
        }
        Map<String, String> m = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (o != null) {
            for (Map.Entry<String, Object> e : o.entrySet()) {
                m.put(String.valueOf(e.getKey()), e.getValue() == null ? "" : String.valueOf(e.getValue()));
            }
        }
        return m;
    }

    /**
     * Сохраняет изменённые опции на сервер (MySQL через /Main/Programs)
     * и обновляет локальный кэш. Возвращает отчёт.
     */
    public static SaveResult save(Map<String, String> newValues) {
        Map<String, String> cur = current();
        List<String> changed = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (var e : newValues.entrySet()) {
            String k = e.getKey();
            if (k == null || k.isBlank() || e.getValue() == null) {
                continue;
            }
            String old = cur.get(k);
            if (old != null && old.equals(e.getValue())) {
                continue;
            }
            changed.add(k + "=" + e.getValue());
        }
        if (changed.isEmpty()) {
            return new SaveResult(true, "Нет изменений", List.of(), List.of());
        }

        // Формируем список строк [{Parametr, Value}] — как CSV.readOptions
        ArrayList data = new ArrayList();
        for (var e : newValues.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank()) {
                continue;
            }
            HashMap row = new HashMap();
            row.put("Parametr", e.getKey());
            row.put("Value", e.getValue());
            data.add(row);
        }

        try {
            utyl u = new utyl();
            String id = ClassConstants.get_ID();
            if (id == null || id.isBlank()) {
                id = LocalRegSettings.getValue(LocalRegSettings.KEY_ID);
            }
            if (id == null || id.isBlank()) {
                return new SaveResult(false, "Неизвестен ID программы (клиент не зарегистрирован)",
                        List.of(), List.of());
            }
            boolean ok = u.UpdateOptions(id, data);
            if (ok) {
                // обновляем кэш серверных опций, чтобы страницы видели новые значения
                HashMap fresh = u.ForceLoadOptions(id);
                WebServer.STATUS.log("INFO", "Настройки сохранены на сервер (" + changed.size() + " полей): "
                        + String.join(", ", changed));
                return new SaveResult(true, "Сохранено на сервер (" + changed.size() + " полей)",
                        changed, skipped);
            }
            WebServer.STATUS.log("ERROR", "Ошибка сохранения настроек на сервер: UpdateOptions вернул False");
            return new SaveResult(false, "Сервер отклонил обновление (UpdateOptions = False)", List.of(), List.of());
        } catch (Exception ex) {
            WebServer.STATUS.log("ERROR", "Ошибка сохранения настроек: " + ex);
            return new SaveResult(false, "Ошибка: " + ex, List.of(), List.of());
        }
    }

    /** Результат сохранения. */
    public record SaveResult(boolean ok, String message, List<String> changed, List<String> skipped) {
    }

    /** Сервер синхронизации: выбранный и полный список. */
    public static Map<String, Object> serverInfo() {
        Map<String, Object> m = new HashMap<>();
        var active = OptionsSync.getServer();
        if (active == null) {
            active = OptionsSync.getLocalServer();
        }
        if (active != null) {
            m.put("ip", String.valueOf(active.get("IP")));
            m.put("port", String.valueOf(active.get("Port")));
            m.put("online", String.valueOf(active.get("Online")));
            m.put("access_time", String.valueOf(active.get("AccessTime") == null ? "—" : active.get("AccessTime")));
        } else {
            m.put("ip", "—");
            m.put("port", "—");
        }
        List<Map<String, String>> list = new ArrayList<>();
        var servers = OptionsSync.getServerList();
        if (servers != null) {
            for (Object row : servers) {
                if (!(row instanceof HashMap sr)) {
                    continue;
                }
                Map<String, String> s = new HashMap<>();
                s.put("ip", String.valueOf(sr.get("IP")));
                s.put("port", String.valueOf(sr.get("Port")));
                s.put("online", String.valueOf(sr.get("Online")));
                s.put("active", String.valueOf(sr.get("Active")));
                s.put("access_time", String.valueOf(sr.get("AccessTime") == null ? "—" : sr.get("AccessTime")));
                list.add(s);
            }
        }
        m.put("list", list);
        return m;
    }
}
