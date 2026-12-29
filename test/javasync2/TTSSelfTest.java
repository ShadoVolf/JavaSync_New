package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка анализатора TTS-100 на РЕАЛЬНЫХ скриншотах станции
 * (контрольные кадры в test/data):
 *
 *   TTS100-active_1.JPG — окно «Temperature Test - [Production Test]»:
 *     камера 1 (верхняя панель) работает, статус «Soaking.... Soak time
 *     left: 214», температура 79.98; камера 2 (нижняя) — «Idle» (стоит),
 *     температура 24.58.
 *   TTS100_title_only.png — СИНТЕТИЧЕСКИЙ контрольный кадр (титульная
 *     полоса реального кадра TTS100-active_1.JPG, ниже — светлый фон):
 *     окно видно ТОЛЬКО по титулу «Temperature Test», панелей камер нет
 *     — обе камеры «Стоим (камеры не видны)» (NOT_VISIBLE, Status=STOP).
 *   W5250S_RUN_Measuring.png — негатив: Saunders W-5250S в режиме
 *     измерения (кромки таблиц ПОХОЖИ на статус-боксы TTS, но титула
 *     «Temperature Test» нет — окном TTS-100 не считается).
 *   W2200_Setup_M_Type_27.png — негатив: W2200 под WinXP (Luna) с тёмным
 *     титулом окна и белым текстом.
 *
 * Окно TTS-100 определяется по титулу; панели камер дают состояние
 * (RUN/IDLE/ERROR), без панелей — NOT_VISIBLE «Стоим (камеры не видны)».
 *
 * Аргументы (необязательные): [0] кадр [1] путь для аннотированного PNG —
 * прогон одного снимка с печатью; без аргументов — все контрольные кадры
 * с полной проверкой ожиданий.
 */
public class TTSSelfTest {

    static int failed = 0;

    public static void main(String[] args) throws Exception {
        if (args.length >= 1) {
            BufferedImage img = ImageIO.read(new File(args[0]));
            TTSScreenAnalyzer.ScreenResult r = TTSScreenAnalyzer.analyze(img);
            print(r);
            if (args.length >= 2 && r.annotatedPng != null && r.annotatedPng.length > 0) {
                FileOutputStream fos = new FileOutputStream(args[1]);
                fos.write(r.annotatedPng);
                fos.close();
                System.out.println("annotated -> " + args[1]
                        + " (" + r.annotatedPng.length + " bytes)");
            }
            return;
        }
        checkActive();
        checkTitleOnly();
        checkNegative("test/data/W5250S_RUN_Measuring.png");
        checkNegative("test/data/W2200_Setup_M_Type_27.png");
        System.out.println(failed == 0 ? "TTS SELFTEST OK" : "TTS SELFTEST FAIL (" + failed + ")");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** 1) реальный кадр: две панели камер, RUN + IDLE. */
    static void checkActive() throws Exception {
        System.out.println("===== test/data/TTS100-active_1.JPG");
        BufferedImage img = ImageIO.read(new File("test/data/TTS100-active_1.JPG"));
        TTSScreenAnalyzer.ScreenResult r = TTSScreenAnalyzer.analyze(img);
        print(r);
        expect("present", true, r.present);
        expect("камер", 2, r.cameras.size());
        if (r.cameras.size() != 2) {
            return;
        }
        TTSScreenAnalyzer.CameraInfo c1 = (TTSScreenAnalyzer.CameraInfo) r.cameras.get(0);
        TTSScreenAnalyzer.CameraInfo c2 = (TTSScreenAnalyzer.CameraInfo) r.cameras.get(1);
        expect("камера 1 номер", 1, c1.camera);
        expect("камера 2 номер", 2, c2.camera);
        expect("камера 1 NOT_VISIBLE", false, c1.notVisible);
        expect("камера 2 NOT_VISIBLE", false, c2.notVisible);
        expect("камера 1 состояние", TTSScreenAnalyzer.STATE_RUN, c1.state);
        boolean m1 = c1.message != null && c1.message.toLowerCase().indexOf("oaking") >= 0;
        System.out.println("  камера 1 сообщение " + (m1 ? "OK" : "FAIL: " + c1.message));
        if (!m1) {
            failed++;
        }
        expect("камера 1 температура 79.98", true,
                !Double.isNaN(c1.tempValue) && Math.abs(c1.tempValue - 79.98) < 0.005);
        expect("камера 2 состояние", TTSScreenAnalyzer.STATE_IDLE, c2.state);
        boolean m2 = c2.message != null && c2.message.toLowerCase().indexOf("idle") >= 0;
        System.out.println("  камера 2 сообщение " + (m2 ? "OK" : "FAIL: " + c2.message));
        if (!m2) {
            failed++;
        }
        expect("камера 2 температура 24.58", true,
                !Double.isNaN(c2.tempValue) && Math.abs(c2.tempValue - 24.58) < 0.005);
        expect("аннотация", true,
                r.annotatedPng != null && r.annotatedPng.length > 0);
    }

