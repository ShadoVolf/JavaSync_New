package javasync2;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;

/**
 * Отправка состояния и скриншота W-5250S на сервер (сервлет
 * UploadScreenShot — тот же, что для W2200/KH7700/TTS-100).
 *
 * Вызывается из цикла ScreenShotSync: когда окна W2200/KH7700/TTS-100 на
 * экране не найдены, снимок проверяется на окно W-5250S Plater (Saunders
 * W-5250S — установка напыления/измерения кристаллов); если окно есть:
 *   - статус: те же ключи, что у W2200 (ID/IP/Serial/Type/DateTime/
 *     ScreenW/ScreenH/Chambers/HasWarning/HasError), строка камеры одна
 *     (Camera=1, Status=RUN|STOP — старт/стоп по строке статуса окна:
 *     «Ready» — STOP, «Measuring…»/«Plating…»/другое — RUN), плюс ключи
 *     W-5250S: Device=W5250, State=RUN|STOP|UNKNOWN, Mode=MEASURE|
 *     PLATING|OTHER (измерение/напыление/другое — по тексту сообщения),
 *     Message — текст строки статуса. ДРУГИЕ параметры установки (цели,
 *     частоты, положение) НЕ снимаются — только старт/стоп;
 *   - скриншот: FileName вида W5250_<Serial>_<ГГГГММДД_ЧЧММСС>.png,
 *     Device=W5250, аннотирован по общим правилам (рамка надписи
 *     «W-5250S» в футере окна, рамка строки статуса цветом состояния,
 *     подпись состояния).
 *
 * Смена состояния (включая смену текста сообщения) пишется в ЛОКАЛЬНЫЙ
 * журнал программы (web-страница /log) — как рабочие фазы TTS-100; в чат
 * ничего не отправляется (для этой установки снимается только старт/стоп).
 *
 * Данные последнего цикла хранятся в volatile static-полях — их читает
 * web-страница клиента «Состояние W-5250S» (/w5250). PNG держится
 * локально даже при недоступности сервера.
 *
 * Java 1.6.
 */
public class W5250ShotSync {

    // ===== Данные последнего цикла для web-страницы «Состояние W-5250S» =====
    /** Состояние последнего цикла: RUN/STOP/UNKNOWN (пусто — циклов не было). */
    private static volatile String lastState = "";
    /** Состояние последнего цикла по-русски («Работаем (измерение)»…). */
    private static volatile String lastStateRu = "";
    /** Режим работы: MEASURE/PLATING/OTHER (пусто — стоит/не распознан). */
    private static volatile String lastMode = "";
    /** Текст строки статуса окна («Measuring…»; пусто — не распознан). */
    private static volatile String lastMessage = "";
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
    /** Время последней успешной отправки статуса (мс; 0 — ещё не было). */
    private static volatile long lastStatusSentMs = 0;
    /** Время последней успешной отправки скриншота (мс; 0 — ещё не было). */
    private static volatile long lastShotSentMs = 0;
    /**
     * Последняя записанная в ЖУРНАЛ фаза (состояние + нормализованный
     * текст статуса; null — записей не было). Смена текста «Measuring…» ->
     * «Plating…» — новая фаза; счётчики в тексте нормализуются, чтобы
     * отсчёты («10.241 secs») не спамили журнал.
     */
    private static volatile String lastLoggedPhase = null;

    private W5250ShotSync() {
    }

