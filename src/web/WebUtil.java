package web;

import java.util.Map;

/**
 * Утилиты web-интерфейса (Java 17).
 *
 * @author dima
 */
public final class WebUtil {

    private WebUtil() {
    }

    /** HTML-экранирование. */
    public static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Человеческий размер файла. */
    public static String fmtBytes(long v) {
        if (v >= 1024L * 1024L * 1024L) {
            return String.format("%.2f GB", v / 1073741824.0);
        }
        if (v >= 1024L * 1024L) {
            return String.format("%.2f MB", v / 1048576.0);
        }
        if (v >= 1024L) {
            return String.format("%.1f KB", v / 1024.0);
        }
        return v + " B";
    }

    public static String fmtDateTime(long ms) {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(ms));
    }

    public static String uptime(long sec) {
        long d = sec / 86400, h = (sec % 86400) / 3600, m = (sec % 3600) / 60;
        return "%d д %d ч %d мин".formatted(d, h, m);
    }

    public static String appVersion() {
        var p = WebServer.class.getPackage();
        var v = p == null ? null : p.getImplementationVersion();
        return v == null ? "dev" : v;
    }

    /** Мини-JSON: экранированные строковые значения. */
    public static String json(Map<String, Object> m) {
        StringBuilder b = new StringBuilder("{");
        boolean first = true;
        for (var e : m.entrySet()) {
            if (!first) {
                b.append(',');
            }
            first = false;
            b.append("\"").append(e.getKey()).append("\":\"")
                    .append(jsonEsc(String.valueOf(e.getValue()))).append("\"");
        }
        return b.append('}').toString();
    }

    public static String jsonEsc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}
