package javasync2;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

/**
 * Анализ скриншотов экрана установки KH7700 (Kolinker KH7700 Automatic
 * Crystal Temperature Tester).
 *
 * КЛЮЧЕВОЕ ОТЛИЧИЕ ОТ W2200: у установки KH7700 ТОЛЬКО ОДНА камера,
 * поэтому результат — не список камер, а состояние единственного окна:
 *   - ACTIVE («Работаем») — идёт измерение: в панели «Run status» видна
 *     кнопка Abort с КРАСНЫМ круглым диском (ядро диска 11..20 px, почти
 *     квадратное, заполнение >= 60 % — отсеивает красный X кнопки Close
 *     Results, полосу фона кнопки закрытия окна и красные глифы строки
 *     «Copyright Kolinker…»);
 *   - PASSIVE («Ожидание») — программа запущена, измерение не идёт:
 *     окна есть, красного диска нет. Признак «окна KH7700» — заголовок:
 *     у обеих форм заголовок начинается с «KH7700» («KH7700 -- Chamber 1»
 *     во время измерения, «KH7700 Automatic Crystal Temperature Tester»
 *     в ожидании), текст тёмный на светлой подсветке Aero-стекла.
 *     Слитный кластер «KH7700» (38x9, шрифт заголовка) ищется шаблонным
 *     OCR по всему экрану, кроме полосы панели задач (свёрнутое окно
 *     распознанным считаться не должно).
 *
 * Сообщение на экране: модальный диалог «Process end» (замер завершён) —
 * тёмная линия-рамка 150..600 px с полосой титула, заголовок читается
 * шаблонами GLYPHS_KH_TITLE; заголовок окна программы ищется и СВЕТЛЫМ
 * по тёмной полосе (тема Basic/классика, 12 px — станция 0271, 1600x900).
 *
 * В состоянии ACTIVE дополнительно распознаются поля панели «Run status»
 * (позиции заданы относительно найденного диска Abort; раскладка окна
 * фиксированная, 96 dpi):
 *   - «Chamber status / Chamber temperature» -> температура камеры
 *     («-4.99 C»; белый прямоугольник 150..280 px шириной правее диска,
 *     на 150..210 px выше);
 *   - «Stored data file / File» -> имя файла данных («211226-q»; белый
 *     прямоугольник 80..160 px шириной левее диска, на 55..105 px выше).
 * Значения — шаблонный OCR шрифта полей (10 px, MS Sans Serif); при другом
 * масштабе/теме значения могут не распознаться (останутся пустыми) —
 * статус ACTIVE/PASSIVE от них не зависит.
 *
 * Скриншот аннотируется: рамка диска Abort (ACTIVE) или заголовка окна
 * (PASSIVE), рамки распознанных полей, подпись состояния крупным шрифтом.
 *
 * Самопроверка на реальных скриншотах станции — test/javasync2/
 * KH7700OcrSelfTest (файлы test/data/KH7700_ACTIVE.png / _PASSIVE.png).
 *
 * Java 1.6, без внешних библиотек. Снимок экрана — через
 * W2200ScreenAnalyzer.captureScreen() (prepareAwt и диагностика AWTError
 * там же, отдельный Robot для KH7700 не нужен).
 */
public class KH7700ScreenAnalyzer {

    /**
     * Результат анализа экрана KH7700: состояние единственной камеры
     * (у установки только одна) + аннотированный PNG.
     */
    public static class ScreenResult {
        /** Окно KH7700 найдено (заголовок «KH7700…» или кнопка Abort). */
        public boolean present;
        /** ACTIVE: идёт измерение (кнопка Abort на экране). */
        public boolean running;
        /** Красный диск кнопки Abort (0 — не найден). */
        public int abortX, abortY, abortW, abortH;
        /** Кластер «KH7700» в заголовке окна (0 — не найден). */
        public int titleX, titleY, titleW, titleH;
        /** Температура камеры текстом («-4.99 C»; null — не распознано). */
        public String tempText;
        /** Температура камеры числом (Double.NaN — не распознано). */
        public double tempValue;
        /** Имя файла данных («211226-q»; null — не распознано). */
        public String dataFile;
        /** Границы полей значений (для аннотирования; 0 — нет). */
        public int tempBoxX, tempBoxY, tempBoxW, tempBoxH;
        public int fileBoxX, fileBoxY, fileBoxW, fileBoxH;
        /**
         * Сообщение на экране KH7700: модальный диалог «Process end» —
         * «замер завершён» (null — диалога нет). Полный текст: заголовок
         * диалога, распознанный шаблонами GLYPHS_KH_TITLE.
         */
        public String message;
        /** Рамка диалога сообщения (0 — диалога нет). */
        public int msgX, msgY, msgW, msgH;
        /** Аннотированный PNG (null — аннотировать не удалось). */
        public byte[] annotatedPng;
        /** Размер снимка (0 — снимок не удался). */
        public int width, height;

        public ScreenResult() {
            tempValue = Double.NaN;
        }

        /** Состояние для статуса на сервер и журналов: ACTIVE/PASSIVE. */
        public String state() {
            return running ? "ACTIVE" : "PASSIVE";
        }

        /** Состояние по-русски. */
        public String stateRu() {
            return running ? "Измерение (ACTIVE)" : "Ожидание (PASSIVE)";
        }
    }

    // ------------------------------------------------------------------
    //  Шаблон заголовка окна: слитный кластер «KH7700» (K, H, 7, 7, 0, 0
    //  сливаются — зазоры < 2 px). Шрифт заголовков Windows (Segoe UI,
    //  высота знака 9 px). Снят с реальных скриншотов станции: ACTIVE
    //  («KH7700 -- Chamber 1») и PASSIVE («KH7700 Automatic Crystal
    //  Temperature Tester») — в обоих строка начинается одинаково;
    //  расхождения ClearType (единицы пикселей) покрываются допуском.
    // ------------------------------------------------------------------
    static final String[] TITLE_KH7700 = {
        "..##.#.....#.######.#####..####...###.",
        ".##..#.....#.....#......#..#..#..##.##",
        ".#...##....#.....#.....##.##..##.#...#",
        "#....#.....#....##.....#..#....#.#...#",
        "#....#######....#......#..#....#.#...#",
        "##...#.....#....#.....#...#....#.#...#",
        ".#...#.....#...#......#...#...##.#...#",
        "..#..#.....#...#.....#.....#..#..#..##",
        "..##.#.....#..##.....#.....###....###.",
    };

