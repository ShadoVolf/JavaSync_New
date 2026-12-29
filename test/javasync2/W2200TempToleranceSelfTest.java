package javasync2;

import java.util.HashMap;

/**
 * Самопроверка допуска температуры W2200 (ScreenShotSync.tempTolerance,
 * опция W2200TempDT) — БЕЗ анализа экрана и отправки на сервер.
 *
 * Правила (замечание оператора, декабрь 2026: «почему-то берётся 0.1
 * градуса, хотя в настройках задано 1-2 градуса»):
 *   - опция W2200TempDT задаётся В ГРАДУСАХ ЦЕЛЬСИЯ и читается как есть
 *     («1» -> 1.0, «2» -> 2.0) — раньше значение ошибочно делилось на 10
 *     («десятые градуса»: 1 -> 0.1 °C) и warning/error сыпался при
 *     ничтожном расхождении Set/Actual;
 *   - дробное — с точкой («1.5») или с запятой («1,5», русский ввод);
 *   - отсутствующий ключ / пустое значение / мусор — 3.0 °C по умолчанию
 *     (физически то же, что старый дефолт «30 десятых»);
 *   - значение >= 10 °C — физически нереальный допуск для термокамеры
 *     (почти наверняка старая запись в десятых): возвращается как есть
 *     (поведение видно в сообщении, где печатается dt), в журнал уходит
 *     предупреждение переписать опцию в градусах.
 *
 * Запуск: java -cp build/classes javasync2.W2200TempToleranceSelfTest
 * Код возврата 0 — все проверки прошли.
 */
public class W2200TempToleranceSelfTest {

    static int passed = 0, failed = 0;

    public static void main(String[] args) {
        // опции нет — значение по умолчанию 3.0 °C
        eq("нет опции (null)", null, 3.0);
        eq("пустые опции", new HashMap(), 3.0);
        eq("ключ отсутствует", map("Другая", "1"), 3.0);

        // заданные в настройках 1-2 ГРАДУСА читаются как есть
        eq("1 градус", map("W2200TempDT", "1"), 1.0);
        eq("2 градуса", map("W2200TempDT", "2"), 2.0);
        eq("пробелы вокруг", map("W2200TempDT", " 2 "), 2.0);
        eq("дробное с точкой", map("W2200TempDT", "1.5"), 1.5);
        eq("дробное с запятой", map("W2200TempDT", "1,5"), 1.5);

        // мусор / пусто / null-строка — значение по умолчанию
        eq("мусор", map("W2200TempDT", "abc"), 3.0);
        eq("пусто", map("W2200TempDT", ""), 3.0);
        eq("null-строка", map("W2200TempDT", "null"), 3.0);

        // старая запись в десятых (30 = 3.0 °C): возвращается как есть,
        // в журнал уходит предупреждение переписать опцию в градусах
        eq("старая запись 30", map("W2200TempDT", "30"), 30.0);

        // смысл сравнения: |Set-Actual| = 0.5 при допуске 1 °C — В ДОПУСКЕ
        // (раньше допуск ошибочно был 0.1 °C и расхождение считалось
        // отклонением); при допуске 0.5 — уже отклонение; ровно на границе
        // (|Set-Actual| == dt, проверка «diff > dt») — ещё в допуске
        inTolerance(25.0, 24.5, 1.0, true);
        inTolerance(25.0, 24.5, 0.5, true);
        inTolerance(25.0, 24.4, 0.5, false);
        inTolerance(25.0, 24.95, 1.0, true);
        inTolerance(25.0, 23.9, 1.0, false);

        System.out.println(passed + " passed, " + failed + " failed");
        System.out.println(failed == 0 ? "SELFTEST OK" : "SELFTEST FAIL (" + failed + ")");
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** Проверка tempTolerance(options) == ожидание. */
    private static void eq(String title, HashMap options, double expect) {
        double got = ScreenShotSync.tempTolerance(options);
        if (Math.abs(got - expect) < 1e-9) {
            passed++;
            System.out.println("OK   " + title + " -> " + got + " °C");
        } else {
            failed++;
            System.out.println("FAIL " + title + " -> " + got + " °C, ожидалось " + expect + " °C");
        }
    }

    /** Проверка правила отклонения |set-actual| > dt. */
    private static void inTolerance(double set, double actual, double dt, boolean expectOk) {
        boolean ok = Math.abs(set - actual) <= dt;
        String title = "set " + set + " / actual " + actual + " при допуске " + dt + " °C — "
                + (expectOk ? "в допуске" : "отклонение");
        if (ok == expectOk) {
            passed++;
            System.out.println("OK   " + title);
        } else {
            failed++;
            System.out.println("FAIL " + title + ", получено " + (ok ? "в допуске" : "отклонение"));
        }
    }

    private static HashMap map(String key, String value) {
        HashMap m = new HashMap();
        m.put(key, value);
        return m;
    }
}
