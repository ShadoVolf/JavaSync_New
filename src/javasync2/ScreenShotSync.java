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
 *      Если и W-5250S нет — окно KH2200 (Kolinker KH2000/KH2200 Ion
 *      Etching System — установка ионного травления; признак —
 *      бордовая шапка окна): KH2200ScreenAnalyzer определяет старт/стоп
 *      по зелёным полосам прогресса шагов процесса (установка ОДИН
 *      процесс — камера всегда одна); отправку ведёт KH2200ShotSync
 *      (Device=KH2200).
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
 *      WARNING — один раз на эпизод отклонения (повтор — после возврата
 *      в допуск); ERROR — не чаще раза в 10 минут и максимум 5 раз на
 *      серию (просьба оператора, декабрь 2026: раньше одиночный цикл в
 *      допуске сбрасывал эпизод — при колебании температуры у порога
 *      ошибки летели почти каждым циклом, «спамом каждую минуту»);
 *      серия ошибок сбрасывается только УСТОЙЧИВЫМ возвратом в допуск
 *      (>= 10 мин подряд) или остановкой камеры; сообщение экрана и
 *      ошибка снимка — один раз при появлении, до изменения (см. doCycle).
 *
 * Java 1.6.
 */
public class ScreenShotSync extends Sync {

    /** Блокировка цикла: не даёт наложиться двум итерациям. */
    private static final ClassConstants.CycleLock SCREEN_LOCK
            = new ClassConstants.CycleLock("скриншотов W2200");

    /** Состояние контроля температур по камерам (ключ — номер камеры). */
    private static final HashMap DEVIATION_STATE = new HashMap();

