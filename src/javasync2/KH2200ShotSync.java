package javasync2;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;

/**
 * Отправка состояния и скриншота KH2200 на сервер (сервлет
 * UploadScreenShot — тот же, что для W2200/KH7700/TTS-100/W-5250S).
 *
 * Вызывается из цикла ScreenShotSync: когда окна W2200/KH7700/TTS-100/
 * W-5250S на экране не найдены, снимок проверяется на окно KH2200
 * (Kolinker KH2000/KH2200 Ion Etching System — установка ионного
 * травления; признак — бордовая шапка окна). У установки ОДИН процесс —
 * СТРОКА КАМЕРЫ ВСЕГДА ОДНА (Camera=1; второй камеры у KH2200 не
 * бывает — см. statusChambers):
 *   - статус: те же ключи, что у W2200 (ID/IP/Serial/Type/DateTime/
 *     ScreenW/ScreenH/Chambers/HasWarning/HasError), строка камеры одна
 *     (Camera=1, Status=RUN|STOP — старт/стоп по зелёным полосам
 *     прогресса шагов процесса), плюс ключи KH2200: Device=KH2200,
 *     State=RUN|STOP, Message; ДРУГИЕ параметры установки НЕ
 *     снимаются — только старт/стоп;
 *   - скриншот: FileName вида KH2200_<Serial>_<ГГГГММДД_ЧЧММСС>.png,
 *     Device=KH2200, аннотирован по общим правилам (рамка бордовой
 *     шапки, рамка полосы прогресса цветом состояния, подпись).
 *
 * Смена состояния пишется в ЛОКАЛЬНЫЙ журнал программы (web-страница
 * /log) — как рабочие фазы TTS-100/W-5250S; в чат ничего не
 * отправляется (для этой установки снимается только старт/стоп).
 *
 * Данные последнего цикла хранятся в volatile static-полях — их читает
 * web-страница клиента «Состояние KH2200» (/kh2200). PNG держится
 * локально даже при недоступности сервера.
 *
 * Java 1.6.
 */
public class KH2200ShotSync {

    // ===== Данные последнего цикла для web-страницы «Состояние KH2200» =====
    /** Состояние последнего цикла: RUN/STOP (пусто — циклов не было). */
    private static volatile String lastState = "";
    /** Состояние последнего цикла по-русски («Работаем»/«Стоим»). */
    private static volatile String lastStateRu = "";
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
    private static volatile long lastStatusSentMs = 0;
    private static volatile long lastShotSentMs = 0;
    /**
     * Последняя записанная в ЖУРНАЛ фаза (null — записей не было): смена
     * состояния RUN<->STOP — новая запись; повтор той же фазы не пишется.
     */
    private static volatile String lastLoggedPhase = null;

    private KH2200ShotSync() {
    }

