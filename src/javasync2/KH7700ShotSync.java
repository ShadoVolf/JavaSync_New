package javasync2;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;

/**
 * Отправка состояния и скриншота KH7700 на сервер (сервлет
 * UploadScreenShot — тот же, что для W2200).
 *
 * Вызывается из цикла ScreenShotSync: когда окна W2200 на экране не
 * найдены, экран проверяется на окно KH7700; если оно есть (у установки
 * KH7700 ТОЛЬКО ОДНА камера), этот класс собирает статус и аннотированный
 * скриншот и отправляет их на сервер:
 *   - статус: те же ключи, что у W2200 (ID/IP/Serial/Type/DateTime/
 *     ScreenW/ScreenH/Chambers/HasWarning/HasError) — строка камеры одна
 *     (Camera=1, Status=RUN при измерении/STOP в ожидании, температура
 *     камеры в Actual/ActualTemp как «текущая»), плюс ключи KH7700:
 *     Device=KH7700, State=ACTIVE|PASSIVE, DataFile — имя файла данных;
 *   - скриншот: FileName вида KH7700_<Serial>_<ГГГГММДД_ЧЧММСС>.png,
 *     Device=KH7700.
 *
 * Сообщение на экране KH7700 — диалог «Process end» (ЗАМЕР ЗАВЕРШЁН):
 * текст уходит в ключ Message строки камеры, а В ЧАТ (ErrorLog ->
 * ящик warning) — ОДИН РАЗ при появлении, до изменения текста (как
 * сообщения W2200): замер завершился — оператору важно знать.
 *
 * Данные последнего цикла хранятся в volatile static-полях — их читает
 * web-страница клиента «Состояние KH7700» (/kh7700), как у W2200
 * (javasync2.ScreenShotSync). PNG держится локально даже при
 * недоступности сервера.
 *
 * Java 1.6.
 */
public class KH7700ShotSync {

    // ===== Данные последнего цикла для web-страницы «Состояние KH7700» =====
    /** Состояние последнего цикла: ACTIVE/PASSIVE (пусто — циклов не было). */
    private static volatile String lastState = "";
    /** Текст последнего распознанного состояния по-русски. */
    private static volatile String lastStateRu = "";
    /** Температура камеры («-4.99 C»; пусто — не распознано). */
    private static volatile String lastTempText = "";
    /** Температура камеры числом (Double.NaN — не распознано). */
    private static volatile double lastTempValue = Double.NaN;
    /** Имя файла данных («211226-q»; пусто — не распознано). */
    private static volatile String lastDataFile = "";
    /** Последний аннотированный скриншот (PNG; null — ещё не снимали). */
    private static volatile byte[] lastShot = null;
    /** Момент последнего цикла анализа экрана (мс; 0 — циклов не было). */
    private static volatile long lastCycleMs = 0;
    /** Время последнего цикла строкой (dd.MM.yy HH:mm:ss). */
    private static volatile String lastCycleTime = "";
    /** Результат последней отправки статуса на сервер (для web-страницы). */
    private static volatile String lastSendNote = "";
    /** Результат последней отправки скриншота на сервер (для web-страницы). */
    private static volatile String lastShotNote = "";
    /** Текст последнего сообщения на экране (диалог «Process end»; пусто — нет). */
    private static volatile String lastMessage = "";
    /** Последний отправленный в чат текст сообщения (null — не отправляли; повтор не шлём до изменения). */
    private static volatile String lastMessageSent = null;
    /** Время последней успешной отправки статуса (мс; 0 — ещё не было). */
    private static volatile long lastStatusSentMs = 0;
    /** Время последней успешной отправки скриншота (мс; 0 — ещё не было). */
    private static volatile long lastShotSentMs = 0;

    private KH7700ShotSync() {
    }

