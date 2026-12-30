package javasync2;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

/**
 * Анализ скриншотов экрана установки KH2200 (Kolinker «KH2000/KH2200 Ion
 * Etching System» — установка ионного травления; окно с шапкой из
 * тёмно-бордовой полосы и белым текстом: «Version …», «Production
 * mode», «Etch Process», «Serial 2200-…», дата/время, «Main screen»).
 *
 * У установки ОДИН процесс — КАМЕРА ВСЕГДА ОДНА (Camera=1, второй быть
 * не может). Состояние только старт/стоп, другие параметры (матрицы
 * кристаллов, гистограммы, установки) НЕ снимаются:
 *   - РАБОТА (RUN) — в полосе шагов процесса под матрицами кристаллов
 *     (Vacuum, Pre-measure, Cycle 1, …, Unload pallet) есть ЗЕЛЁНЫЕ
 *     полосы прогресса выполненных/текущих шагов: сплошной зелёный
 *     отрезок >= 70 px высотой >= 8 px (зелёные ячейки матриц — до
 *     42 px, индикаторы «Argon»/«Vent» — до 45 px: меньше порога, не
 *     путаются; реальная полоса шага 76..78 px);
 *   - СТОИТ (STOP) — окно найдено (бордовая шапка), зелёных полос
 *     прогресса нет.
 *
 * Признак «окно KH2200 на экране» — БОРДОВАЯ шапка окна: сплошная
 * полоса RGB ~(128,0,0) с белым текстом, не менее 25 ПОДРЯД строк, в
 * каждой не менее 600 бордовых пикселей. На кадрах W2200 (бордовый
 * баннер «СООБЩЕНИЕ» диалога — максимум 9 подряд строк), KH7700,
 * TTS-100, W-5250S — таких строк нет вовсе (проверено на всех
 * контрольных кадрах test/data).
 *
 * ОГРАНИЧЕНИЕ: контрольный кадр режима СТОП оператором пока не приложен
 * — правило «зелёных полос нет = стоит» выведено по кадру работы
 * (зелёные полосы видны у выполняемых шагов процесса); при появлении
 * стоп-кадра самопроверку KH2200SelfTest дополнить.
 *
 * Скриншот аннотируется: синяя рамка бордовой шапки (идентификация
 * окна), зелёная рамка полосы прогресса (при работе) и подпись
 * состояния крупным шрифтом.
 *
 * Java 1.6, без внешних библиотек. Снимок экрана — через
 * W2200ScreenAnalyzer.captureScreen().
 */
public class KH2200ScreenAnalyzer {

    /** Состояние: работа (процесс идёт — есть зелёные полосы прогресса). */
    public static final String STATE_RUN = "RUN";
    /** Состояние: стоит (окно есть, зелёных полос прогресса нет). */
    public static final String STATE_STOP = "STOP";

    /**
     * Результат анализа экрана KH2200: состояние единственного процесса
     * установки + аннотированный PNG.
     */
    public static class ScreenResult {
        /** Окно KH2200 найдено (бордовая шапка). */
        public boolean present;
        /** RUN — работа (процесс идёт), STOP — стоит. */
        public boolean running;
        /** Состояние: RUN | STOP. */
        public String state;
        /** Рамка бордовой шапки окна (идентификация; 0 — не найдена). */
        public int headerX, headerY, headerW, headerH;
        /** Рамка зелёной полосы прогресса (0 — нет; стоит). */
        public int barX, barY, barW, barH;
        /** Аннотированный PNG (null — аннотировать не удалось). */
        public byte[] annotatedPng;
        /** Размер снимка (0 — снимок не удался). */
        public int width, height;

        /** Состояние по-русски для журналов и подписи на скриншоте. */
        public String stateRu() {
            return STATE_RUN.equals(state) ? "Работаем" : "Стоим";
        }
    }

    // ------------------------------------------------------------------
    //  Пороги (измерены на реальном кадре test/data/KH2200-measure.png
    //  1600x900 и на всех контрольных кадрах W2200/KH7700/TTS-100/W-5250S)
    // ------------------------------------------------------------------
    /** Бордовый пиксель шапки: R 90..180, G и B < 70, R-G > 40
     *  (реальная шапка RGB (128,0,0)). */
    private static final int BORDO_R_MIN = 90, BORDO_R_MAX = 180;
    private static final int BORDO_GB_MAX = 70, BORDO_DIFF = 40;
    /** Строка бордовой шапки: не менее стольких бордовых пикселей. */
    private static final int BORDO_MIN_PER_ROW = 600;
    /** Бордовая шапка: не менее стольких строк ПОДРЯД (кадр KH2200 — 40,
     *  баннер «СООБЩЕНИЕ» W2200 — максимум 9, прочие экраны — 0). */
    private static final int BORDO_BAND_MIN_H = 25;
    /** Зелёный пиксель полосы прогресса: G > 120, G-R > 40, G-B > 40
     *  (реальная полоса ярко-зелёная ~RGB(50,200,50)). */
    private static final int GREEN_MIN = 121, GREEN_DIFF = 40;
    /** Полоса шага: сплошной зелёный отрезок не короче (px) — реальная
     *  76..78; ячейки матриц до 42, кнопки-индикаторы до 45. */
    private static final int GREEN_RUN_MIN = 70;
    /** Полоса шага: не менее стольких строк (реальная высота 11). */
    private static final int GREEN_ROWS_MIN = 8;
    /** Полоса панели задач не участвует в поиске (px от низа). */
    private static final int TASKBAR_SKIP = 70;

