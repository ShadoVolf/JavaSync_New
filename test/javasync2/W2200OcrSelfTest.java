package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка OCR W2200 на РЕАЛЬНЫХ скриншотах станций (контрольные
 * снимки в test/data, сняты на установках 76648/72739/87560 в декабре
 * 2026; Setup_M_Type 1 — Win10 rev 8.00, 27 — WinXP rev 6.92).
 *
 * ПРАВИЛА (просьба оператора, декабрь 2026):
 *   - сообщение «Run Finished»/«Run Stopped by Operator» (диалог или
 *     строка статуса) -> камера с этим сообщением СТОИТ, независимо от
 *     состояния кнопки Старт/Стоп;
 *   - если на экране НЕТ сообщения — message=null (на error-test и
 *     Setup_M_Type_27 раньше распознавалось ЛОЖНОЕ сообщение из таблиц).
 *
 *   W2200_RUN_finished_211226.png — Set/Actual -60.00, файл 211226,
 *     сообщение «Run Finished 21-Dec-2026 16:05:29…» (кнопка OK) ->
 *     камера СТОИТ (правило Run Finished).
 *   W2200_RUN_finished_banner_211226.png — то же, активное окно,
 *     диалог с бордовым баннером «СООБЩЕНИЕ» (жирный шрифт):
 *     «Run Finished 23-Dec-2026 18:20:54…» -> камера СТОИТ.
 *   W2200_STOP_off_211226.png — камера остановлена (зелёный START),
 *     Set=Off, Actual=26.85; сообщение «Run Stop?ed by Operator
 *     24-Dec-2026 09:47:18…» (рамка-выделение прячет букву).
 *   W2200_TIMEOUT_2chambers_211226.jpg — ДВЕ камеры: файлы установки
 *     211226-5ch1 и 211226-2ch2; диалог «Chamber Timeout» «Unable to
 *     reach temperature.»; камера 2 СТОИТ — строка статуса её окна
 *     «Run Finished 22-Dec-2026…» (правило Run Finished).
 *   W2200-error-test.png — обе камеры работают, НО сообщения на
 *     экране НЕТ: message=null (таблицы и поля не должны давать
 *     ложных сообщений).
 *   W2200_Setup_M_Type_27.png — WinXP rev 6.92 (Luna: тёмные титулы,
 *     диалоги с тёмными рамками): камера 1 работает, камера 2 стоит
 *     (Off), файла установки нет (заголовок окна другого шрифта).
 *   W2200_72739_20261226_010124.png — обе стоят (Off/Off),
 *     сообщения нет.
 *   W2200_72739_20261226_165937.png — камера 2 разогрета (Set 100.00,
 *     Actual 99.99), сообщение «Run Finished 26-Dec-2026 t6:07:00…»
 *     (жирный шрифт XP) — обе СТОЯТ.
 *   W2200_76648_20261229_120253.png — Win10, файл «2200» у обеих
 *     камер, «Run Finished 29-Dec-2026 12:02:33…» — обе СТОЯТ.
 *   W2200_87560_20261225_012839.png — сообщение «Run Finished
 *     24-Dec-2026 23:45:57…» в окне камеры 2: камера 2 СТОИТ, камера 1
 *     РАБОТАЕТ (Set 60.00/Actual 59.94).
 *   W2200_87560_20261225_032639.png — «Run Finished 25-Dec-2026
 *     03:01:40…» в окне камеры 1 — обе СТОЯТ (файл 2200 у камеры 2).
 *   W2200_87560_20261225_090639.png — обе СТОЯТ по кнопкам (Set 50.00,
 *     25.00); текст диалога читается частично (диалог перекрыт).
 *   W2200_87560_20261229_113101.png — «Run Stopped by Operator
 *     29-Dec-2026 11:30:58…» — обе СТОЯТ.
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
        // 1) сообщение Run Finished -> камера СТОИТ (кнопка была RUN)
        check(dir + "/W2200_RUN_finished_211226.png",
                new String[]{"-60.00", "-60.00"}, new boolean[]{false}, "211226",
                "Run Finished 21-Dec-2026 16:05:29", null);
        // 2) то же с баннером «СООБЩЕНИЕ» (жирный шрифт)
        check(dir + "/W2200_RUN_finished_banner_211226.png",
                new String[]{"-60.00", "-60.00"}, new boolean[]{false}, "211226",
                "Run Finished 23-Dec-2026 18:20:54", null);
        // 3) остановленная камера: Off + 26.85, рамки полей
        check(dir + "/W2200_STOP_off_211226.png",
                new String[]{"Off", "26.85"}, new boolean[]{false}, "211226",
                "by Operator 24-Dec-2026 09:47:18", null);
        // 4) две камеры, Chamber Timeout; камера 2 стоит по строке статуса
        check(dir + "/W2200_TIMEOUT_2chambers_211226.jpg",
                new String[]{"-20.00", "-16.17", "85.00", "84.98"},
                new boolean[]{true, false}, "211226-5ch1",
                "Unable to reach temperature.", new String[]{"211226-5ch1", "211226-2ch2"});
        // 5) сообщения НЕТ — message=null (раньше было ложное)
        check(dir + "/W2200-error-test.png",
                new String[]{"70.00", "69.96", "-60.00", "-59.94"},
                new boolean[]{true, true}, "2200", null, null);
        // 6) WinXP rev 6.92: файла установки нет, сообщения нет
        check(dir + "/W2200_Setup_M_Type_27.png",
                new String[]{"-25.00", "-24.97", "Off", "22.40"},
                new boolean[]{true, false}, null, null, null);
        // 7) обе стоят (Off), сообщения нет
        check(dir + "/W2200_72739_20261226_010124.png",
                new String[]{"Off", "22.42", "Off", "22.36"},
                new boolean[]{false, false}, null, null, null);
        // 8) «Run Finished 26-Dec…» (жирный шрифт XP) — обе стоят
        check(dir + "/W2200_72739_20261226_165937.png",
                new String[]{"Off", "23.76", "100.00", "99.99"},
                new boolean[]{false, false}, null,
                "Run Finished 26-Dec-2026", null);
        // 9) файл «2200» у обеих камер, обе стоят (у камеры 2 поля закрыты
        //    диалогом — Set/Actual не читаются)
        check(dir + "/W2200_76648_20261229_120253.png",
                new String[]{"Off", "23.03", "", ""}, new boolean[]{false, false}, "2200",
                "Run Finished 29-Dec-2026 12:02:33", null);
        // 10) сообщение в окне камеры 2: камера 2 стоит, камера 1 работает
        check(dir + "/W2200_87560_20261225_012839.png",
                new String[]{"60.00", "59.94", "85.00", "85.01"},
                new boolean[]{true, false}, null,
                "Run Finished 24-Dec-2026 23:45:57", null);
        // 11) сообщение в окне камеры 1 — обе стоят
        check(dir + "/W2200_87560_20261225_032639.png",
                new String[]{"85.00", "84.94", "85.00", "85.01"},
                new boolean[]{false, false}, null,
                "Run Finished 25-Dec-2026 03:01:40", null);
        // 12) диалог перекрыт: текст читается частично, статус по кнопкам
        check(dir + "/W2200_87560_20261225_090639.png",
                new String[]{"50.00", "49.95", "25.00", "25.01"},
                new boolean[]{false, true}, null, "", null);
        // 13) «Run Stopped by Operator» — обе стоят
        check(dir + "/W2200_87560_20261229_113101.png",
                new String[]{"Off", "77.80", "25.00", "25.01"},
                new boolean[]{false, false}, null,
                "Run Stopped by Operator 29-Dec-2026 11:30:58", null);
        System.out.println(failed == 0 ? "SELFTEST OK" : "SELFTEST FAIL (" + failed + ")");
        System.exit(failed == 0 ? 0 : 1);
    }

    /**
     * Полный прогон одного снимка с проверкой ожиданий. messageContains:
     * null — сообщение НЕ проверяется; "" — сообщение должно быть НЕ
     * null (текст читается частично); иначе — подстрока в сообщении.
     * Сообщение «Run Finished»/«Run Stopped» переводит свою камеру в
     * СТОИТ независимо от кнопки Старт/Стоп.
     */
    static void check(String path, String[] temps, boolean[] running, String dataFile,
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
            expect("камера " + ci.chamber + " статус",
                    running[i] ? "Работаем" : "Стоим", ci.statusRu());
            String set = ci.setText == null ? "" : ci.setText;
            String act = ci.actualText == null ? "" : ci.actualText;
            expect("камера " + ci.chamber + " Set", temps[i * 2], set.startsWith(temps[i * 2]) ? temps[i * 2] : set);
            expect("камера " + ci.chamber + " Actual", temps[i * 2 + 1],
                    act.startsWith(temps[i * 2 + 1]) ? temps[i * 2 + 1] : act);
        }
        if (dataFile != null) {
            expect("файл установки (первая камера)", dataFile, r.dataFile);
        }
        if (messageContains != null) {
            boolean mok = "".equals(messageContains) ? r.message != null
                    : r.message != null && r.message.indexOf(messageContains) >= 0;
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
