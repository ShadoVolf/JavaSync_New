package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка OCR W2200 на РЕАЛЬНЫХ скриншотах станции (контрольные
 * снимки в test/data, сняты на установке 76648 в декабре 2026):
 *
 *   W2200_RUN_finished_211226.png — камера работает (красный STOP),
 *     Set/Actual = -60.00 (зелёный минус!), файл установки 211226 из
 *     заголовка (неактивное окно, серый текст), сообщение диалога
 *     «Run Finished 21-Dec-2026 16:05:29...» (кнопка OK).
 *   W2200_RUN_finished_banner_211226.png — работает, -60.00, файл 211226
 *     (АКТИВНОЕ окно — блёклый заголовок, порог 190 не берёт), сообщение
 *     «Run Finished 23-Dec-2026 18:20:54...» (диалог с бордовым баннером
 *     «СООБЩЕНИЕ» и красной рамкой-выделением вокруг текста; жирный шрифт).
 *   W2200_STOP_off_211226.png — камера ОСТАНОВЛЕНА (зелёный START), поля
 *     обведены тёмно-красной рамкой: Set=Off (числа нет), Actual=26.85;
 *     файл 211226; сообщение «Run Stop?ed by Operator 24-Dec-2026
 *     09:47:18...» — вторая «p» скрыта рамкой-выделением, честный «?».
 *   W2200_TIMEOUT_2chambers_211226.jpg — ДВЕ камеры (работают): Set/Actual
 *     -20.00/-16.17 и 85.00/84.98; файлы установки СВОИ у каждого окна:
 *     211226-5ch1 (камера 1) и 211226-2ch2 (камера 2) — имя с буквами;
 *     сообщение «Unable to reach temperature.» (диалог «Chamber Timeout»
 *     с кнопками Retry/Cancel — пары OK нет).
 *
 * Аргументы: [png-путь] [выход-png] — прогон одного снимка (печать +
 * аннотированный PNG); без аргументов — все контрольные снимки с полной
 * проверкой ожиданий.
 */
public class W2200OcrSelfTest {

    static int failed = 0;

    public static void main(String[] args) throws Exception {
        if (args.length >= 1) {
            BufferedImage img = ImageIO.read(new File(args[0]));
            W2200ScreenAnalyzer.ScreenResult r = W2200ScreenAnalyzer.analyze(img);
            print(img, r);
            if (args.length >= 2 && r.annotatedPng != null && r.annotatedPng.length > 0) {
                FileOutputStream fos = new FileOutputStream(args[1]);
                fos.write(r.annotatedPng);
                fos.close();
                System.out.println("annotated -> " + args[1] + " (" + r.annotatedPng.length + " bytes)");
            }
            return;
        }
        String dir = "test/data";
        // 1) работающая камера, сообщение Run Finished, файл 211226
        check(dir + "/W2200_RUN_finished_211226.png",
                new String[]{"-60.00", "-60.00"}, true, "211226",
                "Run Finished 21-Dec-2026 16:05:29", null);
        // 2) то же, активное окно (блёклый заголовок), диалог с баннером
        check(dir + "/W2200_RUN_finished_banner_211226.png",
                new String[]{"-60.00", "-60.00"}, true, "211226",
                "Run Finished 23-Dec-2026 18:20:54", null);
        // 3) остановленная камера: Off + 26.85, рамки полей
        check(dir + "/W2200_STOP_off_211226.png",
                new String[]{"Off", "26.85"}, false, "211226",
                "Run Stop?ed by Operator 24-Dec-2026 09:47:18", null);
        // 4) две камеры, файлы установки с буквами, Chamber Timeout
        check(dir + "/W2200_TIMEOUT_2chambers_211226.jpg",
                new String[]{"-20.00", "-16.17", "85.00", "84.98"}, true, "211226-5ch1",
                "Unable to reach temperature.", new String[]{"211226-5ch1", "211226-2ch2"});
        System.out.println(failed == 0 ? "SELFTEST OK" : "SELFTEST FAIL (" + failed + ")");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** Полный прогон одного снимка с проверкой ожиданий. */
    static void check(String path, String[] temps, boolean running, String dataFile,
            String messageContains, String[] setupFiles) throws Exception {
        System.out.println("===== " + path);
        File f = new File(path);
        if (!f.isFile()) {
            System.out.println("  ФАЙЛ НЕ НАЙДЕН — пропущено");
            failed++;
            return;
        }
        BufferedImage img = ImageIO.read(f);
        W2200ScreenAnalyzer.ScreenResult r = W2200ScreenAnalyzer.analyze(img);
        print(img, r);
        boolean ok = r.chambers.size() == temps.length / 2;
        if (!ok) {
            System.out.println("  FAIL: камер " + r.chambers.size() + ", ожидалось " + temps.length / 2);
            failed++;
            return;
        }
        for (int i = 0; i < r.chambers.size(); i++) {
            W2200ScreenAnalyzer.ChamberInfo ci = (W2200ScreenAnalyzer.ChamberInfo) r.chambers.get(i);
            expect("камера " + ci.chamber + " статус", running ? "Работаем" : "Стоим", ci.statusRu());
            String set = ci.setText == null ? "" : ci.setText;
            String act = ci.actualText == null ? "" : ci.actualText;
            expect("камера " + ci.chamber + " Set", temps[i * 2], set.startsWith(temps[i * 2]) ? temps[i * 2] : set);
            expect("камера " + ci.chamber + " Actual", temps[i * 2 + 1],
                    act.startsWith(temps[i * 2 + 1]) ? temps[i * 2 + 1] : act);
        }
        expect("файл установки (первая камера)", dataFile, r.dataFile);
        if (messageContains != null) {
            boolean mok = r.message != null && r.message.indexOf(messageContains) >= 0;
            System.out.println("  сообщение " + (mok ? "OK" : "FAIL") + ": " + r.message);
            if (!mok) {
                failed++;
            }
        }
        if (setupFiles != null) {
            for (int i = 0; i < setupFiles.length; i++) {
                W2200ScreenAnalyzer.ChamberInfo ci = (W2200ScreenAnalyzer.ChamberInfo) r.chambers.get(i);
                expect("камера " + ci.chamber + " файл установки", setupFiles[i], ci.setupFile);
            }
        }
    }

    static void expect(String what, String expected, String actual) {
        boolean ok = expected.equals(actual);
        System.out.println("  " + what + " " + (ok ? "OK" : "FAIL: '" + actual
                + "' ожидалось '" + expected + "'"));
        if (!ok) {
            failed++;
        }
    }

    static void print(BufferedImage img, W2200ScreenAnalyzer.ScreenResult r) {
        System.out.println("  снимок " + img.getWidth() + "x" + img.getHeight()
                + ", камер: " + r.chambers.size());
        for (int i = 0; i < r.chambers.size(); i++) {
            W2200ScreenAnalyzer.ChamberInfo ci = (W2200ScreenAnalyzer.ChamberInfo) r.chambers.get(i);
            System.out.println("  CAMERA " + ci.chamber + ": " + ci.statusRu()
                    + " Set=" + ci.setText + " (" + ci.setTemp + ")"
                    + " Actual=" + ci.actualText + " (" + ci.actualTemp + ")"
                    + " файл установки=" + ci.setupFile);
        }
        System.out.println("  dataFile=" + r.dataFile);
        System.out.println("  MSG=" + r.message);
        System.out.println("  annotatedPng: " + (r.annotatedPng == null ? "null" : r.annotatedPng.length + " bytes"));
    }
}