    /**
     * Один цикл KH2200: запись смены состояния в журнал, отправка статуса
     * и скриншота на сервер, публикация данных для web-страницы.
     *
     * @param res    результат анализа экрана KH2200ScreenAnalyzer.analyze()
     * @param id     ID программы
     * @param server IP сервера приложений
     * @param port   порт сервера приложений
     * @param serial серийный номер установки (Sync.config Serial#)
     */
    public static void process(KH2200ScreenAnalyzer.ScreenResult res,
                               String id, String server, int port, String serial) {
        long now = System.currentTimeMillis();
        SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yy HH:mm:ss");
        String state = res.state == null ? KH2200ScreenAnalyzer.STATE_STOP : res.state;
        String stateRu = res.stateRu();

        // 0) смена состояния — в ЛОКАЛЬНЫЙ журнал программы (web-страница
        //    /log; в чат не отправляем — для этой установки снимается
        //    только старт/стоп)
        String phase = state;
        String prevPhase = lastLoggedPhase;
        if (prevPhase == null || !prevPhase.equals(phase)) {
            lastLoggedPhase = phase;
            web.WebServer.STATUS.log(
                    KH2200ScreenAnalyzer.STATE_RUN.equals(state) ? "INFO" : "WARN",
                    "KH2200: " + stateRu
                            + (KH2200ScreenAnalyzer.STATE_RUN.equals(state)
                                    ? " — зелёные полосы шагов процесса" : ""),
                    "KH2200: " + state);
        }

        // публикация состояния цикла для web-страницы (volatile-ссылками)
        lastState = state;
        lastStateRu = stateRu;
        lastCycleMs = now;
        lastCycleTime = fmt.format(new Date(now));

        // 1) статус установки на сервер (каждый цикл; строка камеры одна —
        //    у KH2200 ОДИН процесс, снимается только старт/стоп)
        HashMap status = new HashMap();
        status.put("ID", id);
        status.put("IP", utyl.getIPLocal());
        status.put("Serial", serial);
        status.put("Type", "Sync");
        status.put("DateTime", fmt.format(new Date(now)));
        status.put("ScreenW", String.valueOf(res.width));
        status.put("ScreenH", String.valueOf(res.height));
        status.put("Chambers", statusChambers(res, fmt, now));
        status.put("HasWarning", "0");
        status.put("HasError", "0");
        status.put("Device", "KH2200");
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
            // KH2200_76648_20261230_223000.png
            shot.put("FileName", "KH2200_" + (safeSerial.length() > 0 ? safeSerial + "_" : "")
                    + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date(now)) + ".png");
            shot.put("ScreenShot", res.annotatedPng);
            shot.put("Device", "KH2200");
            if (sendMap(shot, "UploadScreenShot", server, port)) {
                lastShotSentMs = now;
                lastShotNote = "отправлен (" + (res.annotatedPng.length / 1024) + " КБ)";
                web.WebServer.STATUS.log("INFO", "Скриншот KH2200 отправлен ("
                        + (res.annotatedPng.length / 1024) + " КБ, состояние " + stateRu + ")",
                        "KH2200 screenshot sent (" + (res.annotatedPng.length / 1024)
                        + " KB, state " + state + ")");
            } else {
                lastShotNote = "не удалось отправить";
                web.WebServer.STATUS.logThrottled("kh2200-shot-send-fail", "ERROR",
                        "Не удалось отправить скриншот KH2200 на сервер");
            }
        }

        // 3) локальный журнал кратко
        web.WebServer.STATUS.logVerbose("INFO", "KH2200: " + stateRu);
    }

    /**
     * Строка камеры для статуса на сервер: у KH2200 ОДИН процесс — список
     * ВСЕГДА из ровно одной строки Camera=1 (второй камеры не бывает).
     * Выделено в отдельный метод для самопроверки KH2200SelfTest.
     */
    static ArrayList statusChambers(KH2200ScreenAnalyzer.ScreenResult res,
                                    SimpleDateFormat fmt, long now) {
        HashMap row = new HashMap();
        row.put("Camera", "1");
        row.put("Status", res.running ? "RUN" : "STOP");
        row.put("Set", "");
        row.put("Actual", "");
        row.put("SetTemp", "");
        row.put("ActualTemp", "");
        row.put("State", res.state == null ? KH2200ScreenAnalyzer.STATE_STOP : res.state);
        row.put("Message", "");
        row.put("Alarm", "OK");
        row.put("DateTime", fmt.format(new Date(now)));
        ArrayList chambers = new ArrayList();
        chambers.add(row);
        return chambers;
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
            System.err.println("[KH2200ShotSync] send to " + servlet + " failed: " + ex);
            return false;
        }
    }

    // ------------------------------------------------------------- для web

    /** Состояние последнего цикла: RUN/STOP (пусто — данных нет). */
    public static String lastState() {
        return lastState;
    }

    /** Состояние последнего цикла по-русски. */
    public static String lastStateRu() {
        return lastStateRu;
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
