package javasync2;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;

/**
 * Отправка состояния и скриншота TTS-100 на сервер и СООБЩЕНИЙ камер
 * в чат/лог (сервлет UploadScreenShot — тот же, что для W2200/KH7700;
 * чат — ErrorLog_Servlet через utyl.SendError, как у сообщений W2200).
 *
 * Вызывается из цикла ScreenShotSync: если окна W2200 и KH7700 на экране
 * не найдены, тот же снимок проверяется на окно TTS-100 («Temperature
 * Test»); при наличии двух панелей камер (первая сверху, вторая снизу):
 *   - статус: те же ключи, что у W2200 (ID/IP/Serial/Type/DateTime/
 *     ScreenW/ScreenH/Chambers/HasWarning/HasError), строка на КАЖДУЮ
 *     камеру (Camera=1|2, Status=RUN|STOP, температура — в
 *     Actual/ActualTemp), плюс ключи TTS-100: Device=TTS100,
 *     State=RUN|IDLE|ERROR|UNKNOWN|NOT_VISIBLE, Message — текст строки
 *     статуса. Status=RUN для RUN и ERROR (тест в процессе), STOP для
 *     IDLE/UNKNOWN/NOT_VISIBLE; Alarm=OK или «ERROR: <сообщение>»;
 *     NOT_VISIBLE — панелей камер на экране нет, окно найдено по титулу
 *     «Temperature Test»: обе камеры «Стоим (камеры не видны)»;
 *   - скриншот: FileName вида TTS100_<Serial>_<ГГГГММДД_ЧЧММСС>.png,
 *     Device=TTS100.
 *
 * ЧАТ И ЛОГ (троттлинг: всё — ОДИН РАЗ при появлении, повторы — спам):
 *   - ЛОКАЛЬНЫЙ журнал программы (web-страница /log): каждая смена фазы
 *     любой камеры, включая рабочие «Soaking», «Measuring Parameters» —
 *     стандартный режим работы: лог — да, чат — нет;
 *   - ЧАТ (utyl.SendError -> ErrorLog -> ящик warning/error и письмо/чат
 *     на сервере) — только завершение теста и ошибки:
 *       * RUN — в чат НЕ пишем вовсе;
 *       * IDLE («Test complete», «Idle») — один раз при появлении текста
 *         («и то и то один раз»), пока установка стоит — игнорируем;
 *         уход в RUN/ERROR завершает фазу, возврат в IDLE уйдёт заново;
 *       * ERROR — один раз при входе в ошибку, до ИЗМЕНЕНИЯ СОСТОЯНИЯ
 *         (смена текста внутри ERROR не повторяется);
 *       * UNKNOWN (мигание распознавания) — не пишем и фазу не
 *         сбрасываем, чтобы IDLE<->UNKNOWN не спамило чат.
 *     Текст фазы нормализуется (цифры -> «N») для ключа. Уровень:
 *     «(error)» для ERROR, «(warning)» для IDLE (MailBoxes на сервере
 *     классифицирует по тексту, как у сообщений W2200).
 *
 * Данные последнего цикла хранятся в volatile static-полях — их читает
 * web-страница клиента «Состояние TTS-100» (/tts100).
 *
 * Java 1.6.
 */
public class TTSShotSync {

    // ===== Данные последнего цикла для web-страницы «Состояние TTS-100» =====
    /** Снимок состояний камер: список HashMap (Camera/State/StateRu/Message/
     *  TempText/Alarm) — volatile-ссылкой, как lastChambers у W2200. */
    private static volatile List lastCameras = null;
    /** Есть ли среди камер ошибка (хотя бы одна ERROR). */
    private static volatile boolean lastHasError = false;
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

    // ===== Состояние для чата/лога (нормализованные фазы по камерам) =====
    /** Последняя записанная в журнал фаза: Integer камера -> String ключ фазы. */
    private static final HashMap LAST_PHASE = new HashMap();
    /**
     * Последний отправленный в ЧАТ ключ фазы: Integer камера -> String.
     * RUN — «фаза работы»: чат молчит, а возврат в IDLE/ERROR уйдёт заново;
     * «ERROR» — висящая ошибка (повтор не отправляется до смены состояния);
     * «IDLE|<текст>» — завершение теста с этим текстом (повтор того же
     * текста не отправляется, новый текст — одно новое сообщение).
     */
    private static final HashMap CHAT_KEY = new HashMap();
    /** Ключи фаз чата. */
    private static final String PHASE_RUN = "RUN";
    private static final String PHASE_ERROR = "ERROR";

