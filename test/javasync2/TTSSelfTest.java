package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка OCR TTS-100 на реальном скриншоте станции.
 *
 * По умолчанию берётся test/data/TTS100-active_1.JPG (приложен оператором:
 * окно «Temperature Test - [Production Test]», камера 1 — верхняя панель —
 * работает, статус «Soaking.... Soak time left: 214», температура 79.98;
 * камера 2 — нижняя панель — стоит, статус «Idle», температура 24.58).
 *
 * Аргументы (необязательные): [0] TTS100.JPG [1] каталог для аннотированного
 * PNG.
 *
 * Ожидания: present=true, ровно 2 камеры; камера 1 — RUN, сообщение содержит
 * «Soaking», температура 79.98; камера 2 — IDLE, сообщение «Idle»,
 * температура 24.58.
 */
public class TTSSelfTest {
    public static void main(String[] args) throws Exception {
        String src = args.length > 0 ? args[0] : "test/data/TTS100-active_1.JPG";
        String outDir = args.length > 1 ? args[1] : "build/selftest";

        BufferedImage img = ImageIO.read(new File(src));
        TTSScreenAnalyzer.ScreenResult r = TTSScreenAnalyzer.analyze(img);
        System.out.println("present=" + r.present + " cameras=" + r.cameras.size());
        for (int i = 0; i < r.cameras.size(); i++) {
            TTSScreenAnalyzer.CameraInfo ci = (TTSScreenAnalyzer.CameraInfo) r.cameras.get(i);
            System.out.println("  CAMERA " + ci.camera + ": state=" + ci.state
                    + " msg=" + ci.message
                    + " temp=" + ci.tempText + " (" + ci.tempValue + ")");
        }
        System.out.println("annotatedPng: "
                + (r.annotatedPng == null ? "null" : r.annotatedPng.length + " bytes"));

        boolean ok = r.present && r.cameras.size() == 2;
        if (ok) {
            TTSScreenAnalyzer.CameraInfo c1 = (TTSScreenAnalyzer.CameraInfo) r.cameras.get(0);
            TTSScreenAnalyzer.CameraInfo c2 = (TTSScreenAnalyzer.CameraInfo) r.cameras.get(1);
            ok &= c1.camera == 1 && c2.camera == 2;
            ok &= TTSScreenAnalyzer.STATE_RUN.equals(c1.state);
            ok &= c1.message != null && c1.message.toLowerCase().indexOf("oaking") >= 0;
            ok &= !Double.isNaN(c1.tempValue)
                    && Math.abs(c1.tempValue - 79.98) < 0.005;
            ok &= TTSScreenAnalyzer.STATE_IDLE.equals(c2.state);
            ok &= c2.message != null && c2.message.toLowerCase().indexOf("idle") >= 0;
            ok &= !Double.isNaN(c2.tempValue)
                    && Math.abs(c2.tempValue - 24.58) < 0.005;
        }
        if (r.annotatedPng != null && r.annotatedPng.length > 0) {
            File out = new File(outDir, "TTS100_annotated.png");
            out.getParentFile().mkdirs();
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(r.annotatedPng);
            fos.close();
            System.out.println("annotated -> " + out.getPath()
                    + " (" + r.annotatedPng.length + " bytes)");
        } else {
            ok = false;
        }
        System.out.println(ok ? "TTS SELFTEST OK" : "TTS SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }
}