    // ------------------------------------------------------------------
    //  Заголовок окна «KH7700» СВЕТЛЫМ по ТЁМНОЙ полосе (тема Windows
    //  Basic / классика: экраны 1600x900, станция KH7700_0271). Знаки
    //  крупнее (12 px против 9 у темы Aero) и РАЗДЕЛЕНЫ (зазоры 4..6 px),
    //  поэтому кластеризация «слитного кластера» не подходит — слово
    //  «KH7700» снимается ЦЕЛИКОМ (56x12) и ищется шаблонным сравнением
    //  по тёмным полосам заголовков (светлый текст обязан сидеть на
    //  тёмном фоне — «#» = НЕтёмный пиксель, «.» = тёмный).
    // ------------------------------------------------------------------
    static final String[] TITLE_KH7700_L = {
        "......##..##......##.########.########...####.....####..",
        ".....##...##......##.########.########..######...######.",
        "....##....##......##......##.......##...##..##...##..##.",
        "...##.....##......##......#........#...##....##.##....##",
        "..##......##......##.....##.......##...##....##.##....##",
        ".####.....##########....##.......##....##....##.##....##",
        "##.##.....##########....##.......##....##....##.##....##",
        "#...##....##......##....##.......##....##....##.##....##",
        "....##....##......##....#........#.....##....##.##....##",
        ".....##...##......##...##.......##......##..##...##..##.",
        ".....###..##......##...##.......##......######...######.",
        "......##..##......##...##.......##.......####.....####..",
    };

    // ------------------------------------------------------------------
    //  Шаблоны глифов ЗАГОЛОВКА диалога «Process end» (замер завершён;
    //  чёрный текст на голубой полосе титула, 9 строк, станция
    //  KH7700_0271). Распознаётся заголовок — им dialog отличается от
    //  прочих окон и сообщений.
    // ------------------------------------------------------------------
    static final String[][] GLYPHS_KH_TITLE = {
        {"P", "####.", "#...#", "#...#", "#...#", "#...#", "####.", "#....", "#....", "#...."},
        {"r", "...", "...", "...", "###", "##.", "#..", "#..", "#..", "#.."},
        {"o", "......", "......", "......", ".####.", "#...#.", "#....#", "#....#", "#...#.", ".####."},
        {"c", "....", "....", "....", ".###", "#...", "#...", "#...", "#...", ".###"},
        {"e", "......", "......", "......", ".####.", ".#..#.", "######", "#.....", ".#....", ".####."},
        {"s", "....", "....", "....", ".##.", "#...", ".#..", "..#.", "...#", "###."},
        {"s", "....", "....", "....", ".###", "#...", ".#..", "..##", "...#", "###."},
        {"e", "......", "......", "......", ".####.", ".#..#.", "######", "#.....", ".#....", ".####."},
        {"n", ".....", ".....", ".....", "####.", "##..#", "#...#", "#...#", "#...#", "#...#"},
        {"d", ".....#", ".....#", ".....#", "..####", ".#..##", "#....#", "#....#", ".#..##", ".###.#"},
    };

    // ------------------------------------------------------------------
    //  Шаблоны глифов шрифта ЗНАЧЕНИЙ полей KH7700 (MS Sans Serif, высота
    //  знака 10 px). Собраны с реального скриншота станции (поля «-4.99 C»,
    //  «211226-q», «12 / 21 / 2026», «08: 20», «39», «Soaking … 10.00 …
    //  7.36 …», «Step temperature to 85.0 deg C by 5.0 deg C», «99.0»).
    //  Неизвестный знак распознаётся как '?'.
    // ------------------------------------------------------------------
    static final String[][] GLYPHS_KH = {
        {"0", ".####.", "##..##", "##..##", "##..##", "##..##", "##..##", "##..##", "##..##", "##..##", ".####."},
        {"1", "..##", "####", "..##", "..##", "..##", "..##", "..##", "..##", "..##", "..##"},
        {"2", ".####.", "##..##", "##..##", "....##", "...##.", "..##..", ".##...", "##....", "##....", "######"},
        {"3", ".####.", "##..##", "....##", "....##", "..###.", "....##", "....##", "....##", "##..##", ".####."},
        {"4", "....##", "...###", "..####", "..####", ".##.##", ".##.##", "##..##", "######", "....##", "....##"},
        {"5", "######", "##....", "##....", "##....", "#####.", "##..##", "....##", "....##", "##..##", ".####."},
        {"6", ".####.", "##..##", "##....", "##....", "#####.", "##..##", "##..##", "##..##", "##..##", ".####."},
        {"7", "######", "....##", "...##.", "...##.", "..##..", "..##..", "..##..", ".##...", ".##...", ".##..."},
        {"8", ".####.", "##..##", "##..##", "##..##", ".####.", "##..##", "##..##", "##..##", "##..##", ".####."},
        {"9", ".####.", "##..##", "##..##", "##..##", "##..##", ".#####", "....##", "....##", "##..##", ".####."},
        {".", "..", "..", "..", "..", "..", "..", "..", "##", "##"},
        {"-", "####"},
        {"C", "..####.", ".##..##", "##....#", "##.....", "##.....", "##.....", "##.....", "##....#", ".##..##", "..####."},
        {"q", ".#####", "##..##", "##..##", "##..##", "##..##", "##..##", ".#####", "....##", "....##", "....##"},
    };