    /** 2) окно видно только по титулу: обе камеры «Стоим (не видны)». */
    static void checkTitleOnly() throws Exception {
        System.out.println("===== test/data/TTS100_title_only.png");
        BufferedImage img = ImageIO.read(new File("test/data/TTS100_title_only.png"));
        TTSScreenAnalyzer.ScreenResult r = TTSScreenAnalyzer.analyze(img);
        print(r);
        expect("present", true, r.present);
        expect("рамка титула найдена", true, r.frameW > 0);
        expect("камер", 2, r.cameras.size());
        if (r.cameras.size() != 2) {
            return;
        }
        for (int i = 0; i < 2; i++) {
            TTSScreenAnalyzer.CameraInfo ci =
                    (TTSScreenAnalyzer.CameraInfo) r.cameras.get(i);
            expect("камера " + (i + 1) + " номер", i + 1, ci.camera);
            expect("камера " + (i + 1) + " NOT_VISIBLE", true, ci.notVisible);
            expect("камера " + (i + 1) + " состояние",
                    TTSScreenAnalyzer.STATE_NOT_VISIBLE, ci.state);
            boolean m = ci.message != null && ci.message.indexOf("не видна") >= 0;
            System.out.println("  камера " + (i + 1) + " сообщение "
                    + (m ? "OK" : "FAIL: " + ci.message));
            if (!m) {
                failed++;
            }
            expect("камера " + (i + 1) + " температура пустая", true,
                    ci.tempText == null && Double.isNaN(ci.tempValue));
        }
        expect("аннотация", true,
                r.annotatedPng != null && r.annotatedPng.length > 0);
    }

    /** 3) негатив: чужое окно НЕ должно распознаваться как TTS-100. */
    static void checkNegative(String path) throws Exception {
        System.out.println("===== " + path + " (негатив)");
        File f = new File(path);
        if (!f.isFile()) {
            System.out.println("  ФАЙЛ НЕ НАЙДЕН — пропущено");
            failed++;
            return;
        }
        BufferedImage img = ImageIO.read(f);
        TTSScreenAnalyzer.ScreenResult r = TTSScreenAnalyzer.analyze(img);
        print(r);
        expect("present", false, r.present);
        expect("камер", 0, r.cameras.size());
    }

    static void expect(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        System.out.println("  " + what + " " + (ok ? "OK" : "FAIL: '" + actual
                + "' ожидалось '" + expected + "'"));
        if (!ok) {
            failed++;
        }
    }

    static void print(TTSScreenAnalyzer.ScreenResult r) {
        System.out.println("present=" + r.present + " cameras=" + r.cameras.size()
                + (r.frameW > 0 ? " титул=(" + r.frameX + "," + r.frameY
                + " " + r.frameW + "x" + r.frameH + ")" : ""));
        for (int i = 0; i < r.cameras.size(); i++) {
            TTSScreenAnalyzer.CameraInfo ci = (TTSScreenAnalyzer.CameraInfo) r.cameras.get(i);
            System.out.println("  CAMERA " + ci.camera + ": state=" + ci.state
                    + (ci.notVisible ? " (не видна)" : "")
                    + " msg=" + ci.message
                    + " temp=" + ci.tempText + " (" + ci.tempValue + ")");
        }
        System.out.println("annotatedPng: "
                + (r.annotatedPng == null ? "null" : r.annotatedPng.length + " bytes"));
    }
}