    /**
     * Один цикл KH7700: отправка статуса и скриншота на сервер,
     * публикация данных для web-страницы, журнал.
     *
     * @param res    результат анализа экрана KH7700ScreenAnalyzer.analyze()
     * @param id     ID программы
     * @param server IP сервера приложений
     * @param port   порт сервера приложений
     * @param serial серийный номер установки (Sync.config Serial#)
     */
    public static void process(KH7700ScreenAnalyzer.ScreenResult res,
                               String id, String server, int port, String serial) {
        long now = System.currentTimeMillis();
        SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yy HH:mm:ss");
        String state = res.state();
        String stateRu = res.stateRu();

        // публикация состояния цикла для web-страницы (volatile-ссылкой)
        lastState = state;
        lastStateRu = res.stateRu();
        lastTempText = res.tempText == null ? "" : res.tempText;
        lastTempValue = res.tempValue;
        lastDataFile = res.dataFile == null ? "" : res.dataFile;
        lastMessage = res.message == null ? "" : res.message;
        lastCycleMs = now;
        lastCycleTime = fmt.format(new Date(now));

        // 1) статус установки на сервер (каждый цикл; строка камеры одна —
        //    у установки KH7700 только одна камера)
        HashMap row = new HashMap();
        row.put("Camera", "1");
        row.put("Status", res.running ? "RUN" : "STOP");
        row.put("Set", "");
        row.put("Actual", lastTempText);
        row.put("SetTemp", "");
        row.put("ActualTemp", Double.isNaN(res.tempValue) ? "" : String.valueOf(res.tempValue));
        row.put("State", state);
        row.put("DataFile", lastDataFile);
        row.put("Message", lastMessage);
        row.put("Alarm", "OK");
        row.put("DateTime", fmt.format(new Date(now)));

        ArrayList chambers = new ArrayList();
        chambers.add(row);

        HashMap status = new HashMap();
        status.put("ID", id);
        status.put("IP", utyl.getIPLocal());
        status.put("Serial", serial);
        status.put("Type", "Sync");
        status.put("DateTime", fmt.format(new Date(now)));
        status.put("ScreenW", String.valueOf(res.width));
        status.put("ScreenH", String.valueOf(res.height));
        status.put("Chambers", chambers);
        status.put("HasWarning", "0");
        status.put("HasError", "0");
        status.put("Device", "KH7700");
        if (sendMap(status, "UploadScreenShot", server, port)) {
            lastStatusSentMs = now;
            lastSendNote = "отправлено (" + stateRu + ")";
        } else {
            lastSendNote = "не удалось отправить";
        }

        // 2) скриншот на сервер (тот же сервлет, ключ ScreenShot)
        if (res.annotatedPng != null && res.annotatedPng.length > 0) {
            // локально сохраняем всегда: web-страница клиента показывает
            // последний скрин даже при недоступности сервера
            lastShot = res.annotatedPng;
            String safeSerial = serial == null ? "" : serial.replaceAll("[^0-9A-Za-z_-]", "");
            HashMap shot = new HashMap();
            shot.put("ID", id);
            shot.put("IP", utyl.getIPLocal());
            shot.put("Serial", serial);
            shot.put("DateTime", fmt.format(new Date(now)));
            // имя скриншота с серийным номером установки:
            // KH7700_76648_20261221_160530.png
            shot.put("FileName", "KH7700_" + (safeSerial.length() > 0 ? safeSerial + "_" : "")
                    + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date(now)) + ".png");
            shot.put("ScreenShot", res.annotatedPng);
            shot.put("Device", "KH7700");
            if (sendMap(shot, "UploadScreenShot", server, port)) {
                lastShotSentMs = now;
                lastShotNote = "отправлен (" + (res.annotatedPng.length / 1024) + " КБ)";
                web.WebServer.STATUS.log("INFO", "Скриншот KH7700 отправлен ("
                        + (res.annotatedPng.length / 1024) + " КБ, состояние " + stateRu + ")",
                        "KH7700 screenshot sent (" + (res.annotatedPng.length / 1024)
                        + " KB, state " + state + ")");
            } else {
                lastShotNote = "не удалось отправить";
                web.WebServer.STATUS.logThrottled("kh7700-shot-send-fail", "ERROR",
                        "Не удалось отправить скриншот KH7700 на сервер");
            }
        }

