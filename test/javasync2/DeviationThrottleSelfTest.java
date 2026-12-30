package javasync2;

/**
 * Самопроверка троттлинга ОШИБОК выхода камеры W2200 на температуру
 * (ScreenShotSync.errSendDecision / okRecoveryStep) — БЕЗ отправки на
 * сервер: последовательности циклов с подставленным временем.
 *
 * Правила (просьба оператора, декабрь 2026: «ошибки идут спамом каждую
 * минуту» — температура колеблется у порога dt, одиночный цикл в
 * допуске сбрасывал эпизод, и каждая новая серия отправляла ошибку
 * заново):
 *   - ошибка уходит в чат не ЧАЩЕ раза в 10 минут (DEV_ERR_REPEAT_MS);
 *   - максимум 5 ошибок (DEV_ERR_MAX) на одну серию;
 *   - серия сбрасывается только УСТОЙЧИВЫМ возвратом в допуск
 *     (>= 10 мин ПОДРЯД, DEV_ERR_RECOVERY_MS) или остановкой камеры
 *     (reset): кратковременный возврат на один цикл счётчик и интервал
 *     НЕ сбрасывает;
 *   - после сброса новое отклонение сразу отправляет первую ошибку
 *     новой серии.
 *
 * Запуск: java -cp build/test-classes:build/classes javasync2.DeviationThrottleSelfTest
 */
public class DeviationThrottleSelfTest {

    static int failed = 0;
    static int sent = 0;
    static final long MIN = 60L * 1000L;

    public static void main(String[] args) {
        long t0 = 1000000000L; // условное «сейчас» первого цикла

        // ===== A. отклонение держится ПОСТОЯННО: 1-я ошибка сразу по
        // порогу ErrorTime, повторы ровно каждые 10 минут, максимум 5 =====
        ScreenShotSync.DeviationState a = new ScreenShotSync.DeviationState();
        out("A: постоянное отклонение, 1-я ошибка", a, t0, true);
        for (int m = 1; m <= 9; m++) {
            out("A: повтор через " + m + " мин — слишком рано", a, t0 + m * MIN, false);
        }
        for (int k = 2; k <= 5; k++) {
            out("A: ошибка " + k + " из 5 (каждые 10 мин)",
                    a, t0 + (k - 1) * 10L * MIN, true);
        }
        for (int m = 42; m <= 60; m += 18) {
            out("A: максимум 5 достигнут (+" + m + " мин)", a, t0 + m * MIN, false);
        }

        // ===== B. КОЛЕБАНИЕ у порога (исходная жалоба «спам каждую
        // минуту»): циклы по минуте вне/в допуске — кратковременный
        // возврат серию НЕ сбрасывает, ошибка уходит максимум раз в
        // 10 минут, всего не более 5 =====
        ScreenShotSync.DeviationState b = new ScreenShotSync.DeviationState();
        int bLast = -100, bSent = 0;
        for (int m = 0; m <= 60; m++) {
            long now = t0 + m * MIN;
            if (m % 2 == 0) { // чётная минута — вне допуска
                boolean expect = bSent < 5 && m - bLast >= 10;
                out("B: минута " + m + " (вне допуска)", b, now, expect);
                if (expect) {
                    bLast = m;
                    bSent++;
                }
            } else { // нечётная — в допуске одну минуту (колебание)
                in("B: минута " + m + " (в допуске, кратко)", b, now, false);
            }
        }

        // ===== C. после 5 ошибок — тишина; УСТОЙЧИВЫЙ возврат в допуск
        // (10 минут ПОДРЯД) сбрасывает счётчик: новое отклонение — новая
        // серия, первая ошибка уходит сразу =====
        ScreenShotSync.DeviationState c = new ScreenShotSync.DeviationState();
        for (int k = 1; k <= 5; k++) {
            c.errLastMs = t0 + (k - 1) * 10L * MIN; // как будто 5 ошибок ушли
            c.errCount = k;
        }
        out("C: 5 ошибок ушло — дальше тишина", c, t0 + 50 * MIN, false);
        for (int m = 51; m <= 61; m++) {
            in("C: в допуске " + (m - 50) + " мин", c, t0 + m * MIN,
                    m == 61); // сброс ровно на 10-й минуте подряд
        }
        out("C: новое отклонение — 1-я ошибка новой серии", c, t0 + 62 * MIN, true);

        // ===== D. возврат в допуск ПРЕРВАН (5 мин в допуске + снова
        // отклонение + ещё 5 мин): таймер устойчивого возврата копится
        // только ПОДРЯД, сброса нет; 10-минутный интервал от последней
        // ошибки продолжает действовать =====
        ScreenShotSync.DeviationState d = new ScreenShotSync.DeviationState();
        out("D: 1-я ошибка", d, t0, true);
        for (int m = 1; m <= 5; m++) {
            in("D: в допуске " + m + " мин", d, t0 + m * MIN, false);
        }
        out("D: снова вне допуска через 6 мин — рано", d, t0 + 6 * MIN, false);
        for (int m = 7; m <= 11; m++) {
            in("D: опять в допуске " + (m - 6) + " мин", d, t0 + m * MIN, false);
        }
        checkEq("D: счётчик так и не сброшен (в серии 1 ошибка)", d.errCount, 1);
        out("D: через 12 мин от 1-й ошибки — 2-я уходит", d, t0 + 12 * MIN, true);

        // ===== E. остановка камеры (reset) — серия ошибок начинается
        // заново: следующее отклонение сразу уходит в чат =====
        ScreenShotSync.DeviationState e = new ScreenShotSync.DeviationState();
        e.errLastMs = t0;
        e.errCount = 5; // лимит исчерпан
        e.reset();
        out("E: после остановки камеры — новая серия, ошибка сразу",
                e, t0 + 2 * MIN, true);

        // ===== F. граница интервала: ровно 10 минут — можно,
        // на секунду меньше — нельзя =====
        ScreenShotSync.DeviationState f = new ScreenShotSync.DeviationState();
        out("F: 1-я ошибка", f, t0, true);
        out("F: через 10 мин минус секунду — рано",
                f, t0 + ScreenShotSync.DEV_ERR_REPEAT_MS - 1000L, false);
        out("F: ровно через 10 минут — уходит",
                f, t0 + ScreenShotSync.DEV_ERR_REPEAT_MS, true);

        System.out.println("отправок в чат: " + sent);
        System.out.println(failed == 0 ? "SELFTEST OK" : "SELFTEST FAIL (" + failed + ")");
        System.exit(failed == 0 ? 0 : 1);
    }

