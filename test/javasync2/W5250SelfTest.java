package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import javax.imageio.ImageIO;

/**
 * Самопроверка распознавания W-5250S на реальных скриншотах станции.
 *
 * По умолчанию берутся test/data/W5250S_STOP_Ready.png (окно W-5250S
 * Plater найдено, строка статуса «Ready» — стоит) и
 * test/data/W5250S_RUN_Measuring.png (строка статуса «Measuring…» —
 * работа, режим «измерение»; поверх окна открыт модальный диалог
 * «Measure All Crystals» — статус-бар окна Plater остаётся видимым).
 *
 * Вариант работы «Plating…» (напыление) на реальном скриншоте
 * отсутствует — проверяется на СИНТЕТИЧЕСКОМ кадре: в стоп-кадр
 * дорисовываются глифы надписи «Plating» (шрифт подписей окна, снят с
 * реального экрана) и три точки в строку статуса.
 *
 * Аргументы (необязательные): [0] стоп-кадр [1] кадр работы [2] каталог
 * для аннотированных PNG.
 */
public class W5250SelfTest {

    /** Глифы «Plating…» — шрифт подписей окна (снят с реального экрана). */
    private static final String[][] PLATING_GLYPHS = {
        {"P", "#####.", "#....#", "#....#", "#....#", "#####.", "#.....", "#.....", "#.....", "#....."},
        {"l", "#", "#", "#", "#", "#", "#", "#", "#", "#"},
        {"a", ".###.", "....#", ".####", "#...#", "#...#", ".####"},
        {"t", "#.", "#.", "##", "#.", "#.", "#.", "#.", ".#"},
        {"i", "#", ".", ".", "#", "#", "#", "#", "#", "#"},
        {"n", "#.##.", "##..#", "#...#", "#...#", "#...#", "#...#"},
        {"g", ".####", "#...#", "#...#", "#...#", "#...#", ".####", "....#", "####."},
        {".", "#", "#"},
    };
    /** X-позиции глифов «Plating…» (как в реальной строке: слева, шаг ~3 px). */
    private static final int[] PLATING_X = {17, 25, 28, 35, 39, 42, 49, 56, 59, 62};
    /** Y-верх глифов: прописные — верх строки, строчные — ниже (как в шрифте). */
    private static final int[] PLATING_Y = {943, 943, 945, 944, 943, 945, 945, 949, 949, 949};

