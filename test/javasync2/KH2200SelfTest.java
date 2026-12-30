package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import javax.imageio.ImageIO;

/**
 * Самопроверка распознавания экрана KH2200 (Kolinker KH2000/KH2200 Ion
 * Etching System — установка ионного травления) на реальном скриншоте
 * станции.
 *
 * Контрольный кадр test/data/KH2200-measure.png (приложен оператором
 * 30.12.2026, 1600x900): РАБОТАЮЩАЯ установка — бордовая шапка окна с
 * белым текстом («Version…», «Production mode», «Etch Process»,
 * «Serial 2200-…»), в полосе шагов процесса (Vacuum, Pre-measure,
 * Cycle 1, …) зелёные полосы прогресса.
 *
 * Ожидания:
 *   - present=true (бордовая шапка: >= 25 подряд строк с >= 600
 *     бордовыми пикселями), state=RUN (зелёная полоса >= 70 px
 *     высотой >= 8 px), рамки шапки и полосы найдены, аннотация есть;
 *   - КАМЕРА ВСЕГДА ОДНА: KH2200ShotSync.statusChambers возвращает
 *     РОВНО одну строку Camera=1 и для RUN, и для STOP (второй камеры
 *     у KH2200 не бывает);
 *   - негативы: на контрольных кадрах W2200/KH7700/TTS-100/W-5250S
 *     окно KH2200 найдено быть не должно (бордовую полосу даёт только
 *     шапка KH2200; бордовый баннер «СООБЩЕНИЕ» W2200 — максимум
 *     9 строк, короче порога).
 *
 * Запуск: java -cp build/test-classes:build/classes javasync2.KH2200SelfTest
 */
public class KH2200SelfTest {

    static int failed = 0;

    public static void main(String[] args) throws Exception {
        // 1) кадр работы: шапка + зелёные полосы прогресса
        System.out.println("===== test/data/KH2200-measure.png (работа)");
        BufferedImage img = ImageIO.read(new File("test/data/KH2200-measure.png"));
        KH2200ScreenAnalyzer.ScreenResult r = KH2200ScreenAnalyzer.analyze(img);
        print(r);
        expect("present", true, r.present);
        expect("running", true, r.running);
        expect("state", KH2200ScreenAnalyzer.STATE_RUN, r.state);
        expect("рамка шапки найдена", true, r.headerW > 0);
        expect("рамка полосы прогресса найдена", true, r.barW > 0);
        expect("аннотация", true,
                r.annotatedPng != null && r.annotatedPng.length > 0);
        if (r.annotatedPng != null && r.annotatedPng.length > 0) {
            File out = new File("build/selftest/KH2200_RUN_annotated.png");
            out.getParentFile().mkdirs();
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(r.annotatedPng);
            fos.close();
            System.out.println("  annotated -> " + out.getPath()
                    + " (" + r.annotatedPng.length + " bytes)");
        }

        // 2) камера ВСЕГДА одна: ровно одна строка Camera=1 (RUN и STOP)
        checkSingleCamera("работа (RUN)", r);
        KH2200ScreenAnalyzer.ScreenResult stop =
                new KH2200ScreenAnalyzer.ScreenResult();
        stop.present = true;
        stop.running = false;
        stop.state = KH2200ScreenAnalyzer.STATE_STOP;
        checkSingleCamera("стоит (STOP)", stop);

        // 3) негативы: чужие окна не должны распознаваться как KH2200
        String[] negatives = {
            "test/data/W2200_RUN_finished_banner_211226.png", // бордовый баннер «СООБЩЕНИЕ»
            "test/data/W2200-error-test.png",
            "test/data/W2200_Setup_M_Type_27.png",
            "test/data/W2200_TIMEOUT_2chambers_211226.jpg",
            "test/data/KH7700_ACTIVE.png",
            "test/data/KH7700_PASSIVE.png",
            "test/data/KH7700_0271_20261225_232128.png",
            "test/data/TTS100-active_1.JPG",
            "test/data/TTS100_title_only.png",
            "test/data/W5250S_RUN_Measuring.png",
            "test/data/W5250S_STOP_Ready.png",
        };
        for (int i = 0; i < negatives.length; i++) {
            System.out.println("===== " + negatives[i] + " (негатив)");
            File f = new File(negatives[i]);
            if (!f.isFile()) {
                System.out.println("  ФАЙЛ НЕ НАЙДЕН — пропущено");
                failed++;
                continue;
            }
            KH2200ScreenAnalyzer.ScreenResult n =
                    KH2200ScreenAnalyzer.analyze(ImageIO.read(f));
            print(n);
            expect("present", false, n.present);
            expect("running", false, n.running);
        }

        System.out.println(failed == 0 ? "KH2200 SELFTEST OK"
                : "KH2200 SELFTEST FAIL (" + failed + ")");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** Строка камеры всегда одна (Camera=1) — у KH2200 один процесс. */
    static void checkSingleCamera(String what, KH2200ScreenAnalyzer.ScreenResult res)
            throws Exception {
        SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yy HH:mm:ss");
        ArrayList chambers = KH2200ShotSync.statusChambers(res, fmt,
                System.currentTimeMillis());
        boolean one = chambers.size() == 1;
        expect(what + ": строк камеры", "1", String.valueOf(chambers.size()));
        if (one) {
            HashMap row = (HashMap) chambers.get(0);
            expect(what + ": Camera", "1", String.valueOf(row.get("Camera")));
            expect(what + ": Status", res.running ? "RUN" : "STOP",
                    String.valueOf(row.get("Status")));
            expect(what + ": Device-строка без второй камеры", true,
                    !chambers.isEmpty() && chambers.size() < 2);
        }
    }

    static void expect(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        System.out.println("  " + what + " " + (ok ? "OK" : "FAIL: '" + actual
                + "' ожидалось '" + expected + "'"));
        if (!ok) {
            failed++;
        }
    }

    static void print(KH2200ScreenAnalyzer.ScreenResult r) {
        System.out.println("present=" + r.present + " running=" + r.running
                + " state=" + r.state + " (" + r.stateRu() + ")");
        System.out.println("  шапка: " + r.headerX + "," + r.headerY
                + " " + r.headerW + "x" + r.headerH);
        System.out.println("  полоса прогресса: " + r.barX + "," + r.barY
                + " " + r.barW + "x" + r.barH);
        System.out.println("  annotatedPng: "
                + (r.annotatedPng == null ? "null" : r.annotatedPng.length + " bytes"));
    }
}