    /**
     * Шаг цикла «камера ВНЕ допуска, порог ErrorTime достигнут» — решение
     * об отправке ошибки (в реальном цикле перед ним окRecoveryStep не
     * вызывается, а таймер возврата обнуляется — здесь то же).
     */
    static void out(String what, ScreenShotSync.DeviationState st,
                    long now, boolean expectSend) {
        st.okSinceMs = 0; // цикл «вне допуска» обнуляет таймер возврата
        boolean got = ScreenShotSync.errSendDecision(st, now);
        boolean ok = got == expectSend;
        if (!ok) {
            failed++;
        } else if (got) {
            sent++;
        }
        System.out.println((ok ? "OK: " : "FAIL: ") + what
                + (got ? " -> в чат" : " -> молчит")
                + (ok ? "" : " (ожидалось " + (expectSend ? "в чат" : "молчит") + ")"));
    }

    /** Шаг цикла «камера в допуске» — okRecoveryStep: true, если серия
     *  ошибок сброшена устойчивым возвратом. */
    static void in(String what, ScreenShotSync.DeviationState st,
                   long now, boolean expectReset) {
        boolean got = ScreenShotSync.okRecoveryStep(st, now);
        boolean ok = got == expectReset;
        if (!ok) {
            failed++;
        }
        System.out.println((ok ? "OK: " : "FAIL: ") + what
                + (got ? " -> счётчик сброшен" : " -> серия держится")
                + (ok ? "" : " (ожидалось " + (expectReset ? "сброс" : "держится") + ")"));
    }

    static void checkEq(String what, int actual, int expected) {
        boolean ok = actual == expected;
        if (!ok) {
            failed++;
        }
        System.out.println((ok ? "OK: " : "FAIL: ") + what
                + (ok ? "" : " (фактически " + actual + ", ожидалось " + expected + ")"));
    }
}
