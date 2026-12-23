package javasync2;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Timer;

/**
 * Периодический цикл снятия и анализа скриншотов установки: W2200 или
 * KH7700 (у установки один тип камеры).
 *
 * Каждые ScreenShotIntervalMin минут (опция программы):
 *   1. Снимается полный экран (java.awt.Robot) — ОДИН снимок на цикл.
 *   2. W2200ScreenAnalyzer находит окна камер W2200 (индикаторы STOP/START),
 *      распознаёт статус (Работаем/Стоим) и температуры Set/Actual.
 *      Если окон W2200 нет — тот же снимок проверяется на окно KH7700
 *      (Kolinker, кристалл-тестер; у установки ТОЛЬКО ОДНА камера):
 *      KH7700ScreenAnalyzer определяет состояние ACTIVE (идёт измерение —
 *      красный диск кнопки Abort) / PASSIVE (ожидание — заголовок
 *      «KH7700…») и распознаёт температуру камеры и файл данных; отправку
 *      ведёт KH7700ShotSync. Если и KH7700 нет — окно TTS-100 («Temperature
 *      Test», ДВЕ камеры: первая панель сверху, вторая снизу):
 *      TTSScreenAnalyzer распознаёт СТРОКУ СООБЩЕНИЯ каждой камеры
 *      (Soaking/Measure/Position = работа, Test complete/Idle = тест
 *      завершён/простой, Error = ошибка -> чат и лог) и текущую
 *      температуру; отправку ведёт TTSShotSync (Device=TTS100).
 *   3. Скриншот аннотируется (рамки + подписи статуса и температур).
 *   4. Состояние камер и скриншот отправляются на сервер (сервлет
 *      UploadScreenShot): сервер показывает их в модуле состояния
 *      установки и её дашборде.
 *   5. Контроль выхода на температуру (только для работающих камер W2200):
 *      если |Set - Actual| > dt (опция) дольше deltaTime (опция, мин) —
 *      WARNING «Проблема с установкой температуры в камере»; если
 *      дольше ErrorTime (опция, мин) — ERROR «Камера не выходит на
 *      заданную температуру». Сообщения уходят через ErrorLog_Servlet
 *      (на сервере попадают в ящик warning/error и видны в дашборде).
 *
 * Java 1.6.
 */
public class ScreenShotSync extends Sync {

    /** Блокировка цикла: не даёт наложиться двум итерациям. */
    private static final ClassConstants.CycleLock SCREEN_LOCK
            = new ClassConstants.CycleLock("скриншотов W2200");

    /** Состояние контроля температур по камерам (ключ — номер камеры). */
    private static final HashMap DEVIATION_STATE = new HashMap();

    /** Время последней успешной отправки статуса (мс; 0 — ещё не было). */
    private static volatile long lastStatusSentMs = 0;
    /** Время последней успешной отправки скриншота (мс; 0 — ещё не было). */
    private static volatile long lastShotSentMs = 0;
    /** Время последнего warning по камере (мс; ключ — Integer камера). */
    private static final HashMap LAST_WARN_MS = new HashMap();
    /** Время последнего error по камере (мс). */
    private static final HashMap LAST_ERR_MS = new HashMap();

    /** Не отправлять повторный warning по одной камере чаще, чем раз в N минут. */
    private static final long WARN_REPEAT_MS = 30L * 60L * 1000L;
    private static final long ERR_REPEAT_MS = 30L * 60L * 1000L;

    /** Время последнего отчёта «снимок не удался» на сервер (0 — ещё не было). */
    private static volatile long lastCaptureReportMs = 0;
    /** Повтор отчёта «снимок не удался» не чаще, чем раз в час. */
    private static final long CAPTURE_REPORT_REPEAT_MS = 60L * 60L * 1000L;