    private TTSShotSync() {
    }

    /**
     * Один цикл TTS-100: чат/лог по сменам фаз, отправка статуса и
     * скриншота на сервер, публикация данных для web-страницы.
     */
    public static void process(TTSScreenAnalyzer.ScreenResult res,
                               String id, String server, int port, String serial) {
        long now = System.currentTimeMillis();
        SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yy HH:mm:ss");

        // 1) чат и лог по камерам
        for (int i = 0; i < res.cameras.size(); i++) {
            TTSScreenAnalyzer.CameraInfo ci =
                    (TTSScreenAnalyzer.CameraInfo) res.cameras.get(i);
            Integer cam = Integer.valueOf(ci.camera);
            String norm = normalize(ci.message);
            boolean isErr = TTSScreenAnalyzer.STATE_ERROR.equals(ci.state);

            // ЛОГ: любая смена фазы (в т.ч. рабочие Soaking/Measuring —
            // стандартный режим работы пишется только в журнал программы)
            String phase = ci.state + "|" + norm;
            String prev = (String) LAST_PHASE.get(cam);
            if (prev == null || !prev.equals(phase)) {
                LAST_PHASE.put(cam, phase);
                logPhase(ci, norm);
            }

            // ЧАТ: только завершение теста (IDLE) и ошибки (ERROR), один
            // раз при появлении — RUN/UNKNOWN только в журнал
            // (см. chatSendDecision)
            if (chatSendDecision(cam, ci.state, norm)) {
                sendPhaseToChat(ci, norm, serial, now, fmt, isErr);
            }
        }

        // 2) снимки состояний камер для web-страницы
        List rows = new ArrayList();
        boolean anyErr = false;
        for (int i = 0; i < res.cameras.size(); i++) {
            TTSScreenAnalyzer.CameraInfo ci =
                    (TTSScreenAnalyzer.CameraInfo) res.cameras.get(i);
            if (TTSScreenAnalyzer.STATE_ERROR.equals(ci.state)) {
                anyErr = true;
            }
            HashMap row = new HashMap();
            row.put("Camera", String.valueOf(ci.camera));
            row.put("State", ci.state);
            row.put("StateRu", TTSScreenAnalyzer.CameraInfo.stateRu(ci.state));
            row.put("Message", ci.message == null ? "" : ci.message);
            row.put("TempText", ci.tempText == null ? "" : ci.tempText);
            row.put("TempValue", Double.isNaN(ci.tempValue)
                    ? "" : String.valueOf(ci.tempValue));
            row.put("Alarm", TTSScreenAnalyzer.STATE_ERROR.equals(ci.state)
                    ? "ERROR: " + (ci.message == null ? "" : ci.message) : "OK");
            row.put("DateTime", fmt.format(new Date(now)));
            rows.add(row);
        }
        lastCameras = rows;
        lastHasError = anyErr;
        lastCycleMs = now;
        lastCycleTime = fmt.format(new Date(now));

        // 3) отправка состояния на сервер (каждый цикл)
        HashMap status = new HashMap();
        status.put("ID", id);
        status.put("IP", utyl.getIPLocal());
        status.put("Serial", serial);
        status.put("Type", "Sync");
        status.put("DateTime", fmt.format(new Date(now)));
        status.put("ScreenW", String.valueOf(res.width));
        status.put("ScreenH", String.valueOf(res.height));
        status.put("Chambers", statusRows(res, fmt, now));
        status.put("HasWarning", "0");
        status.put("HasError", anyErr ? "1" : "0");
        status.put("Device", "TTS100");
        if (sendMap(status, "UploadScreenShot", server, port)) {
            lastStatusSentMs = now;
            lastSendNote = "отправлено (" + res.cameras.size() + " камер)";
        } else {
            lastSendNote = "не удалось отправить";
        }

        // 4) отправка скриншота (тот же сервлет, ключ ScreenShot)
        if (res.annotatedPng != null && res.annotatedPng.length > 0) {
            lastShot = res.annotatedPng;
            String safeSerial = serial == null ? "" : serial.replaceAll("[^0-9A-Za-z_-]", "");
            HashMap shot = new HashMap();
            shot.put("ID", id);
            shot.put("IP", utyl.getIPLocal());
            shot.put("Serial", serial);
            shot.put("DateTime", fmt.format(new Date(now)));
            shot.put("FileName", "TTS100_" + (safeSerial.length() > 0 ? safeSerial + "_" : "")
                    + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date(now)) + ".png");
            shot.put("ScreenShot", res.annotatedPng);
            shot.put("Device", "TTS100");
            if (sendMap(shot, "UploadScreenShot", server, port)) {
                lastShotSentMs = now;
                lastShotNote = "отправлен (" + (res.annotatedPng.length / 1024) + " КБ)";
                web.WebServer.STATUS.log("INFO", "Скриншот TTS-100 отправлен ("
                        + (res.annotatedPng.length / 1024) + " КБ, камер: "
                        + res.cameras.size() + ")",
                        "TTS-100 screenshot sent (" + (res.annotatedPng.length / 1024)
                        + " KB, cameras: " + res.cameras.size() + ")");
            } else {
                lastShotNote = "не удалось отправить";
                web.WebServer.STATUS.logThrottled("tts-shot-send-fail", "ERROR",
                        "Не удалось отправить скриншот TTS-100 на сервер");
            }
        }

