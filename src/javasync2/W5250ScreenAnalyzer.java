package javasync2;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

/**
 * Анализ скриншотов экрана установки W-5250S (Saunders W-5250S Plater —
 * установка напыления/измерения кристаллов; на экране станции открыты окна
 * «... - 250C Network Analyzer [SERVER 1]» и «... - W-5250S Plater»).
 *
 * У установки ОДИН рабочий процесс, состояние определяется по СТРОКЕ
 * СТАТУСА в статус-баре окна W-5250S Plater (нижнее окно, классический
 * статус-бар Windows: светло-серая панель в самом низу окна, текст
 * слева): «Ready» — стоит, «Measuring…» — работа (измерение), «Plating…»
 * — работа (напыление). Текст сообщения может немного отличаться
 * (Positioning и т.п.) — любое распознанное сообщение, кроме «Ready»,
 * считается работой. ДРУГИЕ ПАРАМЕТРЫ установки (цели, частоты,
 * положение) НЕ снимаются — только старт/стоп.
 *
 * Признак «окно W-5250S на экране» — надпись «W-5250S» в левом нижнем
 * углу окна Plater (футер окна: тёмный текст на светлом фоне). Слитный
 * кластер «W-5250S» (44x9, зазоры между знаками 1 px, шрифт MS Sans
 * Serif 8) ищется шаблонным OCR по всему экрану, кроме полосы панели
 * задач. Статус-бар читается в окне ПОД футером: ищется нижняя граница
 * окна (сплошная тёмная строка во всю ширину окна), текст статуса —
 * последняя строка текста в полосе 30 строк над ней (левая панель
 * статус-бара, x от футера -10..+450). Статус-бар верхнего окна
 * (Network Analyzer) во время работы может быть закрыт модальным
 * диалогом «Measure All Crystals», поэтому читается именно окно Plater.
 *
 * Скриншот аннотируется: рамка надписи «W-5250S» (идентификация
 * установки) и рамка строки статуса цветом состояния (зелёный —
 * работа, красный — стоим), подпись состояния крупным шрифтом.
 *
 * Самопроверка на реальных скриншотах станции — test/javasync2/
 * W5250SelfTest (файлы test/data/W5250S_STOP_Ready.png и
 * W5250S_RUN_Measuring.png; вариант «Plating…» проверяется на
 * синтетическом снимке — глифы надписи «Plating» с реального экрана
 * дорисовываются в статус-бар стоп-кадра; плюс отрицательная проверка:
 * на скриншотах W2200/KH7700/TTS-100 окно W-5250S найдено быть не
 * должно — таблицы и панели других установок дают кластеры похожей
 * ширины, отсекаются порогом совпадения 10 %).
 *
 * Java 1.6, без внешних библиотек. Снимок экрана — через
 * W2200ScreenAnalyzer.captureScreen() (prepareAwt и диагностика AWTError
 * там же, отдельный Robot для W-5250S не нужен).
 */
public class W5250ScreenAnalyzer {

    /** Состояние: работа (Measuring…/Plating…/другое сообщение). */
    public static final String STATE_RUN = "RUN";
    /** Состояние: стоит (Ready). */
    public static final String STATE_STOP = "STOP";
    /** Окно найдено, но строка статуса не распозналась. */
    public static final String STATE_UNKNOWN = "UNKNOWN";
    /** Режим работы: измерение («Measuring…»). */
    public static final String MODE_MEASURE = "MEASURE";
    /** Режим работы: напыление («Plating…»). */
    public static final String MODE_PLATING = "PLATING";
    /** Режим работы: другое сообщение. */
    public static final String MODE_OTHER = "OTHER";

