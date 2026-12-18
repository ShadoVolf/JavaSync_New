/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.HashMap;

/**
 * Локальные настройки выбора сервера приложений (файл ServerSettings.json).
 *
 * Режимы (ServerSelect):
 *   auto   — автоматический выбор (по умолчанию, как в утилите соединения:
 *            первый сервер из Sync.config -> список активных -> самый быстрый);
 *   local  — локальный (тестовый) сервер: запись с ID == 1 в списке серверов;
 *   manual — сервер, выбранный вручную из доступных (ManualIP/ManualPort).
 *
 * Файл хранится рядом с Sync.config в каталоге программы и НЕ пишется в БД:
 * режим относится к конкретной установке клиента. Если сервер выбранного
 * режима недоступен, ServerSelect переходит на автоматический выбор, не
 * меняя настройку (см. ServerSelect).
 *
 * Только стандартная библиотека (без внешних JSON библиотек), Java 1.6.
 *
 * @author dima
 */
public class ServerSettings {

    /** Имя файла локальных настроек выбора сервера */
    public static final String FILE_NAME = "ServerSettings.json";

    /** Автоматический выбор (по умолчанию) */
    public static final String MODE_AUTO = "auto";
    /** Локальный (тестовый) сервер: запись с ID == 1 в списке серверов */
    public static final String MODE_LOCAL = "local";
    /** Сервер, выбранный вручную из доступных */
    public static final String MODE_MANUAL = "manual";

    public static final String KEY_MODE = "Mode";
    public static final String KEY_MANUAL_ID = "ManualID";
    public static final String KEY_MANUAL_IP = "ManualIP";
    public static final String KEY_MANUAL_PORT = "ManualPort";
    public static final String KEY_DATE = "Date";

    /** Кэш прочитанного файла (сбрасывается при save) */
    private static HashMap Cache = null;

    private ServerSettings() {
    }

    /**
     * @return файл локальных настроек
     */
    public static File getFile() {
        return new File(FILE_NAME);
    }

    /**
     * @return true если файл локальных настроек существует
     */
    public static boolean exists() {
        return getFile().exists();
    }

    /**
     * Текущий режим выбора сервера. По умолчанию (файла нет или повреждён)
     * — автоматический выбор MODE_AUTO.
     */
    public static String getMode() {
        String mode = getValue(KEY_MODE);
        if (MODE_LOCAL.equals(mode) || MODE_MANUAL.equals(mode)) {
            return mode;
        }
        return MODE_AUTO;
    }

    /**
     * Сервер, выбранный вручную (режим manual), из локального файла.
     *
     * @return HashMap {ID, IP, Port, Online, Active, AccessTime} либо null,
     *         если ручной сервер не задан
     */
    public static HashMap getManualServer() {
        String ip = getValue(KEY_MANUAL_IP);
        String port = getValue(KEY_MANUAL_PORT);
        if (ip == null || ip.trim().length() == 0 || port == null || port.trim().length() == 0) {
            return null;
        }
        String id = getValue(KEY_MANUAL_ID);
        HashMap server = new HashMap();
        server.put("ID", id == null ? "" : id.trim());
        server.put("IP", ip.trim());
        server.put("Port", port.trim());
        server.put("Online", "1");
        server.put("Active", "1");
        server.put("AccessTime", "0");
        return server;
    }