    // ===== Данные последнего цикла для web-страницы «Состояние W2200» =====
    // Публикация volatile-ссылками: цикл пишет в потоке Timer, web-страница
    // клиента читает в другом потоке (com.sun.net.httpserver).
    /** Состояние камер последнего цикла (копия statusRows; пуст — данных нет). */
    private static volatile ArrayList lastChambers = new ArrayList();
    /** Последний аннотированный скриншот (PNG; null — ещё не снимали). */
    private static volatile byte[] lastShot = null;
    /** Момент последнего цикла анализа экрана (мс; 0 — циклов не было). */
    private static volatile long lastCycleMs = 0;
    /** Время последнего цикла строкой (dd.MM.yy HH:mm:ss). */
    private static volatile String lastCycleTime = "";
    /** Результат последней отправки состояния на сервер (для web-страницы). */
    private static volatile String lastSendNote = "";
    /** Результат последней отправки скриншота на сервер (для web-страницы). */
    private static volatile String lastShotNote = "";
    /** Текст последнего ОТПРАВЛЕННОГО сообщения экрана: повтор не шлём, пока текст не изменится. */
    private static volatile String lastMessageSent = null;
    /** Последние ОТПРАВЛЕННЫЕ сообщения ПО КАМЕРАМ (ключ Integer камеры ->
     *  текст): то же сообщение камеры не повторяется, пока висит на экране;
     *  исчезло — ключ забывается, появилось снова — отправится заново. */
    private static final HashMap LAST_MSG_TEXT = new HashMap();

    /**
     * Снимок экрана не удался (AWTError / headless). Текст расшифровки
     * подготавливает W2200ScreenAnalyzer (awtSelfTestReport): что случилось
     * и как чинить станцию. Лог — каждый цикл (троттлит STATUS), на сервер —
     * не чаще раза в час, чтобы не заспамить ErrorLog.
     */
    private void reportCaptureProblemThrottled() {
        String problem = W2200ScreenAnalyzer.awtSelfTestReport();
        if (problem == null || problem.trim().length() == 0) {
            problem = "Снимок экрана не удался (причина неизвестна — см. журнал клиента).";
        }
        web.WebServer.STATUS.logThrottled("shot-capture-failed", "ERROR",
                "Снимок экрана W2200 не удался: " + problem);
        long now = System.currentTimeMillis();
        if (now - lastCaptureReportMs >= CAPTURE_REPORT_REPEAT_MS) {
            lastCaptureReportMs = now;
            try {
                new utyl().SendError("Цикл скриншотов W2200: снимок экрана не удался. " + problem);
            } catch (Throwable ignore) {
                // SendError уже логирует свои ошибки
            }
        }
    }

    public ScreenShotSync(String ID, String Server, int ServerPort) {
        super(ID, Server, ServerPort);
    }

    @Override
    public void run() {
        long lockId = ClassConstants.nextLockOwner();
        if (!SCREEN_LOCK.tryLock(lockId)) {
            web.WebServer.STATUS.logThrottled("shot-skip", "INFO", "Цикл скриншотов пропущен: "
                    + SCREEN_LOCK.describe());
            return;
        }
        try {
            doCycle();
        } catch (Throwable t) {
            //java.util.Timer умирает навсегда после необработанного исключения
            System.err.println("[ScreenShotSync] cycle crashed: " + t);
            web.WebServer.STATUS.log("ERROR", "Цикл скриншотов аварийно завершён: " + t,
                    "Screenshot cycle crashed: " + t);
        } finally {
            SCREEN_LOCK.unlock(lockId);
        }
    }