    /**
     * Результат анализа экрана W-5250S: состояние единственного процесса
     * установки + аннотированный PNG.
     */
    public static class ScreenResult {
        /** Окно W-5250S Plater найдено (надпись «W-5250S» в футере). */
        public boolean present;
        /** RUN — работа (Measuring…/Plating…/…), STOP — стоит (Ready). */
        public boolean running;
        /** Состояние: RUN | STOP | UNKNOWN. */
        public String state;
        /** Режим работы: MEASURE | PLATING | OTHER | "" (для STOP/UNKNOWN). */
        public String mode;
        /** Текст строки статуса (OCR; null — не распознан). */
        public String statusText;
        /** Рамка надписи «W-5250S» в футере окна (0 — не найдена). */
        public int footerX, footerY, footerW, footerH;
        /** Рамка строки статуса (0 — не найдена). */
        public int statusX, statusY, statusW, statusH;
        /** Аннотированный PNG (null — аннотировать не удалось). */
        public byte[] annotatedPng;
        /** Размер снимка (0 — снимок не удался). */
        public int width, height;

        /** Состояние по-русски для журналов и подписи на скриншоте. */
        public String stateRu() {
            if (STATE_RUN.equals(state)) {
                if (MODE_MEASURE.equals(mode)) {
                    return "Работаем (измерение)";
                }
                if (MODE_PLATING.equals(mode)) {
                    return "Работаем (напыление)";
                }
                return "Работаем";
            }
            if (STATE_STOP.equals(state)) {
                return "Стоим (Ready)";
            }
            return "Статус не распознан";
        }
    }

    // ------------------------------------------------------------------
    //  Шаблон надписи «W-5250S» из футера окна Plater (тёмный текст на
    //  светлом фоне, MS Sans Serif 8, высота 9 px, ширина 44 px; зазоры
    //  между знаками 1 px — кластер цельный). Снят с реальных скриншотов
    //  станции (STOP и RUN — пиксели одинаковы).
    // ------------------------------------------------------------------
    static final String[] FOOTER_W5250S = {
        "#.........#....#####..###..#####..###...###.",
        "#.........#....#.....#...#.#.....#...#.#...#",
        ".#...#...#.....#.........#.#.....#...#.#....",
        ".#...#...#.....####......#.####..#...#.#....",
        ".#...#...#.....#...#....#..#...#.#...#..###.",
        "..#.#.#.#...##.....#...#.......#.#...#.....#",
        "..#.#.#.#..........#..#........#.#...#.....#",
        "...#...#.......#...#.#.....#...#.#...#.#...#",
        "...#...#........###..#####..###...###...###.",
    };

