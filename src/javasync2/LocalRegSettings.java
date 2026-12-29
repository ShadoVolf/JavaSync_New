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
import java.util.Iterator;
import java.util.Map;

/**
 * Локальное хранение настроек регистрации в JSON файле (RegSettings.json).
 *
 * Файл создается после успешной регистрации на сервере и обновляется при каждой
 * удачной загрузке опций. Если сеть недоступна и сервер не смог подтвердить
 * регистрацию (getProgramID вернул null), программа восстанавливает ID и опции
 * из этого файла и НЕ выполняет повторную регистрацию с настройками по
 * умолчанию.
 *
 * Используется только стандартная библиотека (без внешних JSON библиотек).
 * Формат файла - плоский JSON объект, значения - строки либо вложенный объект
 * опций (Options).
 *
 * @author dima
 */
public class LocalRegSettings {

    /** Имя файла локальных настроек регистрации */
    public static final String FILE_NAME = "RegSettings.json";

    public static final String KEY_ID = "ID";
    public static final String KEY_SERIAL = "Serial";
    public static final String KEY_IP = "IP";
    public static final String KEY_TYPE = "Type";
    public static final String KEY_DATE = "Date";
    public static final String KEY_OPTIONS = "Options";

    /** Кэш прочитанного файла (файл маленький, читается один раз) */
    private static HashMap Cache = null;

    private LocalRegSettings() {
    }

    /**
     * Сбрасывает кэш прочитанного файла: следующий getValue/getOptions
     * перечитает файл с диска. Нужен тестам, заменяющим файл несколько
     * раз за один запуск JVM (сценарии «локальные настройки есть/нет»).
     */
    public static void resetCache() {
        Cache = null;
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
     * Сохраняет настройки регистрации в локальный JSON файл
     *
     * @param ID ID программы
     * @param Serial серийный номер установки
     * @param IP локальный IP адрес
     * @param Type тип программы
     * @param Options HashMap опций программы (может быть null)
     * @return true если файл успешно записан
     */
    public static boolean save(String ID, String Serial, String IP, String Type, HashMap Options) {
        boolean result = false;
        Cache = null;
        BufferedWriter writer = null;
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n");
            sb.append("  \"").append(KEY_ID).append("\": \"").append(escape(ID)).append("\",\n");
            sb.append("  \"").append(KEY_SERIAL).append("\": \"").append(escape(Serial)).append("\",\n");
            sb.append("  \"").append(KEY_IP).append("\": \"").append(escape(IP)).append("\",\n");
            sb.append("  \"").append(KEY_TYPE).append("\": \"").append(escape(Type)).append("\",\n");
            sb.append("  \"").append(KEY_DATE).append("\": \"").append(escape(utyl.getDateTimeSortableString())).append("\",\n");
            sb.append("  \"").append(KEY_OPTIONS).append("\": {");
            if (Options != null) {
                boolean first = true;
                Iterator it = Options.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry entry = (Map.Entry) it.next();
                    if (!first) {
                        sb.append(",");
                    }
                    first = false;
                    sb.append("\n    \"").append(escape(entry.getKey().toString())).append("\": \"")
                            .append(escape(entry.getValue() == null ? "" : entry.getValue().toString())).append("\"");
                }
                if (!first) {
                    sb.append("\n  ");
                }
            }
            sb.append("}\n");
            sb.append("}\n");

            writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(getFile()), "UTF-8"));
            writer.write(sb.toString());
            writer.flush();
            result = true;
        } catch (Exception ex) {
            System.err.println("[LocalRegSettings] Failed to save local settings " + FILE_NAME + ": " + ex.getMessage());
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
     * @param Key имя поля (ID, Serial, IP, Type, Date)
     * @return значение строки либо null
     */
    public static String getValue(String Key) {
        Object value = load().get(Key);
        if (value == null) {
            return null;
        }
        return value.toString();
    }

    /**
     * Возвращает опции программы из локального файла настроек
     *
     * @return HashMap опций либо null если опции не сохранены
     */
    public static HashMap getOptions() {
        Object value = load().get(KEY_OPTIONS);
        if (value instanceof HashMap) {
            return (HashMap) value;
        }
        return null;
    }

    /**
     * Читает и разбирает локальный JSON файл настроек (с кэшированием)
     *
     * @return HashMap с полями файла; пустой HashMap если файл отсутствует или поврежден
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
                System.err.println("[LocalRegSettings] Failed to read local settings " + FILE_NAME + ": " + ex.getMessage());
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
     * Разбирает плоский JSON объект: строковые значения и один уровень вложенных
     * объектов (Options)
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
            if (i < n && json.charAt(i) == '{') {
                // Вложенный объект (опции программы)
                HashMap nested = new HashMap();
                i++;
                while (i < n) {
                    char nc = json.charAt(i);
                    if (nc == '}') {
                        i++;
                        break;
                    }
                    if (nc != '"') {
                        i++;
                        continue;
                    }
                    Object[] nKey = readString(json, i);
                    if (nKey == null) {
                        break;
                    }
                    String sNKey = (String) nKey[0];
                    i = ((Integer) nKey[1]).intValue();
                    while (i < n && json.charAt(i) != ':') {
                        i++;
                    }
                    i++;
                    while (i < n && Character.isWhitespace(json.charAt(i))) {
                        i++;
                    }
                    if (i < n && json.charAt(i) == '"') {
                        Object[] nVal = readString(json, i);
                        if (nVal == null) {
                            break;
                        }
                        nested.put(sNKey, nVal[0]);
                        i = ((Integer) nVal[1]).intValue();
                    }
                }
                result.put(sKey, nested);
            } else if (i < n && json.charAt(i) == '"') {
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
     * @return массив из двух элементов {значение строки (разэкранированное),
     * индекс после закрывающей кавычки} либо null если строка некорректна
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
                    } else if (e == '/') {
                        buf.append('/');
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

    /**
     * Экранирует строку для записи в JSON
     */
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
}