    /** Одна итерация цикла. */
    private void doCycle() {
        refreshServerFields();
        HashMap options = ClassConstants.get_Options();
        if (options == null) {
            options = LocalRegSettings.getOptions();
        }
        if (options == null) {
            return; // опций нет — интервалы контроля неизвестны, выходим
        }
        int dtTenth = optInt(options, "W2200TempDT", 30);        // dt в десятых градуса, по умолчанию 3.0 °C
        int deltaMin = optInt(options, "W2200WarnTimeMin", 10);  // deltaTime, мин
        int errMin = optInt(options, "W2200ErrorTimeMin", 30);   // ErrorTime, мин
        double dt = dtTenth / 10.0;

        // 1) снимок экрана — один на цикл, общий для W2200 и KH7700
        java.awt.image.BufferedImage screen = W2200ScreenAnalyzer.captureScreen();
        if (screen == null) {
            // сам снимок не удался (AWTError и т.п.): расшифровка — в
            // W2200ScreenAnalyzer.awtSelfTestReport(). Сообщаем на сервер
            // не чаще раза в час, чтобы не заспамить ErrorLog
            reportCaptureProblemThrottled();
            return;
        }
        W2200ScreenAnalyzer.ScreenResult res = W2200ScreenAnalyzer.analyze(screen);
        if (res.chambers.size() > W2200ScreenAnalyzer.MAX_CHAMBERS) {
            // анализатор ограничил список камер (физически их не больше 2);
            // в chambers уже только первые MAX_CHAMBERS, но размер оригинального
            // списка индикаторов был больше — информируем в журнал
            web.WebServer.STATUS.logThrottled("shot-extra-chambers", "WARN",
                    "Определено больше " + W2200ScreenAnalyzer.MAX_CHAMBERS
                    + " «камер» — лишние отброшены (ошибка определения, в w2200_status не пишутся)");
        }
        if (res.chambers.isEmpty()) {
            // окон W2200 на экране нет. У установки может быть и KH7700
            // (Kolinker, у неё ТОЛЬКО ОДНА камера): проверяем тот же снимок
            KH7700ScreenAnalyzer.ScreenResult kh = KH7700ScreenAnalyzer.analyze(screen);
            if (kh.present) {
                // KH7700-цикл отправляет свой статус и скриншот; W2200-статус
                // с пустым списком камер не отправляем, чтобы не смешивать
                // данные двух разных установок
                KH7700ShotSync.process(kh, ID, server, port, serialNo());
                return;
            }
            // …или TTS-100 («Temperature Test», ДВЕ камеры: панель первой
            // сверху, второй снизу; состояние — по строке сообщения каждой
            // панели: Soaking/Measure/Position = работа, Test complete/Idle =
            // тест завершён/простой, Error = ошибка -> чат и лог)
            TTSScreenAnalyzer.ScreenResult tts = TTSScreenAnalyzer.analyze(screen);
            if (tts.present) {
                TTSShotSync.process(tts, ID, server, port, serialNo());
                return;
            }
            // окон нет ни у W2200, ни у KH7700, ни у TTS-100 (ПО камеры не
            // запущено) — это тоже полезное состояние, отправляем «нет данных»
            web.WebServer.STATUS.logThrottled("shot-nowindows", "INFO",
                    "Окна W2200/KH7700/TTS-100 на экране не найдены (ПО камеры не запущено?)");
        }
        long now = System.currentTimeMillis();
        SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yy HH:mm:ss");
        String serial = serialNo();

        // 2) контроль температур по каждой камере + сборка статуса
        ArrayList statusRows = new ArrayList();
        boolean anyWarning = false;
        boolean anyError = false;
        for (int i = 0; i < res.chambers.size(); i++) {
            W2200ScreenAnalyzer.ChamberInfo ci = (W2200ScreenAnalyzer.ChamberInfo) res.chambers.get(i);
            String state = ci.running ? "RUN" : "STOP";
            String alarm = "OK";
            if (ci.running && ci.hasTemps()) {
                double diff = Math.abs(ci.setTemp - ci.actualTemp);
                Integer key = Integer.valueOf(ci.chamber);
                DeviationState st = (DeviationState) DEVIATION_STATE.get(key);
                if (st == null) {
                    st = new DeviationState();
                    DEVIATION_STATE.put(key, st);
                }
                if (diff > dt) {
                    if (st.sinceMs == 0) {
                        st.sinceMs = now;
                    }
                    long heldMin = (now - st.sinceMs) / 60000L;
                    if (heldMin >= errMin) {
                        alarm = "ERROR";
                        anyError = true;
                        String msg = "Ошибка выхода камеры " + ci.chamber
                                + " на температуру: |Set(" + ci.setTemp + ") - Actual("
                                + ci.actualTemp + ")| = " + Math.round(diff * 10) / 10.0
                                + " °C > " + dt + " °C уже " + heldMin + " мин "
                                + "(порог " + errMin + " мин)";
                        sendOnce(key, LAST_ERR_MS, ERR_REPEAT_MS, msg, true);
                    } else if (heldMin >= deltaMin) {
                        alarm = "WARNING";
                        anyWarning = true;
                        String msg = "Внимание (warning): проблема с установкой температуры в камере "
                                + ci.chamber + ": |Set(" + ci.setTemp + ") - Actual("
                                + ci.actualTemp + ")| = " + Math.round(diff * 10) / 10.0
                                + " °C > " + dt + " °C уже " + heldMin + " мин "
                                + "(порог " + deltaMin + " мин)";
                        sendOnce(key, LAST_WARN_MS, WARN_REPEAT_MS, msg, false);
                    }
                } else {
                    // температура вышла в допуск — сброс счётчика, снимаем alarm
                    if (st.sinceMs != 0) {
                        st.sinceMs = 0;
                        web.WebServer.STATUS.log("INFO", "Камера " + ci.chamber
                                + ": температура вернулась в допуск (|Set-Actual| = "
                                + Math.round(diff * 10) / 10.0 + " °C)",
                                "Chamber " + ci.chamber + ": temperature back in tolerance");
                    }
                }
            } else if (!ci.running) {
                // камера остановлена — контроль температур не ведём
                DeviationState st = (DeviationState) DEVIATION_STATE.get(Integer.valueOf(ci.chamber));
                if (st != null) {
                    st.sinceMs = 0;
                }
            }
            // строка статуса камеры для сервера
            HashMap row = new HashMap();
            row.put("Camera", String.valueOf(ci.chamber));
            row.put("Status", state);
            row.put("Set", ci.setText == null ? "" : ci.setText);
            row.put("Actual", ci.actualText == null ? "" : ci.actualText);
            row.put("SetTemp", Double.isNaN(ci.setTemp) ? "" : String.valueOf(ci.setTemp));
            row.put("ActualTemp", Double.isNaN(ci.actualTemp) ? "" : String.valueOf(ci.actualTemp));
            row.put("Alarm", alarm);
            row.put("DateTime", fmt.format(new Date(now)));
            statusRows.add(row);
        }

        // снимок состояния для web-страницы клиента (публикация volatile-ссылкой)
        lastChambers = new ArrayList(statusRows);
        lastCycleMs = now;
        lastCycleTime = fmt.format(new Date(now));

        // 3) отправка состояния на сервер (каждый цикл)
        HashMap status = new HashMap();
        status.put("ID", ID);
        status.put("IP", utyl.getIPLocal());
        status.put("Serial", serial);
        status.put("Type", "Sync");
        status.put("DateTime", fmt.format(new Date(now)));
        status.put("ScreenW", String.valueOf(res.width));
        status.put("ScreenH", String.valueOf(res.height));
        status.put("Chambers", statusRows);
        status.put("HasWarning", anyWarning ? "1" : "0");
        status.put("HasError", anyError ? "1" : "0");
        if (sendMap(status, "UploadScreenShot")) {
            lastStatusSentMs = now;
            lastSendNote = "отправлено (" + statusRows.size() + " камер)";
        } else {
            lastSendNote = "не удалось отправить";
        }

        // 4) отправка скриншота (тот же сервлет, ключ ScreenShot)
        if (res.annotatedPng != null && res.annotatedPng.length > 0) {
            // локально сохраняем всегда: web-страница клиента показывает
            // последний скрин даже при недоступности сервера
            lastShot = res.annotatedPng;
            String safeSerial = serial.replaceAll("[^0-9A-Za-z_-]", "");
            HashMap shot = new HashMap();
            shot.put("ID", ID);
            shot.put("IP", utyl.getIPLocal());
            shot.put("Serial", serial);
            shot.put("DateTime", fmt.format(new Date(now)));
            // имя скриншота с серийным номером установки:
            // W2200_76648_20261221_160530.png
            shot.put("FileName", "W2200_" + (safeSerial.length() > 0 ? safeSerial + "_" : "")
                    + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date(now)) + ".png");
            shot.put("ScreenShot", res.annotatedPng);
            if (sendMap(shot, "UploadScreenShot")) {
                lastShotSentMs = now;
                lastShotNote = "отправлен (" + (res.annotatedPng.length / 1024) + " КБ)";
                web.WebServer.STATUS.log("INFO", "Скриншот W2200 отправлен ("
                        + (res.annotatedPng.length / 1024) + " КБ, камер: " + res.chambers.size() + ")",
                        "W2200 screenshot sent (" + (res.annotatedPng.length / 1024) + " KB, chambers: "
                        + res.chambers.size() + ")");
            } else {
                lastShotNote = "не удалось отправить";
                web.WebServer.STATUS.logThrottled("shot-send-fail", "ERROR",
                        "Не удалось отправить скриншот W2200 на сервер");
            }
        }

