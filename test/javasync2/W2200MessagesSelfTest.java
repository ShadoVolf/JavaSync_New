package javasync2;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Самопроверка разбора СООБЩЕНИЙ на экране W2200.
 *
 * Часть 1 (всегда): классификация сообщений по тексту —
 *   «Unable to reach temperature…» (диалог «Chamber Timeout», кнопки
 *   Retry/Cancel — камера не выходит на температуру) -> SEV_ERROR;
 *   «Run stopped by operator.» (тест остановлен оператором) ->
 *   SEV_OPERATOR_STOP; «Run Finished 21-Dec-2026 16:05:29...» (тест
 *   завершён) -> SEV_INFO. Проверяется и устойчивость к '?' на месте
 *   букв, шаблонов которых нет в GLYPHS_UI («p», «y», «U»): реальный OCR
 *   даёт «sto??ed b? o?erator», «?nable to reach temperature».
 *
 * Часть 2 (эталонные скриншоты станции из test/data, аргументами можно
 * подать другие): полный анализ, печать камер и ВСЕХ сообщений с уровнем
 * и камерой + ожидания:
 *   - W2200_timeout_error.jpg (станция 22.12.2026, ДВЕ камеры):
 *     камера 1 — ОШИБКА «Unable to reach temperature…» (диалог Chamber
 *     Timeout, кнопки Retry/Cancel), камера 2 — «Run Finished
 *     22-Dec-2026 01:57:37...» (тест завершён, информация);
 *   - W2200_run_finished.png (станция 21.12.2026): сообщение
 *     «Run Finished 21-Dec-2026 16:05:29...», информация.
 * Аннотированный PNG пишется в build/selftest.
 */
public class W2200MessagesSelfTest {
    public static void main(String[] args) throws Exception {
        boolean ok = true;
        // --- часть 1: классификация ---
        ok &= check("Unable to reach temperature. Press Retry to try again. "
                + "Press Cancel to stop the run.",
                W2200ScreenAnalyzer.SEV_ERROR);
        ok &= check("?nable to reach temperature.", W2200ScreenAnalyzer.SEV_ERROR);
        ok &= check("Run stopped by operator.", W2200ScreenAnalyzer.SEV_OPERATOR_STOP);
        ok &= check("Run sto??ed b? o?erator.", W2200ScreenAnalyzer.SEV_OPERATOR_STOP);
        ok &= check("Run Finished 21-Dec-2026 16:05:29...", W2200ScreenAnalyzer.SEV_INFO);
        ok &= check("Run Finished 22-Dec-2026 01:57:37...", W2200ScreenAnalyzer.SEV_INFO);
        if (ok) {
            System.out.println("CLASSIFY OK");
        }

        // --- часть 2: эталонные скриншоты станции ---
        java.io.File outDir = new java.io.File("build/selftest");
        outDir.mkdirs();
        ok &= checkImage("test/data/W2200_timeout_error.jpg",
                new String[]{"Unable to reach", "Finished"},
                new int[]{W2200ScreenAnalyzer.SEV_ERROR, W2200ScreenAnalyzer.SEV_INFO},
                new int[]{1, 2}, outDir);
        ok &= checkImage("test/data/W2200_run_finished.png",
                new String[]{"Finished"},
                new int[]{W2200ScreenAnalyzer.SEV_INFO},
                new int[]{1}, outDir);
        if (args.length >= 1) {
            ok &= checkImage(args[0], null, null, null, outDir); // печать без ожиданий
        }
        System.out.println(ok ? "SELFTEST OK" : "SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }

    /**
     * Полный разбор скриншота; expects — подстроки, которые ДОЛЖНЫ быть
     * среди сообщений, sevs/chambers — их уровень и камера (параллельные
     * массивы; null — только печать). false — ожидание не выполнено.
     */
    private static boolean checkImage(String path, String[] expects,
                                      int[] sevs, int[] chambers, java.io.File outDir) {
        java.io.File f = new java.io.File(path);
        if (!f.isFile()) {
            System.out.println("SKIP (нет файла): " + path);
            return true;
        }
        boolean ok = true;
        try {
            BufferedImage img = ImageIO.read(f);
            W2200ScreenAnalyzer.ScreenResult r = W2200ScreenAnalyzer.analyze(img);
            System.out.println("=== " + path + ": cameras=" + r.chambers.size());
            for (int i = 0; i < r.chambers.size(); i++) {
                W2200ScreenAnalyzer.ChamberInfo ci
                        = (W2200ScreenAnalyzer.ChamberInfo) r.chambers.get(i);
                System.out.println("  CAMERA " + ci.chamber + ": " + ci.statusRu()
                        + " Set=" + ci.setText + " Actual=" + ci.actualText);
            }
            for (int i = 0; i < r.messages.size(); i++) {
                W2200ScreenAnalyzer.ScreenMessage sm
                        = (W2200ScreenAnalyzer.ScreenMessage) r.messages.get(i);
                System.out.println("  [" + i + "] severity=" + sm.severity
                        + " (" + sm.severityRu() + ") chamber=" + sm.chamber
                        + " text=\"" + sm.text + "\"");
            }
            if (r.annotatedPng != null && r.annotatedPng.length > 0) {
                String name = f.getName().replaceAll("\\.[A-Za-z]+$", "") + "_annotated.png";
                java.io.FileOutputStream fos = new java.io.FileOutputStream(
                        new java.io.File(outDir, name));
                fos.write(r.annotatedPng);
                fos.close();
                System.out.println("  annotated -> " + new java.io.File(outDir, name).getPath());
            }
            if (expects != null) {
                for (int e = 0; e < expects.length; e++) {
                    boolean found = false;
                    for (int i = 0; i < r.messages.size() && !found; i++) {
                        W2200ScreenAnalyzer.ScreenMessage sm
                                = (W2200ScreenAnalyzer.ScreenMessage) r.messages.get(i);
                        if (sm.text != null && sm.text.indexOf(expects[e]) >= 0
                                && sm.severity == sevs[e]
                                && (chambers == null || sm.chamber == chambers[e])) {
                            found = true;
                        }
                    }
                    if (found) {
                        System.out.println("  [OK] \"" + expects[e] + "\" sev=" + sevs[e]
                                + " chamber=" + chambers[e]);
                    } else {
                        System.out.println("  [FAIL] не найдено: \"" + expects[e]
                                + "\" sev=" + sevs[e] + " chamber=" + chambers[e]);
                        ok = false;
                    }
                }
            }
        } catch (Throwable t) {
            System.out.println("  [FAIL] разбор " + path + " упал: " + t);
            return false;
        }
        return ok;
    }

    /** Проверка одного текста классификацией; false — не совпало. */
    private static boolean check(String text, int expected) {
        int got = W2200ScreenAnalyzer.classifySeverity(text);
        if (got != expected) {
            System.out.println("CLASSIFY FAIL: \"" + text + "\" -> " + got
                    + ", ожидалось " + expected);
            return false;
        }
        return true;
    }
}