        // 5) локальный журнал кратко (каждый цикл)
        StringBuffer sb = new StringBuffer("TTS-100:");
        for (int i = 0; i < res.cameras.size(); i++) {
            TTSScreenAnalyzer.CameraInfo ci =
                    (TTSScreenAnalyzer.CameraInfo) res.cameras.get(i);
            if (sb.length() > 8) {
                sb.append(";");
            }
            sb.append(" камера ").append(ci.camera).append(": ")
                    .append(TTSScreenAnalyzer.CameraInfo.stateRu(ci.state));
            if (ci.message != null && ci.message.length() > 0) {
                sb.append(" «").append(ci.message).append("»");
            }
            if (ci.tempText != null) {
                sb.append(", ").append(ci.tempText);
            }
        }
        web.WebServer.STATUS.logVerbose("INFO", sb.toString());
    }

    /**
     * Строки камер для статуса на сервер: те же ключи, что у W2200
     * (Camera/Status/Set/Actual/SetTemp/ActualTemp/Alarm/DateTime) плюс
     * State/Message; у камеры TTS-100 нет поля Set — только текущая
     * температура в блоке «Temperature:».
     */
    private static List statusRows(TTSScreenAnalyzer.ScreenResult res,
                                   SimpleDateFormat fmt, long now) {
        List rows = new ArrayList();
        String dt = fmt.format(new Date(now));
        for (int i = 0; i < res.cameras.size(); i++) {
            TTSScreenAnalyzer.CameraInfo ci =
                    (TTSScreenAnalyzer.CameraInfo) res.cameras.get(i);
            String temp = ci.tempText == null ? "" : ci.tempText;
            String tempVal = Double.isNaN(ci.tempValue)
                    ? "" : String.valueOf(ci.tempValue);
            String st;
            if (TTSScreenAnalyzer.STATE_ERROR.equals(ci.state)) {
                st = "RUN"; // тест в процессе, ошибка — в Alarm
            } else if (TTSScreenAnalyzer.STATE_RUN.equals(ci.state)) {
                st = "RUN";
            } else {
                st = "STOP";
            }
            HashMap row = new HashMap();
            row.put("Camera", String.valueOf(ci.camera));
            row.put("Status", st);
            row.put("Set", "");
            row.put("Actual", temp);
            row.put("SetTemp", "");
            row.put("ActualTemp", tempVal);
            row.put("State", ci.state);
            row.put("Message", ci.message == null ? "" : ci.message);
            row.put("Alarm", TTSScreenAnalyzer.STATE_ERROR.equals(ci.state)
                    ? "ERROR: " + (ci.message == null ? "" : ci.message) : "OK");
            row.put("DateTime", dt);
            rows.add(row);
        }
        return rows;
    }

    /**
     * Решение об отправке фазы камеры в ЧАТ (обновляет CHAT_KEY камеры):
     * только завершение теста и ошибки, ОДИН РАЗ при появлении — пока
     * установка стоит/ошибка висит, повторы будут спамом.
     *   - RUN («Soaking», «Measuring Parameters») — стандартный режим
     *     работы: в чат НЕ пишем вообще, только журнал; при этом фаза
     *     IDLE/ERROR закончена — возврат в них уйдёт в чат заново;
     *   - IDLE («Test complete», «Idle») — один раз при появлении текста
     *     («и то и то один раз»), дальше игнорируем;
     *   - ERROR — один раз при входе в ошибку, ДО ИЗМЕНЕНИЯ СОСТОЯНИЯ:
     *     смена текста внутри ERROR не повторяется;
     *   - UNKNOWN (мигание распознавания) — не пишем и фазу НЕ сбрасываем,
     *     чтобы мигание IDLE&lt;-&gt;UNKNOWN не спамило чат.
     */
    static boolean chatSendDecision(Integer cam, String state, String norm) {
        if (TTSScreenAnalyzer.STATE_NOT_VISIBLE.equals(state)) {
            // панели камер не видны (окно найдено по титулу): только журнал,
            // чат молчит и ключ не трогаем — возврат камер в кадр уйдёт в чат
            // по своей фазе как обычно
            return false;
        }
        if (TTSScreenAnalyzer.STATE_RUN.equals(state)) {
            // фаза работы: чат молчит, ключ сбрасываем — следующее
            // завершение теста/ошибка уйдут в чат заново
            CHAT_KEY.put(cam, PHASE_RUN);
            return false;
        }
        if (TTSScreenAnalyzer.STATE_UNKNOWN.equals(state)) {
            return false; // ключ не трогаем
        }
        boolean isErr = TTSScreenAnalyzer.STATE_ERROR.equals(state);
        String key = isErr ? PHASE_ERROR : TTSScreenAnalyzer.STATE_IDLE + "|" + norm;
        if (key.equals(CHAT_KEY.get(cam))) {
            return false; // уже отправляли — стоит/висит, игнорируем
        }
        CHAT_KEY.put(cam, key);
        return true;
    }

    /** Сброс состояния чата/лога по камерам (самопроверка троттлинга). */
    static void resetChatState() {
        CHAT_KEY.clear();
        LAST_PHASE.clear();
    }

    /**
     * Фаза камеры в ЛОКАЛЬНЫЙ журнал программы (web-страница /log; НЕ в
     * чат). Пишется при каждой смене фазы — в том числе рабочие фазы
     * «Soaking»/«Measuring Parameters» (стандартный режим работы: лог —
     * да, чат — нет).
     */
    private static void logPhase(TTSScreenAnalyzer.CameraInfo ci, String norm) {
        String msgText = ci.message == null || ci.message.length() == 0
                ? "(не распознано)" : ci.message;
        boolean isErr = TTSScreenAnalyzer.STATE_ERROR.equals(ci.state);
        if (isErr) {
            web.WebServer.STATUS.log("ERROR", "TTS-100 камера " + ci.camera
                    + ": " + msgText, "TTS-100 camera " + ci.camera + " error: " + msgText);
        } else {
            web.WebServer.STATUS.log("INFO", "TTS-100 камера " + ci.camera + ": "
                    + TTSScreenAnalyzer.CameraInfo.stateRu(ci.state)
                    + " — " + msgText,
                    "TTS-100 camera " + ci.camera + " phase: " + msgText);
        }
    }

    /**
     * Сообщение о фазе камеры в ЧАТ (utyl.SendError -> ErrorLog_Servlet ->
     * ящик warning/error и письмо/чат на сервере). Вызывается ОДИН РАЗ при
     * появлении фазы (см. CHAT_KEY): только IDLE (завершение теста) и
     * ERROR (ошибка). Маркер в тексте: «(error)» для ошибок, «(warning)»
     * для прочих — MailBoxes на сервере классифицирует письмо по тексту,
     * как у сообщений W2200.
     */
    private static void sendPhaseToChat(TTSScreenAnalyzer.CameraInfo ci,
                                        String norm, String serial, long now,
                                        SimpleDateFormat fmt, boolean isErr) {
        String marker = isErr ? "(error)" : "(warning)";
        String msgText = ci.message == null || ci.message.length() == 0
                ? "(не распознано)" : ci.message;
        String chat = "Установка №" + (serial != null && serial.length() > 0 ? serial : "?")
                + " " + marker + ": TTS-100 камера " + ci.camera + " — "
                + TTSScreenAnalyzer.CameraInfo.stateRu(ci.state)
                + ": сообщение «" + msgText + "», "
                + fmt.format(new Date(now));
        try {
            new utyl().SendError(chat);
        } catch (Throwable ex) {
            System.err.println("[TTSShotSync] chat send failed: " + ex);
        }
    }

    /**
     * Нормализация сообщения для определения смены фазы: цифры -> «N»
     * (отсчёт «Soak time left: 214 -> 213» не считается сменой), пробелы
     * схлопываются, пустое -> «?».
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
            System.err.println("[TTSShotSync] send to " + servlet + " failed: " + ex);
            return false;
        }
    }

    // ------------------------------------------------------------- для web

    /** Снимки состояний камер последнего цикла (список HashMap; null — данных нет). */
    public static List lastCameras() {
        return lastCameras;
    }

    /** Есть ли ошибка хотя бы на одной камере. */
    public static boolean lastHasError() {
        return lastHasError;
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