        // 5) СООБЩЕНИЯ на экране W2200 (модальные диалоги) -> чат/журнал
        //    (ErrorLog_Servlet -> ящик warning/error + ПОЧТА). В письме:
        //    серийный номер установки + КАМЕРА + ТЕКСТ сообщения +
        //    дата/время + имя файла данных (+.MDB, из заголовка окна).
        //    Уровни: «Unable to reach temperature» (диалог «Chamber Timeout»,
        //    кнопки Retry/Cancel — камера не выходит на температуру) ->
        //    (error); «Run stopped by operator» (тест остановлен оператором)
        //    и прочие («Run Finished …» — тест завершён) -> (warning).
        //    Троттлинг: одно и то же сообщение камеры не повторяется, пока
        //    висит на экране; исчезло и появилось снова — отправится заново.
        java.util.HashSet seenChambers = new java.util.HashSet();
        for (int i = 0; i < res.messages.size(); i++) {
            W2200ScreenAnalyzer.ScreenMessage sm
                    = (W2200ScreenAnalyzer.ScreenMessage) res.messages.get(i);
            if (sm.text == null || sm.text.trim().length() < 3) {
                continue;
            }
            String text = sm.text.trim();
            Integer key = Integer.valueOf(sm.chamber);
            seenChambers.add(key);
            if (text.equals(LAST_MSG_TEXT.get(key))) {
                continue; // уже отправляли: то же сообщение висит на экране
            }
            LAST_MSG_TEXT.put(key, text);
            boolean isErr = sm.severity == W2200ScreenAnalyzer.SEV_ERROR;
            String filePart = (res.dataFile != null && res.dataFile.length() > 0)
                    ? res.dataFile + ".MDB" : "файл не распознан";
            String marker = isErr ? "(error)" : "(warning)";
            String where = sm.chamber > 0 ? " (камера " + sm.chamber + ")" : "";
            String msg = "Установка №" + (serial.length() > 0 ? serial : "?")
                    + " " + marker + ": сообщение на экране W2200" + where
                    + ": \"" + text + "\", файл " + filePart + ", " + fmt.format(new Date(now));
            try {
                new utyl().SendError(msg);
            } catch (Throwable ex) {
                System.err.println("[ScreenShotSync] message send failed: " + ex);
            }
            web.WebServer.STATUS.log(isErr ? "ERROR" : "WARN",
                    "Сообщение на экране W2200" + where + ": " + text
                    + " (файл " + filePart + ")", "W2200 screen message" + where + ": " + text);
            lastMessageSent = text;
        }
        // сообщения исчезли с экрана — забываем; появятся снова — отправятся
        java.util.Iterator seenIter = LAST_MSG_TEXT.keySet().iterator();
        while (seenIter.hasNext()) {
            if (!seenChambers.contains(seenIter.next())) {
                seenIter.remove();
            }
        }

