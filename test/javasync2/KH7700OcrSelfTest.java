package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка OCR KH7700 на реальных скриншотах станции (контрольные
 * кадры в test/data):
 *
 *   KH7700_ACTIVE.png — измерение идёт, окно «KH7700 -- Chamber 1»,
 *     Chamber temperature -4.99 C, файл данных 211226-q;
 *   KH7700_PASSIVE.png — окно «KH7700 Automatic Crystal Temperature
 *     Tester» в ожидании, кнопки Abort нет, значений нет;
 *   KH7700_0271_20261225_232128.png — станция 0271 (Win7 Basic, тёмный
 *     титул со светлой «KH7700», 1600x900): сообщение об остановке
 *     камеры — диалог «Process end» (замер завершён): message="Process
 *     end", running=false.
 *
 * Ожидания:
 *   ACTIVE : present=true, running=true, температура -4.99, файл
 *            «211226-q», заголовок «KH7700…» найден;
 *   PASSIVE: present=true, running=false, заголовок найден, значений нет;
 *   0271   : present=true, running=false, сообщение «Process end»,
 *            окно сообщения найдено.
 *
 * Аргументы (необязательные): [0] ACTIVE.png [1] PASSIVE.png [2] 0271.png
 * [3] каталог для аннотированных PNG.
 */
public class KH7700OcrSelfTest {
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        String active = args.length > 0 ? args[0] : "test/data/KH7700_ACTIVE.png";
        String passive = args.length > 1 ? args[1] : "test/data/KH7700_PASSIVE.png";
        String procEnd = args.length > 2 ? args[2] : "test/data/KH7700_0271_20261225_232128.png";
        String outDir = args.length > 3 ? args[3] : "build/selftest";

        System.out.println("=== ACTIVE: " + active);
        BufferedImage ia = ImageIO.read(new File(active));
        KH7700ScreenAnalyzer.ScreenResult ra = KH7700ScreenAnalyzer.analyze(ia);
        print(ra);
        expect("present", true, ra.present);
        expect("running", true, ra.running);
        expect("заголовок найден", true, ra.titleW > 0);
        expect("температура -4.99", true,
                !Double.isNaN(ra.tempValue) && Math.abs(ra.tempValue - (-4.99)) < 0.001);
        expect("файл данных", "211226-q", ra.dataFile);
        expect("аннотация", true, write(ra.annotatedPng,
                new File(outDir, "KH7700_ACTIVE_annotated.png")));

        System.out.println("=== PASSIVE: " + passive);
        BufferedImage ip = ImageIO.read(new File(passive));
        KH7700ScreenAnalyzer.ScreenResult rp = KH7700ScreenAnalyzer.analyze(ip);
        print(rp);
        expect("present", true, rp.present);
        expect("stopped", true, !rp.running);
        expect("заголовок найден", true, rp.titleW > 0);
        expect("температуры нет", true, rp.tempText == null);
        expect("файла нет", true, rp.dataFile == null);
        expect("аннотация", true, write(rp.annotatedPng,
                new File(outDir, "KH7700_PASSIVE_annotated.png")));

        System.out.println("=== PROCESS END (0271): " + procEnd);
        File fp = new File(procEnd);
        if (fp.isFile()) {
            BufferedImage im = ImageIO.read(fp);
            KH7700ScreenAnalyzer.ScreenResult rm = KH7700ScreenAnalyzer.analyze(im);
            print(rm);
            expect("present", true, rm.present);
            expect("stopped (замер завершён)", true, !rm.running);
            expect("заголовок найден (светлый титул 0271)", true, rm.titleW > 0);
            expect("сообщение", "Process end", rm.message);
            expect("окно сообщения найдено", true, rm.msgW > 0);
            expect("аннотация", true, write(rm.annotatedPng,
                    new File(outDir, "KH7700_0271_annotated.png")));
        } else {
            System.out.println("  ФАЙЛ НЕ НАЙДЕН — пропущено");
            failed++;
        }

        System.out.println(failed == 0 ? "KH7700 SELFTEST OK"
                : "KH7700 SELFTEST FAIL (" + failed + ")");
        System.exit(failed == 0 ? 0 : 1);
    }

    static void expect(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        System.out.println("  " + what + " " + (ok ? "OK" : "FAIL: '" + actual
                + "' ожидалось '" + expected + "'"));
        if (!ok) {
            failed++;
        }
    }

    private static void print(KH7700ScreenAnalyzer.ScreenResult r) {
        System.out.println("  present=" + r.present + " running=" + r.running
                + " state=" + r.state());
        System.out.println("  title: box " + r.titleX + "," + r.titleY
                + " " + r.titleW + "x" + r.titleH);
        System.out.println("  abort: box " + r.abortX + "," + r.abortY
                + " " + r.abortW + "x" + r.abortH);
        System.out.println("  message=" + (r.message == null ? "null" : "\"" + r.message + "\"")
                + " (box " + r.msgX + "," + r.msgY + " " + r.msgW + "x" + r.msgH + ")");
        System.out.println("  tempText=" + r.tempText + " tempValue=" + r.tempValue);
        System.out.println("  dataFile=" + r.dataFile);
        System.out.println("  tempBox: " + r.tempBoxX + "," + r.tempBoxY
                + " " + r.tempBoxW + "x" + r.tempBoxH);
        System.out.println("  fileBox: " + r.fileBoxX + "," + r.fileBoxY
                + " " + r.fileBoxW + "x" + r.fileBoxH);
        System.out.println("  annotatedPng: "
                + (r.annotatedPng == null ? "null" : r.annotatedPng.length + " bytes"));
    }

    /** Запись PNG; true при успехе. */
    private static boolean write(byte[] png, File out) throws Exception {
        if (png == null || png.length == 0) {
            System.out.println("  annotated PNG missing for " + out.getName());
            return false;
        }
        out.getParentFile().mkdirs();
        FileOutputStream fos = new FileOutputStream(out);
        fos.write(png);
        fos.close();
        System.out.println("  annotated -> " + out.getPath()
                + " (" + png.length + " bytes)");
        return true;
    }
}