    /** Порог бинаризации (тёмный текст на светлой подсветке/белых полях). */
    private static final int DARK_THRESHOLD = 130;
    /** Порог «достаточно красный» для диска Abort (как в W2200). */
    private static final int RED_R_MIN = 140, RED_OTHER_MAX = 95;
    /** Границы размера ядра диска Abort (пиксели). */
    private static final int ABORT_MIN = 11, ABORT_MAX = 20;
    /** Минимальное заполнение bounding box диска (у круга ~0.79). */
    private static final double ABORT_FILL_MIN = 0.6;
    /** Минимальная сторона «белого» пикселя поля (все каналы). */
    private static final int WHITE_MIN = 250;
    /** Порог «светлого» пикселя (яркость) для поля значения. */
    private static final int LIGHT_THRESHOLD = 200;

    // Смещения полей относительно ЛЕВОГО ВЕРХНЕГО угла диска Abort
    // (96 dpi, раскладка окна фиксированная).
    /** Поле температуры камеры: окно поиска относительно диска. */
    private static final int TEMP_DX0 = -30, TEMP_DX1 = 240;
    private static final int TEMP_DY0 = -210, TEMP_DY1 = -150;
    private static final int TEMP_W0 = 150, TEMP_W1 = 280, TEMP_H0 = 14, TEMP_H1 = 30;
    /** Поле имени файла данных: окно поиска относительно диска. */
    private static final int FILE_DX0 = -560, FILE_DX1 = -280;
    private static final int FILE_DY0 = -105, FILE_DY1 = -55;
    private static final int FILE_W0 = 80, FILE_W1 = 160, FILE_H0 = 14, FILE_H1 = 30;

    /** Заголовок: высота строки текста (px). Ширина кластера сверяется
     *  с шириной шаблона TITLE_KH7700 (допуск +8 px на антиалиасинг). */
    private static final int TITLE_H = 9;
    /** Максимальная доля несовпадающих пикселей шаблона заголовка. */
    private static final double TITLE_SCORE_MAX = 0.25;
    /** Полоса панели задач не участвует в поиске заголовка (px от низа). */
    private static final int TASKBAR_SKIP = 50;

    /** Маска тёмных пикселей снимка (яркость < 130), строится один раз. */
    static boolean[][] dark;
    /** Цвета снимка (аргументы analyze) — для поиска красного диска. */
    private static int[] screenRgb;
    static int maskW, maskH;

    /**
     * Полный анализ экрана: снимок (через W2200ScreenAnalyzer — там
     * prepareAwt и диагностика AWTError), поиск Abort и заголовка,
     * OCR полей, аннотирование.
     */
    public static ScreenResult analyze() {
        BufferedImage img = W2200ScreenAnalyzer.captureScreen();
        return analyze(img);
    }

    /**
     * Анализ ГОТОВОГО снимка (без Robot): самопроверка OCR и прогон на
     * сохранённых экранах; ScreenShotSync передаёт тот же снимок, который
     * уже снят для W2200 (окна KH7700 проверяются только когда окна W2200
     * не найдены). present/running сбрасываются, если окно не найдено.
     */
    public static ScreenResult analyze(BufferedImage img) {
        ScreenResult res = new ScreenResult();
        if (img == null) {
            return res;
        }
        res.width = img.getWidth();
        res.height = img.getHeight();
        buildMasks(img);

        // 1) красный диск кнопки Abort -> ACTIVE (идёт измерение)
        int[] disc = findAbortDisc();
        if (disc != null) {
            res.present = true;
            res.running = true;
            res.abortX = disc[0];
            res.abortY = disc[1];
            res.abortW = disc[2] - disc[0] + 1;
            res.abortH = disc[3] - disc[1] + 1;
        }

        // 2) заголовок «KH7700…» -> окно программы на экране. Два вида:
        //    тёмный текст на светлой подсветке Aero (9 px) и СВЕТЛЫЙ
        //    текст на тёмной полосе темы Basic/классика (12 px, экраны
        //    1600x900 — станция 0271)
        int[] title = findTitle();
        if (title != null) {
            res.present = true;
            res.titleX = title[0];
            res.titleY = title[1];
            res.titleW = title[2] - title[0] + 1;
            res.titleH = title[3] - title[1] + 1;
        } else {
            title = findTitleLight();
            if (title != null) {
                res.present = true;
                res.titleX = title[0];
                res.titleY = title[1];
                res.titleW = title[2] - title[0] + 1;
                res.titleH = title[3] - title[1] + 1;
            }
        }

        // 3) диалог «Process end» — замер завершён (сообщение)
        int[] dlg = findProcessEndDialog();
        if (dlg != null) {
            res.present = true;
            res.message = "Process end";
            res.msgX = dlg[0];
            res.msgY = dlg[1];
            res.msgW = dlg[2] - dlg[0] + 1;
            res.msgH = dlg[3] - dlg[1] + 1;
        }

        // 4) поля значений — только в ACTIVE (в PASSIVE панель Run status
        //    скрыта, распознавать нечего)
        if (res.running && disc != null) {
            readValueFields(res, disc[0], disc[1]);
        }

        res.annotatedPng = annotate(img, res);
        return res;
    }