    // ------------------------------------------------------------------
    //  Шаблоны глифов шрифта статуса/подписей W-5250S (MS Sans Serif 8).
    //  Собраны с реальных скриншотов станции: строка статуса «Ready»
    //  (стоп-кадр) и «Measuring…» (кадр работы), подписи полей окна
    //  Plater «Plating FR Target» / «Position» (шрифт подписей
    //  отрисовывается чуть иначе — знаки даны вторыми вариантами),
    //  футер «W-5250S» (цифры и заглавные). Один знак может иметь
    //  НЕСКОЛЬКО вариантов растра — matchGlyph выбирает лучший по score.
    // ------------------------------------------------------------------
    static final String[][] GLYPHS_W5250 = {
        // «Ready» — статус-бар, стоп-кадр
        {"R", "####..", "#...#.", "#...#.", "#...#.", "####..", "#..#..", "#...#.", "#....#"},
        {"e", ".###.", "#...#", "#####", "#....", "#...#", ".###."},
        {"a", ".###.", "....#", ".####", "#...#", "#...#", ".####"},
        {"d", "....#", "....#", "....#", ".####", "#...#", "#...#", "#...#", "#...#", ".####"},
        {"y", "#...#", "#...#", ".#.#.", ".#.#.", "..#..", "..#..", ".#...", ".#..."},
        // «Measuring…» — статус-бар, кадр работы
        {"M", "##...##", "##...##", "#.#.#.#", "#.#.#.#", "#..#..#", "#..#..#", "#.....#", "#.....#"},
        {"s", ".###", "#...", "##..", "..##", "...#", "###."},
        {"u", "#...#", "#...#", "#...#", "#...#", "#...#", ".####"},
        {"r", "#.#", "##.", "#..", "#..", "#..", "#.."},
        {"i", "#", ".", "#", "#", "#", "#", "#", "#"},
        {"n", "####.", "#...#", "#...#", "#...#", "#...#", "#...#"},
        {"g", ".####", "#...#", "#...#", "#...#", "#...#", ".####", "....#", ".###."},
        {".", "#", "#"},
        // «Plating» — подпись поля (шрифт подписей, вторые варианты)
        {"P", "#####.", "#....#", "#....#", "#....#", "#####.", "#.....", "#.....", "#.....", "#....."},
        {"l", "#", "#", "#", "#", "#", "#", "#", "#", "#"},
        {"t", "#.", "#.", "##", "#.", "#.", "#.", "#.", ".#"},
        {"i", "#", ".", ".", "#", "#", "#", "#", "#", "#"},
        {"n", "#.##.", "##..#", "#...#", "#...#", "#...#", "#...#"},
        {"g", ".####", "#...#", "#...#", "#...#", "#...#", ".####", "....#", "####."},
        // «FR Target» / «Position» — подписи полей
        {"F", "#####", "#....", "#....", "#....", "####.", "#....", "#....", "#....", "#...."},
        {"R", "#####.", "#....#", "#....#", "#....#", "#####.", "#....#", "#....#", "#....#", "#....#"},
        {"T", "#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."},
        {"r", "##", "#.", "#.", "#.", "#.", "#."},
        {"o", ".###.", "#...#", "#...#", "#...#", "#...#", ".###."},
        {"s", ".##.", "#..#", ".#..", "..#.", "#..#", ".##."},
        // футер «W-5250S» — цифры и заглавные
        {"W", "#.........#", "#.........#", ".#...#...#.", ".#...#...#.", ".#...#...#.", "..#.#.#.#..", "..#.#.#.#..", "...#...#...", "...#...#..."},
        {"-", "##"},
        {"5", "#####", "#....", "#....", "####.", "#...#", "....#", "....#", "#...#", ".###."},
        {"2", ".###.", "#...#", "....#", "....#", "...#.", "..#..", ".#...", "#....", "#####"},
        {"0", ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
        {"S", ".###.", "#...#", "#....", "#....", ".###.", "....#", "....#", "#...#", ".###."},
    };

    /** Порог бинаризации (тёмный текст на светлом фоне окон). */
    private static final int DARK_THRESHOLD = 130;
    /** Высота шаблона «W-5250S» (px). */
    private static final int FOOTER_H = 9;
    /**
     * Максимальная доля несовпадающих пикселей шаблона футера. 10 %, а не
     * 25 %, как у заголовка KH7700: реальный футер на скриншотах станции
     * совпадает с шаблоном ПОЛНОСТЬЮ (0 расхождений), а цифровые таблицы
     * панелей TTS-100 при 25 % давали ложные совпадения (88..96 из 396);
     * 10 % (39) отсекает их с запасом, оставляя допуск на артефакты JPEG.
     */
    private static final double FOOTER_SCORE_MAX = 0.10;
    /** Полоса панели задач не участвует в поиске футера (px от низа). */
    private static final int TASKBAR_SKIP = 70;
    /** Нижняя граница окна: сплошная тёмная строка не короче (px). */
    private static final int BORDER_RUN_MIN = 500;
    /** Поиск границы окна не дальше (px под футером). */
    private static final int BORDER_MAX_DIST = 300;
    /** Полоса статуса над границей окна: [border-30, border-3]. */
    private static final int STATUS_BAND_UP = 30, STATUS_BAND_DOWN = 3;
    /** Полоса OCR статуса по x относительно футера: [fx-10, fx+450]. */
    private static final int STATUS_DX0 = -10, STATUS_DX1 = 450;
    /** Высота строки статуса (px). */
    private static final int STATUS_MIN_H = 5, STATUS_MAX_H = 14;
    /** Выносные элементы глифов (хвост «g»): расширение строки (px). */
    private static final int DESCENDER_EXTEND = 4;
    /** Рамка/линия статус-бара темнее текста: колонка тёмная за пределами
     *  строки на (px) — признак рамки, а не глифа. */
    private static final int BORDER_ARTIFACT_GAP = 5;
    /** Пробел между словами при зазоре >= (px). */
    private static final int SPACE_GAP = 5;

    /** Маска тёмных пикселей снимка (яркость < 130), строится один раз. */
    static boolean[][] dark;
    static int maskW, maskH;

    /**
     * Полный анализ экрана: снимок (через W2200ScreenAnalyzer — там
     * prepareAwt и диагностика AWTError), поиск окна W-5250S, чтение
     * строки статуса, аннотирование.
     */
    public static ScreenResult analyze() {
        BufferedImage img = W2200ScreenAnalyzer.captureScreen();
        return analyze(img);
    }

    /**
     * Анализ ГОТОВОГО снимка (без Robot): самопроверка OCR и прогон на
     * сохранённых экранах; ScreenShotSync передаёт тот же снимок, который
     * уже снят для W2200/KH7700/TTS-100 (окно W-5250S проверяется, когда
     * окна остальных установок не найдены). present сбрасывается, если
     * окно не найдено.
     */
    public static ScreenResult analyze(BufferedImage img) {
        ScreenResult res = new ScreenResult();
        if (img == null) {
            return res;
        }
        res.width = img.getWidth();
        res.height = img.getHeight();
        buildMasks(img);

        // 1) надпись «W-5250S» в футере окна Plater -> окно на экране
        int[] footer = findFooter();
        if (footer == null) {
            res.annotatedPng = annotate(img, res);
            return res;
        }
        res.present = true;
        res.footerX = footer[0];
        res.footerY = footer[1];
        res.footerW = footer[2] - footer[0] + 1;
        res.footerH = footer[3] - footer[1] + 1;

        // 2) строка статуса в статус-баре окна (под футером, у нижней
        //    границы окна) -> старт/стоп
        int borderY = findWindowBottom(footer[3]);
        if (borderY > 0) {
            int[] box = new int[4];
            String text = readStatus(footer[0], borderY, box);
            res.statusText = text;
            res.state = classify(text);
            res.running = STATE_RUN.equals(res.state);
            res.mode = STATE_RUN.equals(res.state) ? modeOf(text) : "";
            if (box[2] > box[0]) {
                res.statusX = box[0];
                res.statusY = box[1];
                res.statusW = box[2] - box[0] + 1;
                res.statusH = box[3] - box[1] + 1;
            }
        } else {
            res.state = STATE_UNKNOWN;
        }
        res.annotatedPng = annotate(img, res);
        return res;
    }

    /** Маска тёмных пикселей из одной массовой выборки RGB (как в KH7700). */
    private static void buildMasks(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] rgb = img.getRGB(0, 0, w, h, null, 0, w);
        boolean[][] dk = new boolean[h][];
        for (int y = 0; y < h; y++) {
            boolean[] row = new boolean[w];
            int base = y * w;
            for (int x = 0; x < w; x++) {
                int c = rgb[base + x];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if ((r * 77 + g * 151 + b * 28) >> 8 < DARK_THRESHOLD) {
                    row[x] = true;
                }
            }
            dk[y] = row;
        }
        dark = dk;
        maskW = w;
        maskH = h;
    }

