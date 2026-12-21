package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка OCR W2200 на реальном скриншоте станции (arg[0] — путь к PNG).
 * Ожидания по контрольному скриншоту 2026-12-21: камера 1 (красный STOP),
 * Set/Actual = -60.00, имя файла данных "211226" из заголовка окна,
 * сообщение диалога "Run Finished 21-Dec-2026 16:05:29...".
 */
public class W2200OcrSelfTest {
    public static void main(String[] args) throws Exception {
        BufferedImage img = ImageIO.read(new File(args[0]));
        W2200ScreenAnalyzer.ScreenResult r = W2200ScreenAnalyzer.analyze(img);
        System.out.println("cameras: " + r.chambers.size());
        for (int i = 0; i < r.chambers.size(); i++) {
            W2200ScreenAnalyzer.ChamberInfo ci = (W2200ScreenAnalyzer.ChamberInfo) r.chambers.get(i);
            System.out.println("  CAMERA " + ci.chamber + ": " + ci.statusRu()
                    + " Set=" + ci.setText + " (" + ci.setTemp + ")"
                    + " Actual=" + ci.actualText + " (" + ci.actualTemp + ")");
        }
        System.out.println("FILE=" + r.dataFile);
        System.out.println("MSG=" + r.message);
        boolean ok = r.chambers.size() >= 1 && r.chambers.size() <= 2;
        if (ok) {
            W2200ScreenAnalyzer.ChamberInfo ci = (W2200ScreenAnalyzer.ChamberInfo) r.chambers.get(0);
            ok = Math.abs(ci.setTemp - (-60.0)) < 0.001
                    && Math.abs(ci.actualTemp - (-60.0)) < 0.001;
        }
        ok = ok && "211226".equals(r.dataFile);
        ok = ok && r.message != null && r.message.indexOf("Finished") >= 0;
        if (r.annotatedPng != null && r.annotatedPng.length > 0) {
            File out = new File(args[1]);
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(r.annotatedPng);
            fos.close();
            System.out.println("annotated -> " + args[1] + " (" + r.annotatedPng.length + " bytes)");
        }
        System.out.println(ok ? "SELFTEST OK" : "SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }
}