        // 3) сообщение на экране (диалог «Process end» — замер завершён)
        //    -> чат ОДИН РАЗ при появлении, до изменения текста
        if (lastMessage.length() > 0 && !lastMessage.equals(lastMessageSent)) {
            lastMessageSent = lastMessage;
            String msg = "Установка №" + (serial.length() > 0 ? serial : "?")
                    + " (warning): KH7700 — замер завершён: " + lastMessage
                    + ", " + fmt.format(new Date(now));
            try {
                new utyl().SendError(msg);
            } catch (Throwable ex) {
                System.err.println("[KH7700ShotSync] message send failed: " + ex);
            }
            web.WebServer.STATUS.log("WARN", "KH7700: замер завершён (" + lastMessage + ")",
                    "KH7700: measurement finished (" + lastMessage + ")");
        }

        // 4) локальный журнал кратко
        StringBuffer sb = new StringBuffer("KH7700: ").append(stateRu);
        if (res.running) {
            if (lastTempText.length() > 0) {
                sb.append(", температура камеры ").append(lastTempText);
            }
            if (lastDataFile.length() > 0) {
                sb.append(", файл данных ").append(lastDataFile);
            }
        } else if (lastMessage.length() > 0) {
            sb.append(", замер завершён (").append(lastMessage).append(")");
        }
        web.WebServer.STATUS.logVerbose("INFO", sb.toString());
    }

    /** Отправка HashMap на сервлет; true при положительном ответе. */
    private static boolean sendMap(HashMap data, String servlet, String server, int port) {
        try {
            ServletCom t = new ServletCom(servlet, server, port);
            Object resp = t.SendData(data);
            if (resp instanceof HashMap) {
                Object st = ((HashMap) resp).get("Status");
                return st != null && "True".equalsIgnoreCase(st.toString());
            }
            if (resp instanceof String) {
                return "True".equalsIgnoreCase((String) resp);
            }
            return Boolean.TRUE.equals(resp);
        } catch (Exception ex) {
            System.err.println("[KH7700ShotSync] send to " + servlet + " failed: " + ex);
            return false;
        }
    }

    // ------------------------------------------------------------- для web

    /** Состояние последнего цикла: ACTIVE/PASSIVE (пусто — данных нет). */
    public static String lastState() {
        return lastState;
    }

    /** Состояние последнего цикла по-русски. */
    public static String lastStateRu() {
        return lastStateRu;
    }

    /** Температура камеры текстом (пусто — не распознано). */
    public static String lastTempText() {
        return lastTempText;
    }

    /** Температура камеры числом (Double.NaN — не распознано). */
    public static double lastTempValue() {
        return lastTempValue;
    }

    /** Имя файла данных (пусто — не распознано). */
    public static String lastDataFile() {
        return lastDataFile;
    }

    /** Текст последнего сообщения на экране (пусто — сообщения нет). */
    public static String lastMessage() {
        return lastMessage;
    }

    /** Последний аннотированный скриншот (PNG; null — ещё не снимали). */
    public static byte[] lastShot() {
        return lastShot;
    }

    /** Момент последнего цикла анализа экрана (мс; 0 — циклов не было). */
    public static long lastCycleMs() {
        return lastCycleMs;
    }

    /** Время последнего цикла строкой (dd.MM.yy HH:mm:ss). */
    public static String lastCycleTime() {
        return lastCycleTime;
    }

    /** Результат последней отправки статуса на сервер. */
    public static String lastSendNote() {
        return lastSendNote;
    }

    /** Результат последней отправки скриншота на сервер. */
    public static String lastShotNote() {
        return lastShotNote;
    }

    /** Время последней успешной отправки статуса (мс; 0 — ещё не было). */
    public static long lastStatusSentMs() {
        return lastStatusSentMs;
    }

    /** Время последней успешной отправки скриншота (мс; 0 — ещё не было). */
    public static long lastShotSentMs() {
        return lastShotSentMs;
    }
}