    /** Пиксели снимка (ARGB, один массовый вызов getRGB). */
    static int[] pix;
    static int imgW, imgH;

    /**
     * Полный анализ экрана: снимок (через W2200ScreenAnalyzer — там
     * prepareAwt и диагностика AWTError), поиск окна KH2200, определение
     * старт/стоп, аннотирование.
     */
    public static ScreenResult analyze() {
        BufferedImage img = W2200ScreenAnalyzer.captureScreen();
        return analyze(img);
    }

    /**
     * Анализ ГОТОВОГО снимка (без Robot): самопроверка и прогон на
     * сохранённых экранах; ScreenShotSync передаёт тот же снимок, что уже
     * снят для остальных установок (окно KH2200 проверяется пятым в
     * цепочке, когда окна W2200/KH7700/TTS-100/W-5250S не найдены).
     */
    public static ScreenResult analyze(BufferedImage img) {
        ScreenResult res = new ScreenResult();
        if (img == null) {
            return res;
        }
        res.width = img.getWidth();
        res.height = img.getHeight();
        imgW = res.width;
        imgH = res.height;
        pix = img.getRGB(0, 0, imgW, imgH, null, 0, imgW);

        // 1) бордовая шапка окна -> программа KH2200 на экране
        int[] band = findHeaderBand();
        if (band == null) {
            res.annotatedPng = annotate(img, res);
            return res;
        }
        res.present = true;
        res.headerX = band[0];
        res.headerY = band[1];
        res.headerW = band[2] - band[0] + 1;
        res.headerH = band[3] - band[1] + 1;

        // 2) зелёные полосы прогресса шагов -> процесс идёт (старт/стоп)
        int[] bar = findProgressBar();
        res.running = bar != null;
        res.state = res.running ? STATE_RUN : STATE_STOP;
        if (bar != null) {
            res.barX = bar[0];
            res.barY = bar[1];
            res.barW = bar[2] - bar[0] + 1;
            res.barH = bar[3] - bar[1] + 1;
        }
        res.annotatedPng = annotate(img, res);
        return res;
    }

    // ------------------------------------------------------------------
    //  Бордовая шапка окна (признак «программа KH2200 запущена»)
    // ------------------------------------------------------------------

    /**
     * Бордовая шапка: серия строк с bordo-пикселями >= BORDO_MIN_PER_ROW,
     * высотой >= BORDO_BAND_MIN_H. Возвращает int[]{x0, y0, x1, y1}
     * (x — самый длинный бордовый отрезок средней строки) или null.
     */
    static int[] findHeaderBand() {
        int runStart = -1;
        for (int y = 0; y <= imgH; y++) {
            boolean inBand = y < imgH && bordoCount(y) >= BORDO_MIN_PER_ROW;
            if (inBand) {
                if (runStart < 0) {
                    runStart = y;
                }
            } else if (runStart >= 0) {
                if (y - runStart >= BORDO_BAND_MIN_H) {
                    return bandRect(runStart, y - 1);
                }
                runStart = -1;
            }
        }
        return null;
    }

    /** Число бордовых пикселей в строке. */
    private static int bordoCount(int y) {
        int cnt = 0;
        int base = y * imgW;
        for (int x = 0; x < imgW; x++) {
            if (isBordo(pix[base + x])) {
                cnt++;
            }
        }
        return cnt;
    }

    /** Прямоугольник шапки: строки y0..y1, x — min/max бордовых пикселей
     *  по всем строкам полосы (текст шапки разрывает полосу, но не
     *  меняет её крайние границы). */
    private static int[] bandRect(int y0, int y1) {
        int x0 = Integer.MAX_VALUE, x1 = -1;
        for (int y = y0; y <= y1; y++) {
            int base = y * imgW;
            for (int x = 0; x < imgW; x++) {
                if (isBordo(pix[base + x])) {
                    if (x < x0) {
                        x0 = x;
                    }
                    x1 = x;
                }
            }
        }
        if (x1 < x0) {
            x0 = 0;
            x1 = imgW - 1;
        }
        return new int[]{x0, y0, x1, y1};
    }

    /** Бордовый пиксель шапки KH2200. */
    static boolean isBordo(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        return r >= BORDO_R_MIN && r <= BORDO_R_MAX
                && g < BORDO_GB_MAX && b < BORDO_GB_MAX
                && r - g > BORDO_DIFF;
    }