    // ===== Троттлинг ОШИБОК выхода на температуру (просьба оператора,
    // декабрь 2026: «ошибки идут спамом каждую минуту» — температура
    // колеблется у порога dt, одиночный цикл в допуске сбрасывал эпизод,
    // и каждая новая серия отправляла ошибку заново) =====
    /** Минимальный интервал между ОШИБКАМИ выхода на температуру: 10 мин. */
    static final long DEV_ERR_REPEAT_MS = 10L * 60L * 1000L;
    /** Максимум ОШИБОК на одну серию (дальше тишина до устойчивого
     *  возврата в допуск или остановки камеры). */
    static final int DEV_ERR_MAX = 5;
    /** Возврат в допуск считается УСТОЙЧИВЫМ (сбрасывает счётчик ошибок),
     *  если держится 10 минут ПОДРЯД: кратковременный возврат на один
     *  цикл счётчик и интервал не сбрасывает. */
    static final long DEV_ERR_RECOVERY_MS = 10L * 60L * 1000L;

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
            // …или KH2200 (Kolinker KH2000/KH2200 Ion Etching System —
            // установка ионного травления; окно распознаётся по бордовой
            // шапке). У установки ОДИН процесс (камера всегда одна);
            // снимается ТОЛЬКО старт/стоп: работа — есть зелёные полосы
            // прогресса шагов процесса, стоит — их нет
            KH2200ScreenAnalyzer.ScreenResult kh2200 = KH2200ScreenAnalyzer.analyze(screen);
            if (kh2200.present) {
                KH2200ShotSync.process(kh2200, ID, server, port, serialNo());
                return;
            }
            // окон нет ни у W2200, ни у KH7700, ни у TTS-100, ни у W-5250S,
            // ни у KH2200 (ПО камеры не запущено) — это тоже полезное
            // состояние, отправляем «нет данных»
            web.WebServer.STATUS.logThrottled("shot-nowindows", "INFO",
                    "Окна W2200/KH7700/TTS-100/W-5250S/KH2200 на экране не найдены (ПО камеры не запущено?)");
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
                    // вне допуска — таймер устойчивого возврата не копится
                    st.okSinceMs = 0;
                    long heldMin = (now - st.sinceMs) / 60000L;
                    if (heldMin >= errMin) {
                        alarm = "ERROR";
                        anyError = true;
                        // Троттлинг ОШИБОК (просьба оператора, декабрь
                        // 2026): не чаще DEV_ERR_REPEAT_MS (10 мин) и не
                        // более DEV_ERR_MAX (5) на серию; кратковременный
                        // возврат в допуск счётчик НЕ сбрасывает — иначе
                        // при колебании температуры у порога ошибки летят
                        // почти каждым циклом
                        if (errSendDecision(st, now)) {
                            String msg = "Ошибка выхода камеры " + ci.chamber
                                    + " на температуру: |Set(" + ci.setTemp + ") - Actual("
                                    + ci.actualTemp + ")| = " + Math.round(diff * 10) / 10.0
                                    + " °C > " + dt + " °C уже " + heldMin + " мин "
                                    + "(порог " + errMin + " мин; сообщение " + st.errCount
                                    + " из " + DEV_ERR_MAX + ")";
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
                    // температура в допуске: эпизод отклонения закончился
                    // — пороги WARNING/ERROR считаются заново...
                    if (st.sinceMs != 0) {
                        st.sinceMs = 0;
                        st.warnSent = false;
                        web.WebServer.STATUS.log("INFO", "Камера " + ci.chamber
                                + ": температура вернулась в допуск (|Set-Actual| = "
                                + Math.round(diff * 10) / 10.0 + " °C)",
                                "Chamber " + ci.chamber + ": temperature back in tolerance");
                    }
                    // ...а счётчик ОШИБОК сбрасывается только УСТОЙЧИВЫМ
                    // возвратом (>= DEV_ERR_RECOVERY_MS подряд); пока
                    // возврат кратковременный — серия и 10-минутный
                    // интервал продолжают действовать
                    if (okRecoveryStep(st, now)) {
                        web.WebServer.STATUS.log("INFO", "Камера " + ci.chamber
                                + ": температура в допуске уже " + (DEV_ERR_RECOVERY_MS / 60000L)
                                + " мин — счётчик ошибок сброшен (новое отклонение — новая серия)",
                                "Chamber " + ci.chamber + ": in tolerance for "
                                + (DEV_ERR_RECOVERY_MS / 60000L)
                                + " min — error counter reset");
                    }
                }
            } else if (!ci.running) {
                // камера остановлена — контроль температур не ведём;
                // состояния сбрасываем: остановка теста — граница серии
                // ошибок, следующее отклонение после запуска — новое
                // сообщение с чистым счётчиком
                DeviationState st = (DeviationState) DEVIATION_STATE.get(Integer.valueOf(ci.chamber));
                if (st != null) {
                    st.reset();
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

    /** Состояние отклонения температуры одной камеры. */
    static class DeviationState {
        /** Момент, с которого |Set-Actual| > dt (0 — отклонения нет). */
        long sinceMs = 0;
        /** Отправлено ли предупреждение в ТЕКУЩЕМ эпизоде отклонения. */
        boolean warnSent = false;
        /** Время последней отправленной ОШИБКИ (0 — в серии ещё не было). */
        long errLastMs = 0;
        /** Сколько ОШИБОК отправлено в текущей серии (сброс — только
         *  устойчивым возвратом в допуск или остановкой камеры). */
        int errCount = 0;
        /** Момент, с которого температура НЕПРЕРЫВНО в допуске
         *  (0 — вне допуска или серия ошибок уже сброшена). */
        long okSinceMs = 0;

        /** Полный сброс: эпизод и серию ошибок начинаем заново
         *  (устойчивый возврат в допуск / остановка камеры). */
        void reset() {
            sinceMs = 0;
            warnSent = false;
            errLastMs = 0;
            errCount = 0;
            okSinceMs = 0;
        }
    }

    /**
     * Решение об отправке ОШИБКИ выхода на температуру (троттлинг, просьба
     * оператора, декабрь 2026: «ошибки идут спамом каждую минуту»):
     * не чаще DEV_ERR_REPEAT_MS (10 мин) и не более DEV_ERR_MAX (5) на
     * серию; при положительном решении обновляет состояние (счётчик и
     * время последней отправки). Серия сбрасывается только УСТОЙЧИВЫМ
     * возвратом в допуск (okRecoveryStep) или остановкой камеры —
     * кратковременный возврат на один цикл счётчик и интервал НЕ
     * сбрасывает (температура ходит у порога — иначе ошибки летят
     * почти каждым циклом).
     */
    static boolean errSendDecision(DeviationState st, long now) {
        if (st.errCount >= DEV_ERR_MAX) {
            return false;
        }
        if (st.errCount > 0 && now - st.errLastMs < DEV_ERR_REPEAT_MS) {
            return false;
        }
        st.errLastMs = now;
        st.errCount++;
        return true;
    }

    /**
     * Шаг цикла «камера в допуске»: копит время НЕПРЕРЫВНОГО нахождения
     * в допуске; когда оно достигает DEV_ERR_RECOVERY_MS (10 мин) —
     * возврат считается устойчивым, счётчик ошибок сбрасывается (новое
     * отклонение — новая серия из 5). true — сброс в этом шаге. Пока
     * возврат кратковременный, серия ошибок и 10-минутный интервал
     * продолжают действовать (колебания у порога не дают спама).
     */
    static boolean okRecoveryStep(DeviationState st, long now) {
        if (st.errCount == 0) {
            st.okSinceMs = 0;
            return false;
        }
        if (st.okSinceMs == 0) {
            st.okSinceMs = now;
        }
        if (now - st.okSinceMs >= DEV_ERR_RECOVERY_MS) {
            st.errCount = 0;
            st.errLastMs = 0;
            st.okSinceMs = 0;
            return true;
        }
        return false;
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
