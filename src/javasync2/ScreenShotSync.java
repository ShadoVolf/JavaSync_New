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
 *      Если и TTS-100 нет — окно W-5250S (Saunders W-5250S Plater —
 *      установка напыления/измерения кристаллов; признак — надпись
 *      «W-5250S» в футере окна): W5250ScreenAnalyzer определяет
 *      старт/стоп по строке статуса окна («Ready» — стоит,
 *      «Measuring…»/«Plating…»/другое — работа; другие параметры
 *      не снимаются); отправку ведёт W5250ShotSync (Device=W5250).
 *   3. Скриншот аннотируется (рамки + подписи статуса и температур).
 *   4. Состояние камер и скриншот отправляются на сервер (сервлет
 *      UploadScreenShot): сервер показывает их в модуле состояния
 *      установки и её дашборде.
 *   5. Контроль выхода на температуру (только для работающих камер W2200):
 *      если |Set - Actual| > dt (опция W2200TempDT, в ГРАДУСАХ) дольше
 *      deltaTime (опция, мин) —
 *      WARNING «Проблема с установкой температуры в камере»; если
 *      дольше ErrorTime (опция, мин) — ERROR «Камера не выходит на
 *      заданную температуру». Сообщения уходят через ErrorLog_Servlet
 *      (на сервере попадают в ящик warning/error и видны в дашборде)
 *      ОДИН РАЗ на эпизод отклонения: повтор — только после возврата
 *      температуры в допуск; сообщение экрана и ошибка снимка — тоже
 *      один раз при появлении, до изменения (см. doCycle).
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

    /** Отчёт «снимок не удался» отправлен (эпизод активен; 0 — сброшен). */
    private static volatile long lastCaptureReportMs = 0;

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

    /**
     * Снимок экрана не удался (AWTError / headless). Текст расшифровки
     * подготавливает W2200ScreenAnalyzer (awtSelfTestReport): что случилось
     * и как чинить станцию. Лог — каждый цикл (троттлит STATUS), на сервер
     * (чат) — ОДИН РАЗ при появлении проблемы: пока снимки не получаются,
     * повтор не отправляется; успешный снимок сбрасывает эпизод.
     */
    private void reportCaptureProblem() {
        String problem = W2200ScreenAnalyzer.awtSelfTestReport();
        if (problem == null || problem.trim().length() == 0) {
            problem = "Снимок экрана не удался (причина неизвестна — см. журнал клиента).";
        }
        web.WebServer.STATUS.logThrottled("shot-capture-failed", "ERROR",
                "Снимок экрана W2200 не удался: " + problem);
        if (lastCaptureReportMs == 0) {
            lastCaptureReportMs = System.currentTimeMillis();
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
        // Допуск |Set-Actual| — опция W2200TempDT в ГРАДУСАХ ЦЕЛЬСИЯ
        // («1», «2», «1.5», «1,5»; по умолчанию 3.0 °C). Раньше значение
        // ошибочно делилось на 10 («десятые градуса»): при заданных в
        // настройках 1-2 °C фактически сравнение шло с 0.1-0.2 °C, и
        // warning/error «камера не выходит на температуру» срабатывали при
        // ничтожном расхождении (замечание оператора, декабрь 2026).
        double dt = tempTolerance(options);
        int deltaMin = optInt(options, "W2200WarnTimeMin", 10);  // deltaTime, мин
        int errMin = optInt(options, "W2200ErrorTimeMin", 30);   // ErrorTime, мин

        // 1) снимок экрана — один на цикл, общий для W2200 и KH7700
        java.awt.image.BufferedImage screen = W2200ScreenAnalyzer.captureScreen();
        if (screen == null) {
            // сам снимок не удался (AWTError и т.п.): расшифровка — в
            // W2200ScreenAnalyzer.awtSelfTestReport(). Сообщаем на сервер
            // не чаще раза в час, чтобы не заспамить ErrorLog
            reportCaptureProblem();
            return;
        }
        // снимок получен — эпизод «снимок не удался» закончен, при
        // следующем сбое отчёт уйдёт заново (1 раз на эпизод)
        lastCaptureReportMs = 0;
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
            // …или W-5250S (Saunders W-5250S Plater — установка
            // напыления/измерения кристаллов; окно распознаётся по надписи
            // «W-5250S» в футере). Снимается ТОЛЬКО старт/стоп по строке
            // статуса окна («Ready» — стоит, «Measuring…»/«Plating…»/
            // другое сообщение — работа); другие параметры не снимаются
            W5250ScreenAnalyzer.ScreenResult w5250 = W5250ScreenAnalyzer.analyze(screen);
            if (w5250.present) {
                W5250ShotSync.process(w5250, ID, server, port, serialNo());
                return;
            }
            // окон нет ни у W2200, ни у KH7700, ни у TTS-100, ни у W-5250S
            // (ПО камеры не запущено) — это тоже полезное состояние,
            // отправляем «нет данных»
            web.WebServer.STATUS.logThrottled("shot-nowindows", "INFO",
                    "Окна W2200/KH7700/TTS-100/W-5250S на экране не найдены (ПО камеры не запущено?)");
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
                        // ОДИН РАЗ на эпизод: пока отклонение держится —
                        // не повторяем (повторы каждые N минут спамят
                        // чат); повтор будет после возврата в допуск
                        if (!st.errSent) {
                            st.errSent = true;
                            String msg = "Ошибка выхода камеры " + ci.chamber
                                    + " на температуру: |Set(" + ci.setTemp + ") - Actual("
                                    + ci.actualTemp + ")| = " + Math.round(diff * 10) / 10.0
                                    + " °C > " + dt + " °C уже " + heldMin + " мин "
                                    + "(порог " + errMin + " мин)";
                            sendChat(msg, true);
                        }
                    } else if (heldMin >= deltaMin) {
                        alarm = "WARNING";
                        anyWarning = true;
                        if (!st.warnSent) {
                            st.warnSent = true;
                            String msg = "Внимание (warning): проблема с установкой температуры в камере "
                                    + ci.chamber + ": |Set(" + ci.setTemp + ") - Actual("
                                    + ci.actualTemp + ")| = " + Math.round(diff * 10) / 10.0
                                    + " °C > " + dt + " °C уже " + heldMin + " мин "
                                    + "(порог " + deltaMin + " мин)";
                            sendChat(msg, false);
                        }
                    }
                } else {
                    // температура вышла в допуск — сброс счётчика и флагов
                    // отправки (следующее отклонение — новое сообщение),
                    // снимаем alarm
                    if (st.sinceMs != 0) {
                        st.sinceMs = 0;
                        st.warnSent = false;
                        st.errSent = false;
                        web.WebServer.STATUS.log("INFO", "Камера " + ci.chamber
                                + ": температура вернулась в допуск (|Set-Actual| = "
                                + Math.round(diff * 10) / 10.0 + " °C)",
                                "Chamber " + ci.chamber + ": temperature back in tolerance");
                    }
                }
            } else if (!ci.running) {
                // камера остановлена — контроль температур не ведём;
                // флаги сбрасываем: следующее отклонение после запуска —
                // новое сообщение
                DeviationState st = (DeviationState) DEVIATION_STATE.get(Integer.valueOf(ci.chamber));
                if (st != null) {
                    st.sinceMs = 0;
                    st.warnSent = false;
                    st.errSent = false;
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

        // 5) сообщение на экране W2200 -> предупреждение на сервер
        //    (ErrorLog_Servlet -> ящик app_warning + ПОЧТА со статусом warning).
        //    В письме: серийный номер установки + ТЕКСТ сообщения +
        //    дата/время + имя файла установки (+.MDB, из заголовка окна —
        //    левый верхний угол, рядом с иконкой; у двух камер файлы свои).
        //    Троттлинг: ОДИН РАЗ при появлении текста, дальше игнорируем
        //    ДО ИЗМЕНЕНИЯ текста — то же сообщение (например «Unable to
        //    reach temperature.» после Retry) повторно не отправляется,
        //    пока не появится ДРУГОЙ текст (даты/времени в тексте хватает,
        //    чтобы новые события отличались).
        if (res.message != null && res.message.trim().length() >= 3) {
            String text = res.message.trim();
            if (!text.equals(lastMessageSent)) {
                lastMessageSent = text;
                String filePart = setupFilesPart(res);
                String msg = "Установка №" + (serial.length() > 0 ? serial : "?")
                        + " (warning): сообщение на экране W2200: \"" + text
                        + "\", файл установки " + filePart + ", " + fmt.format(new Date(now));
                try {
                    new utyl().SendError(msg);
                } catch (Throwable ex) {
                    System.err.println("[ScreenShotSync] message send failed: " + ex);
                }
                web.WebServer.STATUS.log("WARN", "Сообщение на экране W2200: " + text
                        + " (файл установки " + filePart + ")", "W2200 screen message: " + text);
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
     * Часть сообщения про файл(ы) установки: у каждого окна камеры своё имя
     * из заголовка (левый верхний угол, рядом с иконкой приложения). Одна
     * камера — «211226.MDB»; две — «211226-5ch1.MDB (камера 1), 211226-2ch2.MDB
     * (камера 2)»; не распознано — «файл не распознан».
     */
    static String setupFilesPart(W2200ScreenAnalyzer.ScreenResult res) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < res.chambers.size(); i++) {
            W2200ScreenAnalyzer.ChamberInfo ci = (W2200ScreenAnalyzer.ChamberInfo) res.chambers.get(i);
            if (ci.setupFile == null || ci.setupFile.length() == 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(ci.setupFile).append(".MDB");
            if (res.chambers.size() > 1) {
                sb.append(" (камера ").append(ci.chamber).append(")");
            }
        }
        return sb.length() > 0 ? sb.toString() : "файл не распознан";
    }

    /**
     * Отправляет сообщение в чат (utyl.SendError -> ErrorLog на сервере;
     * warning — тоже через SendError с «warning»/«(warning)» в тексте —
     * MailBoxes на сервере классифицирует по тексту). Вызывается ОДИН
     * РАЗ при появлении события — троттлинг по времени убран: повторы
     * одного и того же состояния спамят чат.
     */
    private void sendChat(String msg, boolean error) {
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

    /**
     * Текст последнего отправленного в чат сообщения экрана (null — ещё не
     * отправляли). Сброса при исчезновении диалога НЕТ: то же сообщение
     * повторно не отправляется ДО ИЗМЕНЕНИЯ текста.
     */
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

    /**
     * Допуск температуры |Set-Actual| из опции W2200TempDT — В ГРАДУСАХ
     * ЦЕЛЬСИЯ («1», «2», «1.5», «1,5»; по умолчанию 3.0 °C, как раньше
     * физически означал дефолт «30 десятых»).
     *
     * Раньше значение трактовалось как ДЕСЯТЫЕ градуса и делилось на 10
     * (int dtTenth = optInt(...); dt = dtTenth / 10.0): при заданных в
     * настройках 1-2 °C фактически сравнение шло с 0.1-0.2 °C —
     * предупреждение «камера не выходит на температуру» прилетало при
     * ничтожном расхождении (замечание оператора, декабрь 2026). Теперь
     * число читается как есть — в градусах.
     *
     * Значение ≥ 10 °C физически нереально для термокамеры W2200 — это
     * почти наверняка старая запись в десятых (30 = 3.0 °C): в журнал
     * уходит предупреждение переписать опцию в градусах; сравнение при
     * этом ведётся с фактическим (большим) значением, чтобы поведение
     * было предсказуемым и видимым в сообщении (там печатается dt).
     */
    static double tempTolerance(HashMap options) {
        double dt = optDouble(options, "W2200TempDT", 3.0);
        if (dt >= 10.0) {
            web.WebServer.STATUS.logThrottled("tempdt-legacy", "WARN",
                    "Опция W2200TempDT = " + dt + " °C: подозрительно большой допуск "
                    + "(физически камеры держат 1-2 °C). Если это старая запись в десятых "
                    + "градуса (например 30 = 3.0 °C) — перепишите значение в ГРАДУСАХ "
                    + "(W2200TempDT = 3). Сравнение сейчас ведётся с " + dt + " °C");
        }
        return dt;
    }

    /**
     * Вещественная опция с значением по умолчанию: целое («2»), дробное с
     * точкой («1.5») и с запятой («1,5», русский ввод) — одно и то же;
     * отсутствующий ключ, пустое значение или мусор — значение по умолчанию.
     */
    private static double optDouble(HashMap options, String key, double def) {
        try {
            String v = String.valueOf(options.get(key)).trim();
            if (v.length() == 0 || "null".equals(v)) {
                return def;
            }
            return Double.parseDouble(v.replace(',', '.'));
        } catch (Exception ex) {
            return def;
        }
    }

    /** Состояние отклонения температуры одной камеры. */
    private static class DeviationState {
        /** Момент, с которого |Set-Actual| > dt (0 — отклонения нет). */
        long sinceMs = 0;
        /** Отправлено ли предупреждение в ТЕКУЩЕМ эпизоде отклонения. */
        boolean warnSent = false;
        /** Отправлена ли ошибка в ТЕКУЩЕМ эпизоде отклонения. */
        boolean errSent = false;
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