    // ------------------------------------------------------------------
    //  Надпись «W-5250S» в футере окна (признак «программа запущена»)
    // ------------------------------------------------------------------

    /**
     * Слитный кластер «W-5250S» в футере окна Plater: полосы высотой
     * FOOTER_H по всему экрану (кроме панели задач) разбиваются на
     * кластеры тёмных колонок (зазор < 2 px — знаки «W-5250S» сливаются
     * в один кластер 44 px, соседний текст отстоит дальше); кластер
     * ширины шаблона..шаблона+8 сравнивается с шаблоном FOOTER_W5250S со
     * сдвигом и порогом несовпадения FOOTER_SCORE_MAX (10 %). Возвращает
     * int[]{x0, y0, x1, y1} или null.
     */
    static int[] findFooter() {
        int limit = maskH - TASKBAR_SKIP - FOOTER_H;
        java.util.List segs = new java.util.ArrayList();
        for (int y0 = 0; y0 <= limit; y0++) {
            // связные отрезки тёмных колонок в полосе y0..y0+FOOTER_H-1
            segs.clear();
            int cx0 = -1, cx1 = -1;
            for (int x = 0; x < maskW; x++) {
                boolean colDark = false;
                for (int y = y0; y < y0 + FOOTER_H; y++) {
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
            // слияние отрезков с зазором < 2 px: знаки «W-5250S» сливаются
            // в один кластер (зазоры 1 px), соседние слова — нет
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
                if (matchFooter(m[0], m[1], y0)) {
                    return new int[]{m[0], y0, m[1], y0 + FOOTER_H - 1};
                }
            }
        }
        return null;
    }

    /**
     * Сравнение кластера полосы с шаблоном «W-5250S» со СКОЛЬЗЯЩИМ
     * выравниванием по горизонтали (кластер может быть шире шаблона —
     * приставшие пиксели антиалиасинга). Совпадение — если лучшая
     * позиция укладывается в порог несовпадения FOOTER_SCORE_MAX.
     */
    private static boolean matchFooter(int x0, int x1, int y0) {
        int tw = FOOTER_W5250S[0].length();
        int w = x1 - x0 + 1;
        if (w < tw || w > tw + 8) {
            return false;
        }
        if (x1 >= maskW || y0 + FOOTER_H > maskH) {
            return false;
        }
        int maxMism = (int) (tw * FOOTER_H * FOOTER_SCORE_MAX);
        for (int dx = 0; dx <= w - tw; dx++) {
            int mismatches = 0;
            for (int y = 0; y < FOOTER_H; y++) {
                for (int x = 0; x < tw; x++) {
                    boolean rv = dark[y0 + y][x0 + dx + x];
                    boolean tv = FOOTER_W5250S[y].charAt(x) == '#';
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

    // ------------------------------------------------------------------
    //  Строка статуса в статус-баре окна W-5250S
    // ------------------------------------------------------------------

    /**
     * Нижняя граница окна W-5250S: сплошная тёмная строка (отрезок
     * >= BORDER_RUN_MIN px) в полосе BORDER_MAX_DIST под футером.
     * Статус-бар — последняя полоса окна, строка статуса примыкает к
     * границе сверху. Возвращает y границы или -1.
     */
    private static int findWindowBottom(int footerY1) {
        int yMax = Math.min(maskH - 1, footerY1 + BORDER_MAX_DIST);
        for (int y = footerY1 + 1; y <= yMax; y++) {
            int run = 0, best = 0;
            for (int x = 0; x < maskW; x++) {
                if (dark[y][x]) {
                    run++;
                    if (run > best) {
                        best = run;
                    }
                } else {
                    run = 0;
                }
            }
            if (best >= BORDER_RUN_MIN) {
                return y;
            }
        }
        return -1;
    }

    /**
     * Строка статуса в полосе [borderY-30, borderY-3] над нижней
     * границей окна (левая панель статус-бара, x = футер-10..футер+450).
     * Берётся НИЖНЯЯ строка текста (статус-бар — последний элемент
     * окна); строка расширяется вверх/вниз на выносные элементы глифов
     * (точка «i», хвост «g»). Из найденных глифов выбрасываются колонки
     * РАМКИ статус-бара — вертикальные линии, тёмные за пределами
     * строки (линия светлее текста, но у некоторых тем темнее порога).
     * Возвращает текст OCR или null; boxOut — рамка текста.
     */
    private static String readStatus(int footerX, int borderY, int[] boxOut) {
        int x0 = Math.max(0, footerX + STATUS_DX0);
        int x1 = Math.min(maskW - 1, footerX + STATUS_DX1);
        int y0 = Math.max(0, borderY - STATUS_BAND_UP);
        int y1 = Math.max(0, borderY - STATUS_BAND_DOWN);
        if (x1 - x0 < 20 || y1 - y0 < STATUS_MIN_H) {
            return null;
        }
        // строки текста: строки с >= 2 тёмными пикселями
        java.util.List lines = new java.util.ArrayList();
        boolean inLine = false;
        int start = 0;
        for (int y = y0; y <= y1; y++) {
            int cnt = 0;
            for (int x = x0; x <= x1; x++) {
                if (dark[y][x]) {
                    cnt++;
                }
            }
            if (cnt >= 2 && !inLine) {
                inLine = true;
                start = y;
            } else if (cnt < 2 && inLine) {
                inLine = false;
                if (y - start >= STATUS_MIN_H) {
                    lines.add(new int[]{start, y - 1});
                }
            }
        }
        if (inLine && y1 + 1 - start >= STATUS_MIN_H) {
            lines.add(new int[]{start, y1});
        }
        if (lines.isEmpty()) {
            return null;
        }
        // нижняя строка + выносные элементы глифов (точка «i» сверху,
        // хвост «g» снизу): расширяем, пока в строке есть тёмные пиксели
        int[] ln = (int[]) lines.get(lines.size() - 1);
        int ly0 = ln[0], ly1 = ln[1];
        for (int k = 0; k < 3 && ly0 - 1 >= y0 && rowHasDark(x0, x1, ly0 - 1); k++) {
            ly0--;
        }
        for (int k = 0; k < DESCENDER_EXTEND && ly1 + 1 <= y1 && rowHasDark(x0, x1, ly1 + 1); k++) {
            ly1++;
        }
        if (ly1 - ly0 + 1 > STATUS_MAX_H + DESCENDER_EXTEND) {
            return null; // слишком высокая строка — не текст статуса
        }
        // глифы: связные отрезки тёмных колонок, разделённые светлыми
        java.util.List glyphs = new java.util.ArrayList();
        int gx0 = -1;
        for (int x = x0; x <= x1; x++) {
            boolean colDark = false;
            for (int y = ly0; y <= ly1; y++) {
                if (dark[y][x]) {
                    colDark = true;
                    break;
                }
            }
            if (colDark) {
                if (gx0 < 0) {
                    gx0 = x;
                }
            } else if (gx0 >= 0) {
                glyphs.add(new int[]{gx0, x - 1});
                gx0 = -1;
            }
        }
        if (gx0 >= 0) {
            glyphs.add(new int[]{gx0, x1});
        }
        if (glyphs.isEmpty()) {
            return null;
        }
        // OCR + рамка текста; рамка статус-бара (вертикальная линия,
        // тёмная за пределами строки текста) отбрасывается
        StringBuffer sb = new StringBuffer();
        int prevEnd = -1, bx0 = -1, bx1 = -1;
        for (int i = 0; i < glyphs.size(); i++) {
            int[] g = (int[]) glyphs.get(i);
            if (isBorderArtifact(g[0], g[1], ly0, ly1, borderY)) {
                prevEnd = g[1];
                continue;
            }
            if (prevEnd >= 0 && g[0] - prevEnd - 1 >= SPACE_GAP) {
                sb.append(' ');
            }
            sb.append(matchGlyph(g[0], ly0, g[1], ly1));
            if (bx0 < 0) {
                bx0 = g[0];
            }
            bx1 = g[1];
            prevEnd = g[1];
        }
        if (bx0 < 0 || sb.length() == 0) {
            return null;
        }
        boxOut[0] = bx0;
        boxOut[1] = ly0;
        boxOut[2] = bx1;
        boxOut[3] = ly1;
        return sb.toString();
    }

    /** Есть ли тёмный пиксель в строке y (диапазон x0..x1). */
    private static boolean rowHasDark(int x0, int x1, int y) {
        for (int x = x0; x <= x1; x++) {
            if (dark[y][x]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Рамка статус-бара, а не глиф: колонки кластера тёмные за
     * пределами строки текста (выше ly0-BORDER_ARTIFACT_GAP или ниже
     * ly1+BORDER_ARTIFACT_GAP, не дальше нижней границы окна) —
     * вертикальная линия рамки; глиф не выходит за строку дальше
     * выносных элементов.
     */
    private static boolean isBorderArtifact(int gx0, int gx1, int ly0, int ly1, int borderY) {
        int upY = ly0 - BORDER_ARTIFACT_GAP;
        int downY = Math.min(ly1 + BORDER_ARTIFACT_GAP, borderY - 2);
        if (upY >= 0) {
            for (int x = gx0; x <= gx1; x++) {
                if (dark[upY][x]) {
                    return true;
                }
            }
        }
        if (downY > ly1 && downY < maskH) {
            for (int x = gx0; x <= gx1; x++) {
                if (dark[downY][x]) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Сопоставление знака с шаблонами GLYPHS_W5250 (лучшее попиксельное
     * совпадение с выравниванием по вертикали ±1; допуск размера ±2,
     * порог расхождений gw*hgt/2+3). '?' — не распознан.
     */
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
        for (int t = 0; t < GLYPHS_W5250.length; t++) {
            String[] tpl = GLYPHS_W5250[t];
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

    // ------------------------------------------------------------------
    //  Классификация строки статуса
    // ------------------------------------------------------------------

    /**
     * Состояние по тексту статуса. «Ready» — стоит; сообщение работы
     * может немного отличаться (на контрольном кадре — «Measuring…»,
     * возможен вариант «Plating…» — напыление), поэтому любое ДРУГОЕ
     * распознанное сообщение считается работой. Пустое — UNKNOWN
     * (строки статуса не видно). Фрагменты «ead»/«ady» покрывают
     * «Ready» с нераспознанным знаком (R?ady, Rea?y -> ead/ady…):
     * остальные знаки слова — характерные глифы.
     */
    public static String classify(String text) {
        if (text == null || text.trim().length() == 0) {
            return STATE_UNKNOWN;
        }
        String t = text.toLowerCase();
        if (t.indexOf("ead") >= 0 || t.indexOf("ady") >= 0) {
            return STATE_STOP;
        }
        return STATE_RUN;
    }

    /**
     * Режим работы по тексту статуса: MEASURE («Measuring…» — фрагменты
     * «easu»/«eas»), PLATING («Plating…» — фрагменты «lati»/«ating»/
     * «ting»; вариант с нераспознанным знаком посередине тоже должен
     * определяться), OTHER (любое другое рабочее сообщение). Для
     * STOP/UNKNOWN — "".
     */
    public static String modeOf(String text) {
        if (text == null || text.trim().length() == 0) {
            return "";
        }
        String t = text.toLowerCase();
        if (t.indexOf("easu") >= 0 || t.indexOf("eas") >= 0) {
            return MODE_MEASURE;
        }
        if (t.indexOf("lati") >= 0 || t.indexOf("ating") >= 0 || t.indexOf("ting") >= 0) {
            return MODE_PLATING;
        }
        return MODE_OTHER;
    }

    // ------------------------------------------------------------------
    //  Аннотирование скриншота
    // ------------------------------------------------------------------

    /**
     * Рамки и подписи на копии снимка: синяя рамка надписи «W-5250S»
     * (идентификация установки), рамка строки статуса цветом состояния
     * (зелёный — работа, красный — стоит) и подпись состояния крупным
     * шрифтом. Возвращает PNG в байтах.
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
            String label;
            int lx, ly;
            if (res.present) {
                if (res.footerW > 0) {
                    g.setColor(new java.awt.Color(0x0033CC));
                    g.setStroke(new java.awt.BasicStroke(2f));
                    g.drawRect(res.footerX - 4, res.footerY - 3, res.footerW + 8, res.footerH + 6);
                }
                if (res.statusW > 0) {
                    g.setColor(new java.awt.Color(res.running ? 0x009900 : 0xCC0000));
                    g.setStroke(new java.awt.BasicStroke(3f));
                    g.drawRect(res.statusX - 4, res.statusY - 3, res.statusW + 8, res.statusH + 6);
                }
                label = "W-5250S: " + res.stateRu()
                        + (res.statusText != null && res.statusText.length() > 0
                        ? " — " + res.statusText : "");
                lx = res.statusW > 0 ? res.statusX : res.footerX;
                ly = res.statusW > 0 ? res.statusY - 24 : res.footerY - 10;
            } else {
                label = "W-5250S: окно на экране не найдено";
                lx = 20;
                ly = 30;
            }
            if (ly < 22) {
                ly = Math.min(30, src.getHeight() - 8);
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
            System.err.println("[W5250ScreenAnalyzer] annotate failed: " + t);
            return null;
        }
    }
}
