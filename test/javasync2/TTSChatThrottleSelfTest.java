package javasync2;

/**
 * Самопроверка троттлинга ЧАТА TTS-100 (TTSShotSync.chatSendDecision)
 * на последовательностях состояний камер — без отправки на сервер.
 *
 * Правила (просьба оператора, декабрь 2026):
 *   - RUN («Soaking», «Measuring Parameters») — стандартный режим работы:
 *     в чат НЕ пишем вообще (только журнал);
 *   - IDLE («Test complete», «Idle») — один раз при появлении текста,
 *     дальше игнорируем, пока установка стоит;
 *   - ERROR — один раз при входе в ошибку, до изменения СОСТОЯНИЯ;
 *   - UNKNOWN (мигание распознавания) — чат молчит и фазу не сбрасывает;
 *   - NOT_VISIBLE (панелей камер нет, окно найдено по титулу «Temperature
 *     Test», обе камеры «Стоим (камеры не видны)») — как UNKNOWN: чат
 *     молчит и фазу не сбрасывает.
 *
 * Запуск: java -cp build/classes javasync2.TTSChatThrottleSelfTest
 */
public class TTSChatThrottleSelfTest {

    static int failed = 0;
    static int sent = 0;

    public static void main(String[] args) {
        Integer cam = Integer.valueOf(1);
        TTSShotSync.resetChatState();

        // работа: Soaking / Measuring Parameters — в чат НЕ пишем
        no("RUN Soaking", cam, TTSScreenAnalyzer.STATE_RUN, "Soaking.... Soak time left: N");
        no("RUN Measuring", cam, TTSScreenAnalyzer.STATE_RUN, "Measuring Parameters");
        no("RUN Soaking again", cam, TTSScreenAnalyzer.STATE_RUN, "Soaking.... Soak time left: N");

        // тест завершён: Test complete — ОДИН раз при появлении
        yes("IDLE Test complete", cam, TTSScreenAnalyzer.STATE_IDLE, "Test complete");
        no("IDLE Test complete стоит", cam, TTSScreenAnalyzer.STATE_IDLE, "Test complete");
        no("IDLE Test complete ещё стоит", cam, TTSScreenAnalyzer.STATE_IDLE, "Test complete");

        // Idle — другой текст, «и то и то один раз при появлении»
        yes("IDLE Idle", cam, TTSScreenAnalyzer.STATE_IDLE, "Idle");
        no("IDLE Idle стоит", cam, TTSScreenAnalyzer.STATE_IDLE, "Idle");

        // мигание распознавания IDLE<->UNKNOWN — не спамит чат
        no("UNKNOWN мигание", cam, TTSScreenAnalyzer.STATE_UNKNOWN, "?");
        no("IDLE Idle вернулось", cam, TTSScreenAnalyzer.STATE_IDLE, "Idle");

        // панели камер не видны (окно по титулу «Temperature Test»):
        // чат молчит и фазу не сбрасывает — возврат камер не спамит
        no("NOT_VISIBLE панели скрыты", cam, TTSScreenAnalyzer.STATE_NOT_VISIBLE, "?");
        no("IDLE Idle вернулось после скрытия", cam, TTSScreenAnalyzer.STATE_IDLE, "Idle");
        no("NOT_VISIBLE снова", cam, TTSScreenAnalyzer.STATE_NOT_VISIBLE, "?");
        yes("IDLE новый текст после скрытия", cam, TTSScreenAnalyzer.STATE_IDLE, "Test complete");

        // новый тест: RUN сбросил фазу — следующее завершение уйдёт заново
        no("RUN новый тест", cam, TTSScreenAnalyzer.STATE_RUN, "Soaking.... Soak time left: N");
        yes("IDLE Test complete снова", cam, TTSScreenAnalyzer.STATE_IDLE, "Test complete");

        // ошибка: один раз при входе, смена текста внутри ERROR — не повтор
        yes("ERROR вход", cam, TTSScreenAnalyzer.STATE_ERROR, "Error: door open");
        no("ERROR другой текст", cam, TTSScreenAnalyzer.STATE_ERROR, "Error: overheat");
        no("ERROR тот же", cam, TTSScreenAnalyzer.STATE_ERROR, "Error: overheat");

        // мигание распознавания вокруг ошибки — эпизод не прерывается,
        // возврат в ERROR НЕ отправляется повторно
        no("UNKNOWN после ошибки", cam, TTSScreenAnalyzer.STATE_UNKNOWN, "?");
        no("ERROR снова после UNKNOWN", cam, TTSScreenAnalyzer.STATE_ERROR, "Error: door open");

        // вышли из ошибки в IDLE и вернулись — новое появление, снова в чат
        yes("IDLE после ошибки", cam, TTSScreenAnalyzer.STATE_IDLE, "Test complete");
        yes("ERROR снова после IDLE", cam, TTSScreenAnalyzer.STATE_ERROR, "Error: door open");

        // вторая камера — независимо от первой
        Integer cam2 = Integer.valueOf(2);
        yes("камера 2 IDLE", cam2, TTSScreenAnalyzer.STATE_IDLE, "Test complete");
        no("камера 1 ERROR всё висит", cam, TTSScreenAnalyzer.STATE_ERROR, "Error: door open");
        no("камера 2 RUN", cam2, TTSScreenAnalyzer.STATE_RUN, "Idle");
        yes("камера 2 IDLE снова после сброса", cam2, TTSScreenAnalyzer.STATE_IDLE, "Test complete");

        System.out.println("отправок в чат: " + sent);
        System.out.println(failed == 0 ? "SELFTEST OK" : "SELFTEST FAIL (" + failed + ")");
        System.exit(failed == 0 ? 0 : 1);
    }

    static void yes(String what, Integer cam, String state, String norm) {
        sent++;
        check(what, cam, state, norm, true);
    }

    static void no(String what, Integer cam, String state, String norm) {
        check(what, cam, state, norm, false);
    }

    static void check(String what, Integer cam, String state, String norm, boolean expect) {
        boolean got = TTSShotSync.chatSendDecision(cam, state, norm);
        if (got != expect) {
            failed++;
            System.out.println("FAIL: " + what + " — chatSendDecision=" + got
                    + ", ожидалось " + expect);
        } else {
            System.out.println("OK: " + what + (expect ? " -> в чат" : " -> молчит"));
        }
    }
}