    /**
     * Маски снимка из одной массовой выборки RGB (как в
     * W2200ScreenAnalyzer.buildMasks — один проход вместо попиксельного
     * getRGB): маска тёмных пикселей для OCR и исходные цвета для поиска
     * красного диска.
     */
    private static void buildMasks(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] rgb = img.getRGB(0, 0, w, h, null, 0, w);
        screenRgb = rgb;
        boolean[][] dk = new boolean[h][];
        for (int y = 0; y < h; y++) {
            boolean[] row = new boolean[w];
            int base = y * w;
            for (int x = 0; x < w; x++) {
                int c = rgb[base + x];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int lum = (r * 77 + g * 151 + b * 28) >> 8;
                if (lum < DARK_THRESHOLD) {
                    row[x] = true;
                }
            }
            dk[y] = row;
        }
        dark = dk;
        maskW = w;
        maskH = h;
    }

    /** Цвет пикселя снимка из массовой выборки (0 — вне границ). */
    private static int rgbAt(int x, int y) {
        if (x < 0 || y < 0 || x >= maskW || y >= maskH) {
            return 0;
        }
        return screenRgb[y * maskW + x];
    }

    // ------------------------------------------------------------------
    //  Кнопка Abort (признак ACTIVE)
    // ------------------------------------------------------------------

    /**
     * Красный диск кнопки Abort: связная область (8-связность) «красных»
     * пикселей (R >= 140, G,B <= 95), почти квадратная 11..20 px,
     * заполнение bounding box >= 60 % (у круга ~0.79). Отсеивает: красный
     * X кнопки Close Results (тонкие штрихи, заполнение ~0.24), полосу
     * фона кнопки закрытия окна (широкая и плоская, 44x6), красный текст
     * «Copyright Kolinker…» (глифы 2..10 px), значки панели задач/трея
     * (<= 10 px). Возвращает int[]{x0, y0, x1, y1} или null.
     */
    private static int[] findAbortDisc() {
        boolean[][] seen = new boolean[maskH][maskW];
        int[] stack = new int[maskW * maskH];
        for (int y = 0; y < maskH; y++) {
            int base = y * maskW;
            for (int x = 0; x < maskW; x++) {
                if (seen[y][x]) {
                    continue;
                }
                int c = screenRgb[base + x];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (!(r >= RED_R_MIN && g <= RED_OTHER_MAX && b <= RED_OTHER_MAX)) {
                    continue;
                }
                // заливка 8-связной области красных пикселей
                int sp = 0;
                stack[sp++] = x;
                stack[sp++] = y;
                seen[y][x] = true;
                int x0 = x, x1 = x, y0 = y, y1 = y, area = 0;
                while (sp > 0) {
                    int cy = stack[--sp];
                    int cx = stack[--sp];
                    area++;
                    if (cx < x0) x0 = cx;
                    if (cx > x1) x1 = cx;
                    if (cy < y0) y0 = cy;
                    if (cy > y1) y1 = cy;
                    for (int dy = -1; dy <= 1; dy++) {
                        int ny = cy + dy;
                        if (ny < 0 || ny >= maskH) {
                            continue;
                        }
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = cx + dx;
                            if (nx < 0 || nx >= maskW || seen[ny][nx]) {
                                continue;
                            }
                            int nc = screenRgb[ny * maskW + nx];
                            int nr = (nc >> 16) & 0xFF, ng = (nc >> 8) & 0xFF, nb = nc & 0xFF;
                            if (nr >= RED_R_MIN && ng <= RED_OTHER_MAX && nb <= RED_OTHER_MAX) {
                                seen[ny][nx] = true;
                                stack[sp++] = nx;
                                stack[sp++] = ny;
                            }
                        }
                    }
                }
                int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
                if (bw < ABORT_MIN || bw > ABORT_MAX || bh < ABORT_MIN || bh > ABORT_MAX) {
                    continue;
                }
                if (bw * 4 < bh * 3 || bh * 4 < bw * 3) {
                    continue; // не «почти квадрат» (полоса 44x6 и т.п.)
                }
                if (area < ABORT_FILL_MIN * bw * bh) {
                    continue; // не заполненный диск (X-иконка и т.п.)
                }
                return new int[]{x0, y0, x1, y1};
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    //  Заголовок окна «KH7700…» (признак «программа запущена»)
    // ------------------------------------------------------------------

    /**
     * Слитный кластер «KH7700» в заголовке окна: полосы высотой TITLE_H
     * по всему экрану (кроме панели задач) разбиваются на кластеры тёмных
     * колонок (зазор < 2 px — как на реальных заголовках: K,H,7,7,0,0
     * сливаются в один кластер 38 px); кластер ширины TITLE_W_MIN..MAX
     * сравнивается с шаблоном TITLE_KH7700 со сдвигом ±1 px и порогом
     * несовпадения TITLE_SCORE_MAX (различия ClearType между ACTIVE и
     * PASSIVE — единицы пикселей). Возвращает int[]{x0, y0, x1, y1} или
     * null. Первый найденный (верхний) — заголовок главного окна.
     */
    private static int[] findTitle() {
        int limit = maskH - TASKBAR_SKIP - TITLE_H;
        java.util.List segs = new java.util.ArrayList();
        for (int y0 = 0; y0 <= limit; y0++) {
            // связные отрезки тёмных колонок в полосе y0..y0+TITLE_H-1
            segs.clear();
            int cx0 = -1, cx1 = -1;
            for (int x = 0; x < maskW; x++) {
                boolean colDark = false;
                for (int y = y0; y < y0 + TITLE_H; y++) {
                    if (dark[y][x]) {
                        colDark = true;
                        break;
                    }
                }
                if (colDark) {
                    if (cx0 < 0) {
                        cx0 = x;
                    }
                    cx1 = x;
                } else if (cx0 >= 0) {
                    segs.add(new int[]{cx0, cx1});
                    cx0 = -1;
                }
            }
            if (cx0 >= 0) {
                segs.add(new int[]{cx0, cx1});
            }
            // слияние отрезков с зазором < 2 px: на реальных заголовках
            // знаки «KH7700» сливаются в один кластер 38 px (зазоры 1 px),
            // а соседние слова отделены зазором >= 3 px
            java.util.List merged = new java.util.ArrayList();
            for (int i = 0; i < segs.size(); i++) {
                int[] s = (int[]) segs.get(i);
                if (!merged.isEmpty()) {
                    int[] m = (int[]) merged.get(merged.size() - 1);
                    if (s[0] - m[1] - 1 < 2) {
                        m[1] = s[1];
                        continue;
                    }
                }
                merged.add(new int[]{s[0], s[1]});
            }
            for (int i = 0; i < merged.size(); i++) {
                int[] m = (int[]) merged.get(i);
                if (matchTitle(m[0], m[1], y0)) {
                    return new int[]{m[0], y0, m[1], y0 + TITLE_H - 1};
                }
            }
        }
        return null;
    }

    /**
     * Сравнение кластера полосы с шаблоном «KH7700» со СКОЛЬЗЯЩИМ
     * выравниванием по горизонтали: кластер может быть шире шаблона
     * (антиалиасинг левого края «K», приставшие элементы) — шаблон
     * примеряется в каждой позиции, совпадение — если лучшая позиция
     * укладывается в порог несовпадения TITLE_SCORE_MAX. Кластер уже
     * шаблона (w < tw) или сильно шире (w > tw + 8 — слиплась иконка или
     * соседнее слово) — совпадения нет.
     */
    private static boolean matchTitle(int x0, int x1, int y0) {
        int w = x1 - x0 + 1;
        int tw = TITLE_KH7700[0].length();
        if (w < tw || w > tw + 8) {
            return false;
        }
        if (x1 >= maskW || y0 + TITLE_H > maskH) {
            return false;
        }
        int maxMism = (int) (tw * TITLE_H * TITLE_SCORE_MAX);
        for (int dx = 0; dx <= w - tw; dx++) {
            int mismatches = 0;
            for (int y = 0; y < TITLE_H; y++) {
                for (int x = 0; x < tw; x++) {
                    boolean rv = dark[y0 + y][x0 + dx + x];
                    boolean tv = TITLE_KH7700[y].charAt(x) == '#';
                    if (rv != tv) {
                        mismatches++;
                        if (mismatches > maxMism) {
                            break;
                        }
                    }
                }
                if (mismatches > maxMism) {
                    break;
                }
            }
            if (mismatches <= maxMism) {
                return true;
            }
        }
        return false;
    }

    /**
     * СВЕТЛЫЙ заголовок «KH7700» на тёмной полосе (тема Basic):
     * тёмные полосы экрана (высота 10..40, длина >= 200 — заголовки
     * окон, панель задач исключена) сканируются шаблоном TITLE_KH7700_L
     * со сдвигом по x; «#» шаблона — пиксель НЕ тёмный (текст), «.» —
     * тёмный (фон полосы). Допуск — 25 % пикселей (антиалиасинг).
     * Возвращает int[]{x0, y0, x1, y1} или null.
     */
    static int[] findTitleLight() {
        int tw = TITLE_KH7700_L[0].length();
        int th = TITLE_KH7700_L.length;
        int limit = maskH - TASKBAR_SKIP;
        // тёмные ПОЛОСЫ: строки с >= 300 тёмными пикселями (полоса
        // заголовка окна шире текста, градиент и белые буквы оставляют
        // в строке 700+ тёмных пикселей); полоса — подряд идущие такие
        // строки, x-охват — крайние тёмные колонки полосы
        int y = 0;
        while (y < limit) {
            if (darkCount(y) < 300) {
                y++;
                continue;
            }
            int bandY0 = y, bandY1 = y;
            int bx0 = maskW, bx1 = 0;
            while (bandY1 < limit && darkCount(bandY1) >= 300) {
                for (int x = 0; x < maskW; x++) {
                    if (dark[bandY1][x]) {
                        if (x < bx0) {
                            bx0 = x;
                        }
                        bx1 = x;
                    }
                }
                bandY1++;
            }
            int bandH = bandY1 - bandY0;
            if (bandH >= 10 && bandH <= 40 && bx1 - bx0 + 1 >= 200) {
                // y0 — ВЕРХ текста: знаки могут сидеть ниже края,
                // измеренного на «пустом» участке полосы
                for (int y0 = Math.max(0, bandY0 - 2); y0 <= Math.min(limit - th, bandY1 + 3); y0++) {
                    for (int x0 = Math.max(0, bx0 - 2); x0 + tw <= Math.min(maskW, bx1 + 3); x0++) {
                        if (matchTitleLight(x0, y0)) {
                            return new int[]{x0, y0, x0 + tw - 1, y0 + th - 1};
                        }
                    }
                }
            }
            y = bandY1;
        }
        return null;
    }

    /** Число тёмных пикселей в строке. */
    private static int darkCount(int y) {
        int n = 0;
        for (int x = 0; x < maskW; x++) {
            if (dark[y][x]) {
                n++;
            }
        }
        return n;
    }

    /** Самый длинный тёмный отрезок строки y (>= 200 px) или null. */
    private static int[] longDarkRun(int y) {
        int run = 0, best = 0, bestS = -1, bestE = -1, st = -1;
        for (int x = 0; x < maskW; x++) {
            if (dark[y][x]) {
                if (st < 0) {
                    st = x;
                }
                run++;
            } else {
                if (st >= 0 && run > best) {
                    best = run;
                    bestS = st;
                    bestE = x - 1;
                }
                st = -1;
                run = 0;
            }
        }
        if (st >= 0 && run > best) {
            best = run;
            bestS = st;
            bestE = maskW - 1;
        }
        return best >= 200 ? new int[]{bestS, bestE} : null;
    }

    /** Сравнение шаблона TITLE_KH7700_L в точке (x0, y0): 25 % допуска. */
    private static boolean matchTitleLight(int x0, int y0) {
        int tw = TITLE_KH7700_L[0].length();
        int th = TITLE_KH7700_L.length;
        if (x0 < 0 || y0 < 0 || x0 + tw > maskW || y0 + th > maskH) {
            return false;
        }
        int mism = 0;
        for (int y = 0; y < th && mism * 4 <= tw * th; y++) {
            for (int x = 0; x < tw; x++) {
                boolean light = !dark[y0 + y][x0 + x]; // НЕтёмный пиксель
                boolean tpl = TITLE_KH7700_L[y].charAt(x) == '#';
                if (light != tpl) {
                    mism++;
                }
            }
        }
        return mism * 4 <= tw * th; // <= 25 % несовпадений
    }

    /**
     * Диалог «Process end» (замер завершён): тёмная линия-рамка
     * (150..600 px), под ней — полоса титула (10..40 строк, светлая)
     * с ЧЁРНЫМ заголовком; заголовок читается шаблонами GLYPHS_KH_TITLE
     * и должен содержать «ocess» («Process end»). Рамка главного окна
     * KH7700 и панель задач шире 600 px и не подходят; прочие тексты
     * «ocess» не содержат. Возвращает int[]{x0, y0, x1, y1} (рамка
     * титула) или null.
     */
    static int[] findProcessEndDialog() {
        int limit = maskH - TASKBAR_SKIP;
        for (int y = 0; y < limit - 10; y++) {
            int[] top = longDarkRun(y);
            if (top == null || top[1] - top[0] + 1 < 150) {
                continue;
            }
            // полоса титула: следующая тёмная линия той же ширины 10..40 строками ниже
            for (int d = 10; d <= 40; d++) {
                int yy = y + d;
                if (yy >= limit) {
                    break;
                }
                int[] bot = longDarkRun(yy);
                if (bot == null) {
                    continue;
                }
                if (Math.abs(bot[0] - top[0]) > 6 || Math.abs(bot[1] - top[1]) > 6) {
                    continue; // не рамка этого окна
                }
                // чёрный заголовок в полосе [y+1 .. yy-1]: читаем
                String title = ocrTitleLine(top[0] + 3, y + 3, top[1] - 3, yy - 2);
                if (title != null && title.toLowerCase().indexOf("ocess") >= 0) {
                    return new int[]{top[0], y, top[1], yy};
                }
                break; // полоса найдена и не подошла — следующая y
            }
        }
        return null;
    }

    /**
     * OCR строки титула диалога: кластеры тёмных колонок -> шаблоны
     * GLYPHS_KH_TITLE (пробел при зазоре >= 5). null — глифов нет.
     */
    private static String ocrTitleLine(int x0, int y0, int x1, int y1) {
        StringBuffer sb = new StringBuffer();
        int prevEnd = -1;
        for (int x = x0; x <= x1; x++) {
            boolean colDark = false;
            for (int y = y0; y <= y1; y++) {
                if (dark[y][x]) {
                    colDark = true;
                    break;
                }
            }
            if (colDark) {
                if (prevEnd >= 0 && x - prevEnd - 1 >= 5) {
                    sb.append(' ');
                }
                int gx = x;
                while (gx + 1 <= x1) {
                    boolean next = false;
                    for (int y = y0; y <= y1; y++) {
                        if (dark[y][gx + 1]) {
                            next = true;
                            break;
                        }
                    }
                    if (!next) {
                        break;
                    }
                    gx++;
                }
                sb.append(matchTitleGlyph(x, y0, gx, y1));
                prevEnd = gx;
                x = gx;
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    /** Сопоставление знака титула с GLYPHS_KH_TITLE ('?' — не распознан). */
    private static char matchTitleGlyph(int x0, int y0, int x1, int y1) {
        int gw = x1 - x0 + 1;
        int gh = y1 - y0 + 1;
        if (gw <= 0 || gh <= 0) {
            return '?';
        }
        int firstDark = -1, lastDark = -1;
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                if (dark[y0 + y][x0 + x]) {
                    if (firstDark < 0) {
                        firstDark = y;
                    }
                    lastDark = y;
                }
            }
        }
        if (firstDark < 0) {
            return '?';
        }
        int hgt = lastDark - firstDark + 1;
        char best = '?';
        int bestScore = Integer.MAX_VALUE;
        for (int t = 0; t < GLYPHS_KH_TITLE.length; t++) {
            String[] tpl = GLYPHS_KH_TITLE[t];
            int tw = tpl[1].length();
            int firstTpl = firstDarkRow(tpl), lastTpl = lastDarkRow(tpl);
            if (firstTpl < 0) {
                continue;
            }
            int thgt = lastTpl - firstTpl + 1;
            if (Math.abs(thgt - hgt) > 2 || Math.abs(tw - gw) > 2) {
                continue;
            }
            for (int dy = -1; dy <= 1; dy++) {
                int sc = 0;
                int maxCompare = Math.max(thgt, hgt);
                for (int y = 0; y < maxCompare; y++) {
                    int ry = firstDark + y;
                    int ty = firstTpl + y + dy;
                    for (int x = 0; x < Math.max(tw, gw); x++) {
                        boolean rv = (ry >= 0 && ry < gh && x < gw) && dark[y0 + ry][x0 + x];
                        boolean tv = (ty >= 1 && ty < tpl.length && x < tpl[ty].length())
                                && tpl[ty].charAt(x) == '#';
                        if (rv != tv) {
                            sc++;
                        }
                    }
                }
                if (sc < bestScore) {
                    bestScore = sc;
                    best = tpl[0].charAt(0);
                }
            }
        }
        int cap = gw * hgt / 2 + 3;
        return bestScore > cap ? '?' : best;
    }

    // ------------------------------------------------------------------
    //  Поля значений (ACTIVE): температура камеры и файл данных
    // ------------------------------------------------------------------

    /**
     * Распознавание полей панели «Run status» относительно диска Abort:
     * белые прямоугольники (внутренняя область поля) в окне поиска,
     * OCR их содержимого шаблонами GLYPHS_KH. Значения могут не
     * распознаться (другой масштаб) — результат остаётся пустым.
     */
    private static void readValueFields(ScreenResult res, int discX, int discY) {
        // температура камеры: белый прямоугольник правее/выше диска
        int[] tempBox = findWhiteBox(
                discX + TEMP_DX0, discY + TEMP_DY0, discX + TEMP_DX1, discY + TEMP_DY1,
                TEMP_W0, TEMP_W1, TEMP_H0, TEMP_H1);
        if (tempBox != null) {
            res.tempBoxX = tempBox[0];
            res.tempBoxY = tempBox[1];
            res.tempBoxW = tempBox[2] - tempBox[0] + 1;
            res.tempBoxH = tempBox[3] - tempBox[1] + 1;
            res.tempText = ocrValue(tempBox[0], tempBox[1], tempBox[2], tempBox[3]);
            res.tempValue = parseTemp(res.tempText);
        }
        // имя файла данных: белый прямоугольник левее/выше диска
        int[] fileBox = findWhiteBox(
                Math.max(0, discX + FILE_DX0), Math.max(0, discY + FILE_DY0),
                discX + FILE_DX1, discY + FILE_DY1,
                FILE_W0, FILE_W1, FILE_H0, FILE_H1);
        if (fileBox != null) {
            res.fileBoxX = fileBox[0];
            res.fileBoxY = fileBox[1];
            res.fileBoxW = fileBox[2] - fileBox[0] + 1;
            res.fileBoxH = fileBox[3] - fileBox[1] + 1;
            res.dataFile = ocrValue(fileBox[0], fileBox[1], fileBox[2], fileBox[3]);
        }
    }

    /**
     * Белый прямоугольник поля значения в окне поиска. У полей KH7700
     * белая ТОЛЬКО рамка (1 px) — внутренность светло-серая (240,240,240),
     * поэтому ищется связная «белая» область (все каналы >= WHITE_MIN),
     * bounding box которой совпадает с полем: рамка даёт bbox ровно поля.
     * Заполнение не проверяется (у рамки оно ~10 %); размеры bbox — в
     * границах. Возвращает int[]{x0, y0, x1, y1} или null.
     */
    private static int[] findWhiteBox(int rx0, int ry0, int rx1, int ry1,
                                      int wMin, int wMax, int hMin, int hMax) {
        rx0 = Math.max(0, rx0);
        ry0 = Math.max(0, ry0);
        rx1 = Math.min(maskW - 1, rx1);
        ry1 = Math.min(maskH - 1, ry1);
        if (rx1 - rx0 < wMin || ry1 - ry0 < hMin) {
            return null;
        }
        boolean[][] seen = new boolean[ry1 - ry0 + 1][rx1 - rx0 + 1];
        int[] stack = new int[(rx1 - rx0 + 1) * (ry1 - ry0 + 1)];
        for (int y = ry0; y <= ry1; y++) {
            for (int x = rx0; x <= rx1; x++) {
                if (seen[y - ry0][x - rx0]) {
                    continue;
                }
                int c = rgbAt(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (!(r >= WHITE_MIN && g >= WHITE_MIN && b >= WHITE_MIN)) {
                    continue;
                }
                int sp = 0;
                stack[sp++] = x;
                stack[sp++] = y;
                seen[y - ry0][x - rx0] = true;
                int x0 = x, x1 = x, y0 = y, y1 = y, area = 0;
                while (sp > 0) {
                    int cy = stack[--sp];
                    int cx = stack[--sp];
                    area++;
                    if (cx < x0) x0 = cx;
                    if (cx > x1) x1 = cx;
                    if (cy < y0) y0 = cy;
                    if (cy > y1) y1 = cy;
                    for (int dy = -1; dy <= 1; dy++) {
                        int ny = cy + dy;
                        if (ny < ry0 || ny > ry1) {
                            continue;
                        }
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = cx + dx;
                            if (nx < rx0 || nx > rx1 || seen[ny - ry0][nx - rx0]) {
                                continue;
                            }
                            int nc = rgbAt(nx, ny);
                            int nr = (nc >> 16) & 0xFF, ng = (nc >> 8) & 0xFF, nb = nc & 0xFF;
                            if (nr >= WHITE_MIN && ng >= WHITE_MIN && nb >= WHITE_MIN) {
                                seen[ny - ry0][nx - rx0] = true;
                                stack[sp++] = nx;
                                stack[sp++] = ny;
                            }
                        }
                    }
                }
                int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
                if (bw < wMin || bw > wMax || bh < hMin || bh > hMax) {
                    continue;
                }
                return new int[]{x0, y0, x1, y1};
            }
        }
        return null;
    }

    /**
     * OCR содержимого поля значения: строки тёмных пикселей (высота 5..14),
     * знаки — связные по столбцам области (разделяются любым светлым
     * столбцом), пробел вставляется при зазоре >= 5 px. Порог 5: у шрифта
     * полей зазор после узкой «1» достигает 4 px («211226-q»), межсловный
     * пробел («-4.99 C») — 6 px. Неизвестный знак — '?'.
     */
    static String ocrValue(int x0, int y0, int x1, int y1) {
        StringBuffer sb = new StringBuffer();
        // строка текста внутри поля (значение однострочное)
        int ty0 = -1, ty1 = -1;
        for (int y = y0; y <= y1; y++) {
            int cnt = 0;
            for (int x = x0; x <= x1; x++) {
                if (dark[y][x]) {
                    cnt++;
                }
            }
            if (cnt >= 2) {
                if (ty0 < 0) {
                    ty0 = y;
                }
                ty1 = y;
            }
        }
        if (ty0 < 0 || ty1 - ty0 + 1 < 5 || ty1 - ty0 + 1 > 14) {
            return null;
        }
        int prevEnd = -1;
        for (int x = x0; x <= x1; x++) {
            boolean colDark = false;
            for (int y = ty0; y <= ty1; y++) {
                if (dark[y][x]) {
                    colDark = true;
                    break;
                }
            }
            if (colDark) {
                if (prevEnd >= 0 && x - prevEnd - 1 >= 5) {
                    sb.append(' ');
                }
                // границы знака
                int gx = x;
                while (x + 1 <= x1) {
                    boolean next = false;
                    for (int y = ty0; y <= ty1; y++) {
                        if (dark[y][x + 1]) {
                            next = true;
                            break;
                        }
                    }
                    if (!next) {
                        break;
                    }
                    x++;
                }
                sb.append(matchGlyph(gx, ty0, x, ty1));
                prevEnd = x;
            }
        }
        return sb.toString();
    }

    /** Сопоставление знака с шаблонами GLYPHS_KH ('?' — не распознан). */
    static char matchGlyph(int x0, int y0, int x1, int y1) {
        int gw = x1 - x0 + 1;
        int gh = y1 - y0 + 1;
        if (gw <= 0 || gh <= 0 || x0 < 0 || y0 < 0 || x1 >= maskW || y1 >= maskH) {
            return '?';
        }
        int firstDark = -1, lastDark = -1;
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                if (dark[y0 + y][x0 + x]) {
                    if (firstDark < 0) {
                        firstDark = y;
                    }
                    lastDark = y;
                }
            }
        }
        if (firstDark < 0) {
            return '?';
        }
        int hgt = lastDark - firstDark + 1;
        char best = '?';
        int bestScore = Integer.MAX_VALUE;
        for (int t = 0; t < GLYPHS_KH.length; t++) {
            String[] tpl = GLYPHS_KH[t];
            int tw = tpl[1].length();
            int firstTpl = firstDarkRow(tpl), lastTpl = lastDarkRow(tpl);
            int thgt = lastTpl - firstTpl + 1;
            if (firstTpl < 0) {
                continue;
            }
            if (Math.abs(thgt - hgt) > 2 || Math.abs(tw - gw) > 2) {
                continue;
            }
            for (int dy = -1; dy <= 1; dy++) {
                int sc = 0;
                int maxCompare = Math.max(thgt, hgt);
                for (int y = 0; y < maxCompare; y++) {
                    int ry = firstDark + y;
                    int ty = firstTpl + y + dy;
                    for (int x = 0; x < Math.max(tw, gw); x++) {
                        boolean rv = (ry >= 0 && ry < gh && x < gw) && dark[y0 + ry][x0 + x];
                        boolean tv = (ty >= 1 && ty < tpl.length && x < tpl[ty].length())
                                && tpl[ty].charAt(x) == '#';
                        if (rv != tv) {
                            sc++;
                        }
                    }
                }
                if (sc < bestScore) {
                    bestScore = sc;
                    best = tpl[0].charAt(0);
                }
            }
        }
        int cap = gw * hgt / 2 + 3;
        if (bestScore > cap) {
            return '?';
        }
        return best;
    }

    /** Первая строка шаблона со знаком (#); -1 — шаблон пуст. */
    private static int firstDarkRow(String[] tpl) {
        for (int y = 1; y < tpl.length; y++) {
            if (tpl[y].indexOf('#') >= 0) {
                return y;
            }
        }
        return -1;
    }

    /** Последняя строка шаблона со знаком (#); -1 — шаблон пуст. */
    private static int lastDarkRow(String[] tpl) {
        for (int y = tpl.length - 1; y >= 1; y--) {
            if (tpl[y].indexOf('#') >= 0) {
                return y;
            }
        }
        return -1;
    }

    /**
     * Разбор температуры: «-4.99 C» -> -4.99; «4.99.» (хвостовая точка) ->
     * 4.99; без цифр -> NaN. Как в W2200ScreenAnalyzer.parseTemp.
     */
    public static double parseTemp(String text) {
        if (text == null) {
            return Double.NaN;
        }
        StringBuffer num = new StringBuffer();
        boolean seenDigit = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ((ch >= '0' && ch <= '9') || ch == '-' || ch == '.') {
                if (ch >= '0' && ch <= '9') {
                    seenDigit = true;
                }
                num.append(ch);
            } else if (seenDigit) {
                break;
            }
        }
        while (num.length() > 0 && num.charAt(num.length() - 1) == '.') {
            num.deleteCharAt(num.length() - 1);
        }
        if (!seenDigit) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(num.toString());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    // ------------------------------------------------------------------
    //  Аннотирование скриншота
    // ------------------------------------------------------------------

    /**
     * Рамки и подписи на копии снимка: ACTIVE — красная рамка диска
     * Abort + синие рамки полей температуры и файла + подпись состояния с
     * значениями; PASSIVE — синяя рамка заголовка + подпись «Ожидание».
     * Возвращает PNG в байтах.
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
            boolean boxed = false;
            if (res.running && res.abortW > 0) {
                // рамка диска Abort (ACTIVE)
                g.setColor(new java.awt.Color(0xCC0000));
                g.setStroke(new java.awt.BasicStroke(3f));
                g.drawRect(res.abortX - 6, res.abortY - 6, res.abortW + 12, res.abortH + 12);
                boxed = true;
            }
            if (res.msgW > 0) {
                // рамка диалога «Process end» (замер завершён)
                g.setColor(new java.awt.Color(0xCC0000));
                g.setStroke(new java.awt.BasicStroke(3f));
                g.drawRect(res.msgX - 4, res.msgY - 4, res.msgW + 8, res.msgH + 8);
                boxed = true;
            }
            if (res.titleW > 0) {
                // рамка заголовка окна «KH7700…»
                g.setColor(new java.awt.Color(0x0033CC));
                g.setStroke(new java.awt.BasicStroke(2f));
                g.drawRect(res.titleX - 4, res.titleY - 3, res.titleW + 8, res.titleH + 6);
            }
            if (res.tempBoxW > 0) {
                g.setColor(new java.awt.Color(0x0033CC));
                g.setStroke(new java.awt.BasicStroke(2f));
                g.drawRect(res.tempBoxX - 3, res.tempBoxY - 3, res.tempBoxW + 6, res.tempBoxH + 6);
            }
            if (res.fileBoxW > 0) {
                g.setColor(new java.awt.Color(0x0033CC));
                g.setStroke(new java.awt.BasicStroke(2f));
                g.drawRect(res.fileBoxX - 3, res.fileBoxY - 3, res.fileBoxW + 6, res.fileBoxH + 6);
            }
            // подпись состояния
            String label;
            if (res.present) {
                label = "KH7700: " + res.stateRu();
                if (res.running) {
                    if (res.tempText != null && res.tempText.length() > 0) {
                        label += "  Температура камеры: " + res.tempText;
                    }
                    if (res.dataFile != null && res.dataFile.length() > 0) {
                        label += "  Файл: " + res.dataFile;
                    }
                } else if (res.message != null) {
                    label = "KH7700: Замер завершён (" + res.message + ")";
                }
            } else {
                label = "KH7700: окна на экране не найдены";
            }
            int lx, ly;
            if (boxed) {
                lx = Math.max(10, res.abortX - 200);
                ly = res.abortY - 24;
            } else if (res.titleW > 0) {
                lx = res.titleX;
                ly = res.titleY - 10;
            } else {
                lx = 20;
                ly = 30;
            }
            if (ly < 22) {
                ly = 30;
            }
            g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 16));
            int tw = g.getFontMetrics().stringWidth(label) + 8;
            g.setColor(new java.awt.Color(0, 0, 0, 200));
            g.fillRect(lx - 2, ly - 18, tw, 24);
            g.setColor(java.awt.Color.WHITE);
            g.drawString(label, lx + 2, ly);
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            System.err.println("[KH7700ScreenAnalyzer] annotate failed: " + t);
            return null;
        }
    }
}