    /**
     * Один цикл W-5250S: запись смены состояния в журнал, отправка статуса
     * и скриншота на сервер, публикация данных для web-страницы.
     *
     * @param res    результат анализа экрана W5250ScreenAnalyzer.analyze()
     * @param id     ID программы
     * @param server IP сервера приложений
     * @param port   порт сервера приложений
     * @param serial серийный номер установки (Sync.config Serial#)
     */
    public static void process(W5250ScreenAnalyzer.ScreenResult res,
                               String id, String server, int port, String serial) {
        long now = System.currentTimeMillis();
        SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yy HH:mm:ss");
        String state = res.state == null ? W5250ScreenAnalyzer.STATE_UNKNOWN : res.state;
        String stateRu = res.stateRu();
        String message = res.statusText == null ? "" : res.statusText;
        String mode = res.mode == null ? "" : res.mode;

        // 0) смена состояния/текста — в ЛОКАЛЬНЫЙ журнал программы
        //    (web-страница /log; в чат не отправляем — для этой установки
        //    снимается только старт/стоп)
        String phase = state + "|" + normalize(message);
        String prevPhase = lastLoggedPhase;
        if (prevPhase == null || !prevPhase.equals(phase)) {
            lastLoggedPhase = phase;
            String msgText = message.length() > 0 ? "«" + message + "»" : "(не распознано)";
            web.WebServer.STATUS.log(
                    W5250ScreenAnalyzer.STATE_RUN.equals(state) ? "INFO" : "WARN",
                    "W-5250S: " + stateRu + " — " + msgText,
                    "W-5250S: " + state + " — " + msgText);
        }

        // публикация состояния цикла для web-страницы (volatile-ссылками)
        lastState = state;
        lastStateRu = stateRu;
        lastMode = mode;
        lastMessage = message;
        lastCycleMs = now;
        lastCycleTime = fmt.format(new Date(now));

        // 1) статус установки на сервер (каждый цикл; строка камеры одна —
        //    у установки W-5250S один процесс; снимается только старт/стоп)
        ArrayList chambers = statusChambers(res, fmt, now);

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
        status.put("Device", "W5250");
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
            // W5250_76648_20261221_160530.png
            shot.put("FileName", "W5250_" + (safeSerial.length() > 0 ? safeSerial + "_" : "")
                    + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date(now)) + ".png");
            shot.put("ScreenShot", res.annotatedPng);
            shot.put("Device", "W5250");
            if (sendMap(shot, "UploadScreenShot", server, port)) {
                lastShotSentMs = now;
                lastShotNote = "отправлен (" + (res.annotatedPng.length / 1024) + " КБ)";
                web.WebServer.STATUS.log("INFO", "Скриншот W-5250S отправлен ("
                        + (res.annotatedPng.length / 1024) + " КБ, состояние " + stateRu + ")",
                        "W-5250S screenshot sent (" + (res.annotatedPng.length / 1024)
                        + " KB, state " + state + ")");
            } else {
                lastShotNote = "не удалось отправить";
                web.WebServer.STATUS.logThrottled("w5250-shot-send-fail", "ERROR",
                        "Не удалось отправить скриншот W-5250S на сервер");
            }
        }

        // 3) локальный журнал кратко
        StringBuffer sb = new StringBuffer("W-5250S: ").append(stateRu);
        if (message.length() > 0) {
            sb.append(" — ").append(message);
        }
        web.WebServer.STATUS.logVerbose("INFO", sb.toString());
    }

    /**
     * Строка камеры для статуса на сервер: у W-5250S ОДИН процесс —
     * список ВСЕГДА из ровно одной строки Camera=1 (второй камеры у
     * установки не бывает). Выделено в отдельный метод для самопроверки
     * W5250SelfTest.
     */
    static ArrayList statusChambers(W5250ScreenAnalyzer.ScreenResult res,
                                     SimpleDateFormat fmt, long now) {
        String state = res.state == null ? W5250ScreenAnalyzer.STATE_UNKNOWN : res.state;
        String mode = res.mode == null ? "" : res.mode;
        String message = res.statusText == null ? "" : res.statusText;
        HashMap row = new HashMap();
        row.put("Camera", "1");
        row.put("Status", res.running ? "RUN" : "STOP");
        row.put("Set", "");
        row.put("Actual", "");
        row.put("SetTemp", "");
        row.put("ActualTemp", "");
        row.put("State", state);
        row.put("Mode", mode);
        row.put("Message", message);
        row.put("Alarm", "OK");
        row.put("DateTime", fmt.format(new Date(now)));
        ArrayList chambers = new ArrayList();
        chambers.add(row);
        return chambers;
    }

    /**
     * Нормализация текста статуса для ключа фазы журнала: цифры -> «N»
     * (отсчёты вида «10.241 secs» не считаются сменой фазы), пустое ->
     * «?».
     */
    static String normalize(String message) {
        if (message == null) {
            return "?";
        }
        String s = message.replaceAll("[0-9]+", "N").trim().replaceAll(" +", " ");
        return s.length() == 0 ? "?" : s;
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
            System.err.println("[W5250ShotSync] send to " + servlet + " failed: " + ex);
            return false;
        }
    }

    // ------------------------------------------------------------- для web

    /** Состояние последнего цикла: RUN/STOP/UNKNOWN (пусто — данных нет). */
    public static String lastState() {
        return lastState;
    }

    /** Состояние последнего цикла по-русски. */
    public static String lastStateRu() {
        return lastStateRu;
    }

    /** Режим работы последнего цикла: MEASURE/PLATING/OTHER (пусто — стоит). */
    public static String lastMode() {
        return lastMode;
    }

    /** Текст строки статуса окна (пусто — не распознан). */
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

    /** Сброс состояния журнала фаз (самопроверка). */
    static void resetLogState() {
        lastLoggedPhase = null;
    }
}
