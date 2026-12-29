package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка OCR KH7700 на реальных скриншотах станции.
 *
 * По умолчанию берутся файлы test/data/KH7700_ACTIVE.png и
 * test/data/KH7700_PASSIVE.png (приложены оператором: ACTIVE — измерение
 * идёт, окно «KH7700 -- Chamber 1», Chamber temperature -4.99 C, файл
 * данных 211226-q; PASSIVE — окно «KH7700 Automatic Crystal Temperature
 * Tester» в ожидании, кнопки Abort нет).
 *
 * Аргументы (необязательные): [0] ACTIVE.png [1] PASSIVE.png [2] каталог
 * для аннотированных PNG.
 *
 * Ожидания:
 *   ACTIVE : present=true, running=true, температура -4.99, файл
 *            «211226-q», заголовок «KH7700…» найден;
 *   PASSIVE: present=true, running=false, заголовок найден, значений нет.
 */
public class KH7700OcrSelfTest {
    public static void main(String[] args) throws Exception {
        String active = args.length > 0 ? args[0] : "test/data/KH7700_ACTIVE.png";
        String passive = args.length > 1 ? args[1] : "test/data/KH7700_PASSIVE.png";
        String outDir = args.length > 2 ? args[2] : "build/selftest";

        boolean ok = true;

        System.out.println("=== ACTIVE: " + active);
        BufferedImage ia = ImageIO.read(new File(active));
        KH7700ScreenAnalyzer.ScreenResult ra = KH7700ScreenAnalyzer.analyze(ia);
        print(ra);
        ok &= ra.present;
        ok &= ra.running;
        ok &= ra.titleW > 0;
        if (!Double.isNaN(ra.tempValue)) {
            ok &= Math.abs(ra.tempValue - (-4.99)) < 0.001;
        } else {
            System.out.println("  temperature NOT recognized");
            ok = false;
        }
        ok &= "211226-q".equals(ra.dataFile);
        ok &= write(ra.annotatedPng, new File(outDir, "KH7700_ACTIVE_annotated.png"));

        System.out.println("=== PASSIVE: " + passive);
        BufferedImage ip = ImageIO.read(new File(passive));
        KH7700ScreenAnalyzer.ScreenResult rp = KH7700ScreenAnalyzer.analyze(ip);
        print(rp);
        ok &= rp.present;
        ok &= !rp.running;
        ok &= rp.titleW > 0;
        ok &= rp.tempText == null;
        ok &= rp.dataFile == null;
        ok &= write(rp.annotatedPng, new File(outDir, "KH7700_PASSIVE_annotated.png"));

        System.out.println(ok ? "KH7700 SELFTEST OK" : "KH7700 SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }

    private static void print(KH7700ScreenAnalyzer.ScreenResult r) {
        System.out.println("  present=" + r.present + " running=" + r.running
                + " state=" + r.state());
        System.out.println("  title: box " + r.titleX + "," + r.titleY
                + " " + r.titleW + "x" + r.titleH);
        System.out.println("  abort: box " + r.abortX + "," + r.abortY
                + " " + r.abortW + "x" + r.abortH);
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