        // 6) локальный журнал кратко
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < statusRows.size(); i++) {
            HashMap row = (HashMap) statusRows.get(i);
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append("камера ").append(row.get("Camera"))
                    .append(": ").append("RUN".equals(row.get("Status")) ? "работаем" : "стоим");
            if (row.get("Set") != null && !"".equals(row.get("Set"))) {
                sb.append(", Set ").append(row.get("Set")).append(", Actual ").append(row.get("Actual"));
            }
            if (!"OK".equals(row.get("Alarm"))) {
                sb.append(" [").append(row.get("Alarm")).append("]");
            }
        }
        if (sb.length() > 0) {
            web.WebServer.STATUS.logVerbose("INFO", "Скриншот W2200: " + sb);
        }
    }

    /** Отправка HashMap на сервлет; true при положительном ответе. */
    private boolean sendMap(HashMap data, String servlet) {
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
            System.err.println("[ScreenShotSync] send to " + servlet + " failed: " + ex);
            return false;
        }
    }

    /**
     * Отправляет сообщение на сервер не чаще повтора. Error уходит через
     * SendError (ErrorLog), warning — тоже через SendError, но с «warning»
     * в тексте (MailBoxes на сервере классифицирует по тексту).
     */
    private void sendOnce(Integer camera, HashMap lastMap, long repeatMs, String msg, boolean error) {
        Long last = (Long) lastMap.get(camera);
        long now = System.currentTimeMillis();
        if (last != null && now - last.longValue() < repeatMs) {
            return; // уже отправляли недавно
        }
        lastMap.put(camera, Long.valueOf(now));
        try {
            new utyl().SendError(msg);
        } catch (Throwable ex) {
            System.err.println("[ScreenShotSync] warning/error send failed: " + ex);
        }
        web.WebServer.STATUS.log(error ? "ERROR" : "WARN", msg, msg);
    }

    /**
     * Серийный номер установки: Sync.config «Serial#» (OptionsSync),
     * запасной источник — RegSettings.json (LocalRegSettings, ключ Serial).
     */
    static String serialNo() {
        try {
            Object s = OptionsSync.getConfig().get("Serial#");
            if (s != null && s.toString().trim().length() > 0) {
                return s.toString().trim();
            }
        } catch (Throwable ignore) {
        }
        try {
            String s = LocalRegSettings.getValue("Serial");
            if (s != null && s.trim().length() > 0) {
                return s.trim();
            }
        } catch (Throwable ignore) {
        }
        return "";
    }

    /** Текст последнего отправленного сообщения экрана (null — сообщения нет). */
    public static String lastMessageSent() {
        return lastMessageSent;
    }

    /** Целочисленная опция с значением по умолчанию. */
    private static int optInt(HashMap options, String key, int def) {
        try {
            return Integer.parseInt(String.valueOf(options.get(key)).trim());
        } catch (Exception ex) {
            return def;
        }
    }

    /** Состояние отклонения температуры одной камеры. */
    private static class DeviationState {
        /** Момент, с которого |Set-Actual| > dt (0 — отклонения нет). */
        long sinceMs = 0;
    }

    /** Время последней успешной отправки статуса (для web-страницы клиента). */
    public static long lastStatusSentMs() {
        return lastStatusSentMs;
    }

    /** Время последней успешной отправки скриншота. */
    public static long lastShotSentMs() {
        return lastShotSentMs;
    }

    /** Состояние камер последнего цикла (для web-страницы клиента). */
    public static ArrayList lastChambers() {
        return lastChambers;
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

    /** Результат последней отправки состояния на сервер. */
    public static String lastSendNote() {
        return lastSendNote;
    }

    /** Результат последней отправки скриншота на сервер. */
    public static String lastShotNote() {
        return lastShotNote;
    }
}