    public static void main(String[] args) throws Exception {
        String stopSrc = args.length > 0 ? args[0] : "test/data/W5250S_STOP_Ready.png";
        String runSrc = args.length > 1 ? args[1] : "test/data/W5250S_RUN_Measuring.png";
        String outDir = args.length > 2 ? args[2] : "build/selftest";

        boolean ok = true;

        // 1) стоп-кадр: окно найдено, «Ready» -> STOP
        BufferedImage stopImg = ImageIO.read(new File(stopSrc));
        W5250ScreenAnalyzer.ScreenResult r1 = W5250ScreenAnalyzer.analyze(stopImg);
        report("STOP", r1);
        ok &= r1.present;
        ok &= !r1.running;
        ok &= W5250ScreenAnalyzer.STATE_STOP.equals(r1.state);
        ok &= r1.statusText != null && r1.statusText.indexOf("ead") >= 0;
        ok &= r1.annotatedPng != null && r1.annotatedPng.length > 0;

        // 2) кадр работы: «Measuring…» -> RUN, режим «измерение»
        BufferedImage runImg = ImageIO.read(new File(runSrc));
        W5250ScreenAnalyzer.ScreenResult r2 = W5250ScreenAnalyzer.analyze(runImg);
        report("RUN", r2);
        ok &= r2.present;
        ok &= r2.running;
        ok &= W5250ScreenAnalyzer.STATE_RUN.equals(r2.state);
        ok &= W5250ScreenAnalyzer.MODE_MEASURE.equals(r2.mode);
        ok &= r2.statusText != null && r2.statusText.indexOf("easu") >= 0;
        ok &= r2.annotatedPng != null && r2.annotatedPng.length > 0;

        // 3) синтетический «Plating…» -> RUN, режим «напыление»
        BufferedImage platingImg = makePlatingImage(stopImg);
        W5250ScreenAnalyzer.ScreenResult r3 = W5250ScreenAnalyzer.analyze(platingImg);
        report("PLATING", r3);
        ok &= r3.present;
        ok &= r3.running;
        ok &= W5250ScreenAnalyzer.STATE_RUN.equals(r3.state);
        ok &= W5250ScreenAnalyzer.MODE_PLATING.equals(r3.mode);
        ok &= r3.statusText != null && r3.statusText.indexOf("lati") >= 0;
        ok &= r3.annotatedPng != null && r3.annotatedPng.length > 0;

        // 4) классификация текстов (без экрана)
        ok &= W5250ScreenAnalyzer.STATE_STOP.equals(W5250ScreenAnalyzer.classify("Ready"));
        ok &= W5250ScreenAnalyzer.STATE_STOP.equals(W5250ScreenAnalyzer.classify("R?ady"));
        ok &= W5250ScreenAnalyzer.STATE_RUN.equals(W5250ScreenAnalyzer.classify("Measuring..."));
        ok &= W5250ScreenAnalyzer.STATE_RUN.equals(W5250ScreenAnalyzer.classify("Plating..."));
        ok &= W5250ScreenAnalyzer.STATE_RUN.equals(W5250ScreenAnalyzer.classify("Something else"));
        ok &= W5250ScreenAnalyzer.STATE_RUN.equals(W5250ScreenAnalyzer.classify("?"));
        ok &= W5250ScreenAnalyzer.STATE_UNKNOWN.equals(W5250ScreenAnalyzer.classify(null));
        ok &= W5250ScreenAnalyzer.STATE_UNKNOWN.equals(W5250ScreenAnalyzer.classify(""));
        ok &= W5250ScreenAnalyzer.MODE_MEASURE.equals(W5250ScreenAnalyzer.modeOf("Meas?ring..."));
        ok &= W5250ScreenAnalyzer.MODE_PLATING.equals(W5250ScreenAnalyzer.modeOf("Plating..."));
        ok &= W5250ScreenAnalyzer.MODE_PLATING.equals(W5250ScreenAnalyzer.modeOf("Pl?ting..."));

        // 5) отрицательная проверка: на экранах ДРУГИХ установок (W2200,
        //    KH7700, TTS-100 — таблицы и панели дают кластеры похожей
        //    ширины) окно W-5250S найдено быть не должно
        String[] foreign = {
            "test/data/W2200_RUN_finished_211226.png",
            "test/data/W2200_STOP_off_211226.png",
            "test/data/W2200_TIMEOUT_2chambers_211226.jpg",
            "test/data/KH7700_ACTIVE.png",
            "test/data/KH7700_PASSIVE.png",
            "test/data/TTS100-active_1.JPG",
            "test/data/KH2200-measure.png",
        };
        for (int i = 0; i < foreign.length; i++) {
            File f = new File(foreign[i]);
            if (!f.isFile()) {
                System.out.println("[NEG] " + foreign[i] + " — файла нет, пропуск");
                continue;
            }
            BufferedImage fImg = ImageIO.read(f);
            W5250ScreenAnalyzer.ScreenResult rf = W5250ScreenAnalyzer.analyze(fImg);
            System.out.println("[NEG] " + f.getName() + ": present=" + rf.present);
            ok &= !rf.present;
        }

        // 6) КАМЕРА ВСЕГДА ОДНА (просьба оператора, декабрь 2026: «для
        //    W5250 проверь что камера всегда 1, второй там быть не
        //    может»): строка камеры в статусе на сервер — РОВНО одна,
        //    Camera=1, и для стопа, и для работы
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd.MM.yy HH:mm:ss");
        java.util.ArrayList chStop = W5250ShotSync.statusChambers(r1, fmt, 0L);
        java.util.ArrayList chRun = W5250ShotSync.statusChambers(r2, fmt, 0L);
        boolean singleStop = chStop.size() == 1
                && "1".equals(String.valueOf(((java.util.HashMap) chStop.get(0)).get("Camera")));
        boolean singleRun = chRun.size() == 1
                && "1".equals(String.valueOf(((java.util.HashMap) chRun.get(0)).get("Camera")));
        System.out.println("[CAM] строк камер (стоп/работа): " + chStop.size()
                + "/" + chRun.size() + ", Camera=1: " + singleStop + "/" + singleRun);
        ok &= singleStop && singleRun;

        if (ok) {
            File out = new File(outDir, "W5250S_STOP_annotated.png");
            out.getParentFile().mkdirs();
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(r1.annotatedPng);
            fos.close();
            out = new File(outDir, "W5250S_RUN_annotated.png");
            fos = new FileOutputStream(out);
            fos.write(r2.annotatedPng);
            fos.close();
            out = new File(outDir, "W5250S_PLATING_annotated.png");
            fos = new FileOutputStream(out);
            fos.write(r3.annotatedPng);
            fos.close();
            System.out.println("annotated -> " + outDir + "/W5250S_{STOP,RUN,PLATING}_annotated.png");
        }
        System.out.println(ok ? "W5250 SELFTEST OK" : "W5250 SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }

    private static void report(String name, W5250ScreenAnalyzer.ScreenResult r) {
        System.out.println("[" + name + "] present=" + r.present + " state=" + r.state
                + " mode=" + r.mode + " text=" + r.statusText
                + " footer=" + r.footerX + "," + r.footerY + " " + r.footerW + "x" + r.footerH
                + " status=" + r.statusX + "," + r.statusY + " " + r.statusW + "x" + r.statusH
                + " png=" + (r.annotatedPng == null ? "null" : r.annotatedPng.length + " bytes"));
    }

    /**
     * Синтетический кадр «Plating…»: из стоп-кадра стирается строка
     * статуса («Ready», x 12..100) цветом фона панели и дорисовываются
     * глифы «Plating…» чёрным — как в реальной строке статуса.
     */
    static BufferedImage makePlatingImage(BufferedImage stopImg) {
        BufferedImage img = new BufferedImage(stopImg.getWidth(), stopImg.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        copyImage(img, stopImg);
        // фон панели статуса — цвет чистого участка панели правее текста
        int bg = img.getRGB(300, 948);
        for (int y = 940; y <= 956; y++) {
            for (int x = 12; x <= 100; x++) {
                img.setRGB(x, y, bg);
            }
        }
        int black = 0xFF000000;
        for (int i = 0; i < PLATING_X.length; i++) {
            String[] bm = PLATING_GLYPHS[Math.min(i, PLATING_GLYPHS.length - 1)];
            for (int y = 0; y < bm.length - 1; y++) {
                for (int x = 0; x < bm[y + 1].length(); x++) {
                    if (bm[y + 1].charAt(x) == '#') {
                        img.setRGB(PLATING_X[i] + x, PLATING_Y[i] + y, black);
                    }
                }
            }
        }
        return img;
    }

    /** Копия src в img (img уже создан нужного размера). */
    private static void copyImage(BufferedImage img, BufferedImage src) {
        java.awt.Graphics2D g = img.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
    }
}