    /**
     * Сохраняет режим и (для режима manual) выбранный сервер в локальный
     * JSON файл.
     *
     * @param mode режим (auto / local / manual)
     * @param manualId ID выбранного сервера (для manual, может быть null)
     * @param manualIP IP выбранного сервера (для manual)
     * @param manualPort порт выбранного сервера (для manual)
     * @return true если файл успешно записан
     */
    public static boolean save(String mode, String manualId, String manualIP, String manualPort) {
        if (!MODE_LOCAL.equals(mode) && !MODE_MANUAL.equals(mode)) {
            mode = MODE_AUTO; // неизвестное значение — автоматический выбор
        }
        boolean result = false;
        Cache = null;
        BufferedWriter writer = null;
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n");
            sb.append("  \"").append(KEY_MODE).append("\": \"").append(escape(mode)).append("\",\n");
            sb.append("  \"").append(KEY_MANUAL_ID).append("\": \"").append(escape(nullSafe(manualId))).append("\",\n");
            sb.append("  \"").append(KEY_MANUAL_IP).append("\": \"").append(escape(nullSafe(manualIP))).append("\",\n");
            sb.append("  \"").append(KEY_MANUAL_PORT).append("\": \"").append(escape(nullSafe(manualPort))).append("\",\n");
            sb.append("  \"").append(KEY_DATE).append("\": \"").append(escape(utyl.getDateTimeSortableString())).append("\"\n");
            sb.append("}\n");

            writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(getFile()), "UTF-8"));
            writer.write(sb.toString());
            writer.flush();
            result = true;
        } catch (Exception ex) {
            System.err.println("[ServerSettings] Ошибка сохранения " + FILE_NAME + ": " + ex.getMessage());
        } finally {
            if (writer != null) {
                try {
                    writer.close();
                } catch (Exception ignore) {
                }
            }
        }
        return result;
    }

    /**
     * Возвращает значение из локального файла настроек
     *
     * @param key имя поля (Mode, ManualID, ManualIP, ManualPort, Date)
     * @return значение строки либо null
     */
    public static String getValue(String key) {
        Object value = load().get(key);
        if (value == null) {
            return null;
        }
        return value.toString();
    }

    /**
     * Читает и разбирает локальный JSON файл (с кэшированием)
     *
     * @return HashMap с полями файла; пустой HashMap если файла нет или он повреждён
     */
    private static HashMap load() {
        if (Cache != null) {
            return Cache;
        }
        HashMap data = new HashMap();
        File f = getFile();
        if (f.exists()) {
            BufferedReader reader = null;
            try {
                reader = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
                data = parseObject(sb.toString());
            } catch (Exception ex) {
                System.err.println("[ServerSettings] Ошибка чтения " + FILE_NAME + ": " + ex.getMessage());
                data = new HashMap();
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (Exception ignore) {
                    }
                }
            }
        }
        Cache = data;
        return data;
    }

    /**
     * Разбирает плоский JSON объект со строковыми значениями
     *
     * @param json текст JSON
     * @return HashMap разобранных значений
     */
    private static HashMap parseObject(String json) {
        HashMap result = new HashMap();
        int n = json.length();
        int i = 0;
        while (i < n && json.charAt(i) != '{') {
            i++;
        }
        if (i >= n) {
            return result;
        }
        i++;
        while (i < n) {
            char c = json.charAt(i);
            if (c == '}') {
                break;
            }
            if (c != '"') {
                i++;
                continue;
            }
            Object[] key = readString(json, i);
            if (key == null) {
                break;
            }
            String sKey = (String) key[0];
            i = ((Integer) key[1]).intValue();
            while (i < n && json.charAt(i) != ':') {
                i++;
            }
            i++;
            while (i < n && Character.isWhitespace(json.charAt(i))) {
                i++;
            }
            if (i < n && json.charAt(i) == '"') {
                Object[] val = readString(json, i);
                if (val == null) {
                    break;
                }
                result.put(sKey, val[0]);
                i = ((Integer) val[1]).intValue();
            } else {
                i++;
            }
        }
        return result;
    }

    /**
     * Читает JSON строку начиная с позиции открывающей кавычки
     *
     * @param json текст JSON
     * @param start позиция открывающей кавычки
     * @return {значение, индекс после закрывающей кавычки} либо null
     */
    private static Object[] readString(String json, int start) {
        StringBuilder buf = new StringBuilder();
        int i = start + 1;
        int n = json.length();
        boolean closed = false;
        while (i < n) {
            char c = json.charAt(i);
            if (c == '\\') {
                if (i + 1 < n) {
                    char e = json.charAt(i + 1);
                    if (e == '"') {
                        buf.append('"');
                    } else if (e == '\\') {
                        buf.append('\\');
                    } else if (e == 'n') {
                        buf.append('\n');
                    } else if (e == 'r') {
                        buf.append('\r');
                    } else if (e == 't') {
                        buf.append('\t');
                    } else {
                        buf.append(e);
                    }
                    i += 2;
                } else {
                    i++;
                }
            } else if (c == '"') {
                closed = true;
                i++;
                break;
            } else {
                buf.append(c);
                i++;
            }
        }
        if (!closed) {
            return null;
        }
        return new Object[]{buf.toString(), Integer.valueOf(i)};
    }

    /** Экранирует строку для записи в JSON */
    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                sb.append("\\\"");
            } else if (c == '\\') {
                sb.append("\\\\");
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s.trim();
    }
}
