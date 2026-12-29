package web;

/**
 * Консольный лог web-модуля в стиле основного приложения javasync2.
 *
 * Основное приложение печатает ход работы прямо в консоль (System.out.println,
 * с ANSI-цветами на современных ОС и без цветов на XP). Пока web-интерфейса
 * не было, весь ход работы было видно в консоли; события web-модуля при этом
 * попадали только в журнал страницы «Журнал». WebLog возвращает консольный лог:
 *   * всё, что пишется в журнал web-интерфейса (WebStatus.log), дублируется
 *     в консоль строкой вида  «12:34:56 [INFO] сообщение»;
 *   * подробная диагностика (запрос входа, шаги проверки логина/пароля,
 *     обращения к БД) печатается через WebLog.detail — строки «12:34:56 [WEB] …».
 *
 * Подробный лог включён по умолчанию; отключается ключом WebLogVerbose:0
 * в Sync.config (обычная строка журнала печатается всегда).
 *
 * @author dima
 */
public class WebLog {

    /** Подробный лог включён (ключ WebLogVerbose в Sync.config, по умолчанию 1). */
    private static volatile boolean verbose = true;

    private WebLog() {
    }

    /** Включает/выключает подробный лог (вызывается из WebServer.start). */
    public static void setVerbose(boolean v) {
        verbose = v;
    }

    /** Включён ли подробный лог. */
    public static boolean isVerbose() {
        return verbose;
    }

    /**
     * Обычная строка консольного лога (дубликат события журнала web-интерфейса).
     * Печатается всегда, независимо от WebLogVerbose — как лог основного
     * приложения javasync2.
     */
    public static synchronized void line(String level, String message) {
        System.out.println(color(level) + stamp() + " [" + level + "] " + message + reset());
    }

    /** Подробная диагностическая строка «12:34:56 [WEB] …» (при verbose). */
    public static synchronized void detail(String message) {
        if (verbose) {
            System.out.println(stamp() + " [WEB] " + message);
        }
    }

    /** Подробная диагностическая строка с уровнем (INFO/SERVER/ERROR). */
    public static synchronized void detail(String level, String message) {
        if (verbose) {
            System.out.println(color(level) + stamp() + " [" + level + "] " + message + reset());
        }
    }

    /** Метка времени «ЧЧ:мм:сс» — как в журнале web-интерфейса. */
    private static String stamp() {
        return new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date());
    }

    /** Цвет уровня: ERROR — красный, SERVER — циан, INFO — зелёный (не на XP). */
    private static String color(String level) {
        if (javasync2.utyl.isXP()) {
            return "";
        }
        if ("ERROR".equals(level)) {
            return "\u001B[31m";
        }
        if ("SERVER".equals(level)) {
            return "\u001B[36m";
        }
        if ("INFO".equals(level)) {
            return "\u001B[32m";
        }
        return "";
    }

    private static String reset() {
        return javasync2.utyl.isXP() ? "" : "\u001B[0m";
    }

    /**
     * Экранирует в строке всё, кроме ASCII 32..126, в виде «обратный слеш + uXXXX»: в консоли
     * видно кириллицу по кодам, неразрывные пробелы (\u00A0) и возможные
     * артефакты кодировки логина «Прокофьев Д.В.».
     */
    public static String dump(String s) {
        if (s == null) {
            return "null";
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n') {
                b.append("\\n");
            } else if (c == '\r') {
                b.append("\\r");
            } else if (c == '\t') {
                b.append("\\t");
            } else if (c < 32 || c > 126) {
                b.append("\\u").append(hex4(c));
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static String hex4(char c) {
        String h = Integer.toHexString(c).toUpperCase();
        while (h.length() < 4) {
            h = "0" + h;
        }
        return h;
    }
}