    // ------------------------------------------------------------------
    //  Зелёная полоса прогресса шагов (признак «процесс идёт»)
    // ------------------------------------------------------------------

    /**
     * Зелёная полоса прогресса шагов: серия строк (высотой >=
     * GREEN_ROWS_MIN), в каждой из которых есть сплошной зелёный отрезок
     * >= GREEN_RUN_MIN (полоса одного шага ~78 px; ячейки матриц и
     * индикаторы короче порога). Возвращает int[]{x0, y0, x1, y1}
     * (x — объединение отрезков) или null.
     */
    static int[] findProgressBar() {
        int limit = imgH - TASKBAR_SKIP;
        int runStart = -1;
        for (int y = 0; y <= limit; y++) {
            boolean has = y < limit && greenRun(y) >= GREEN_RUN_MIN;
            if (has) {
                if (runStart < 0) {
                    runStart = y;
                }
            } else if (runStart >= 0) {
                if (y - runStart >= GREEN_ROWS_MIN) {
                    return barRect(runStart, y - 1);
                }
                runStart = -1;
            }
        }
        return null;
    }

    /** Самый длинный сплошной зелёный отрезок в строке (px). */
    private static int greenRun(int y) {
        int base = y * imgW;
        int best = 0, cur = 0;
        for (int x = 0; x < imgW; x++) {
            if (isGreen(pix[base + x])) {
                cur++;
                if (cur > best) {
                    best = cur;
                }
            } else {
                cur = 0;
            }
        }
        return best;
    }

    /** Прямоугольник полосы прогресса: строки y0..y1, x — объединение
     *  всех зелёных отрезков >= GREEN_RUN_MIN в этих строках. */
    private static int[] barRect(int y0, int y1) {
        int x0 = Integer.MAX_VALUE, x1 = -1;
        for (int y = y0; y <= y1; y++) {
            int base = y * imgW;
            int cur0 = -1, len = 0;
            for (int x = 0; x <= imgW; x++) {
                boolean g = x < imgW && isGreen(pix[base + x]);
                if (g) {
                    if (cur0 < 0) {
                        cur0 = x;
                    }
                    len++;
                } else if (cur0 >= 0) {
                    if (len >= GREEN_RUN_MIN) {
                        if (cur0 < x0) {
                            x0 = cur0;
                        }
                        if (x - 1 > x1) {
                            x1 = x - 1;
                        }
                    }
                    cur0 = -1;
                    len = 0;
                }
            }
        }
        if (x1 < x0) {
            return null;
        }
        return new int[]{x0, y0, x1, y1};
    }

    /** Зелёный пиксель полосы прогресса. */
    static boolean isGreen(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        return g >= GREEN_MIN && g - r > GREEN_DIFF && g - b > GREEN_DIFF;
    }

    // ------------------------------------------------------------------
    //  Аннотирование скриншота
    // ------------------------------------------------------------------

    /**
     * Рамки и подписи: синяя рамка бордовой шапки (идентификация окна
     * KH2200), зелёная рамка полосы прогресса (при работе), сверху —
     * подпись состояния.
     */
    static byte[] annotate(BufferedImage src, ScreenResult res) {
        try {
            BufferedImage img = new BufferedImage(src.getWidth(), src.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.drawImage(src, 0, 0, null);
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
            } catch (Throwable ignore) {
            }
            if (res.present) {
                // рамка шапки — идентификация окна
                g.setColor(new java.awt.Color(0x0033CC));
                g.setStroke(new java.awt.BasicStroke(3f));
                g.drawRect(res.headerX - 4, res.headerY - 4,
                        res.headerW + 8, res.headerH + 8);
                // рамка полосы прогресса цветом состояния
                int color = res.running ? 0x00A000 : 0xCC0000;
                if (res.barW > 0) {
                    g.setColor(new java.awt.Color(color));
                    g.setStroke(new java.awt.BasicStroke(3f));
                    g.drawRect(res.barX - 4, res.barY - 4,
                            res.barW + 8, res.barH + 8);
                }
                // подпись состояния
                String label = "KH2200: " + res.stateRu()
                        + (res.running ? " (полоса шагов процесса зелёная)"
                                : " (зелёных полос прогресса нет)");
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 15));
                int tw = g.getFontMetrics().stringWidth(label) + 8;
                int ly = res.headerY + res.headerH + 22;
                int lx = Math.max(2, res.headerX);
                g.setColor(new java.awt.Color(0, 0, 0, 200));
                g.fillRect(lx, ly - 16, tw, 22);
                g.setColor(new java.awt.Color(color));
                g.fillRect(lx, ly - 16, 3, 22);
                g.setColor(java.awt.Color.WHITE);
                g.drawString(label, lx + 6, ly);
            }
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            System.err.println("[KH2200ScreenAnalyzer] annotate failed: " + t);
            return null;
        }
    }
}
