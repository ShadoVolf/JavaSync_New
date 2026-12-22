package javasync2;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Анализ скриншотов экрана установки TTS-100 (Temperature Test,
 * «Temperature Test - [Production Test]»).
 *
 * У установки ДВЕ камеры: панель ПЕРВОЙ камеры — сверху, ВТОРОЙ — снизу
 * (одинаковые панели «Temperature: …» с шагом 280 px). Статус каждой
 * камеры определяется по СТРОКЕ СООБЩЕНИЯ в утопленном статус-боксе
 * панели (широкая светлая рамка с тёмной верхней кромкой x≈35..767,
 * высота ~24 px): «Soaking.... Soak time left: 214», «Idle», «Test
 * complete», «Measuring…», «Positioning…», «Error …» и т.п.
 *
 * Классификация сообщения (регистр не важен):
 *   - содержит «rror»                      -> ERROR (ошибка);
 *   - содержит «idle» или «omplete»        -> IDLE (тест завершён/простой);
 *   - содержит «oaking»/«oak», «eas», «ositio», иначе непустое -> RUN
 *     (работа: Soaking/Measure/Position — варианты возможны).
 * «rror»/«omplete»/«eas» намеренно взяты без первых букв: заглавных E и C
 * и строчной c этого шрифта на экране нет (проверено на реальном скришоте)
 * — классификация не зависит от них.
 *
 * Дополнительно распознаётся ТЕКУЩАЯ ТЕМПЕРАТУРА камеры — крупные цифры
 * в блоке «Temperature:» слева над статус-боксом (высота ~23 px,
 * «79.98»); нераспознанные цифры дают '?' (значение остаётся NaN).
 *
 * Текст статуса и подписи панели — СЕРЫЙ (яркость 140..180 на фоне 232),
 * поэтому маска строится с порогом 200. Шрифт панели (Tahoа-подобный,
 * высота прописных 12 px) отличается от шрифтов меню (10 px) и статус-бара
 * (9 px) — сопоставление шаблонов МАСШТАБИРУЮЩЕЕ: шаблон растягивается
 * (nearest neighbor) под размер найденного глифа, поэтому цифры из мелкого
 * текста подходят и к крупным.
 *
 * Скриншот аннотируется: рамка статус-бокса каждой камеры цветом состояния
 * (работа — зелёный, ожидание — синий, ошибка — красный), рамка температуры,
 * подписи состояния у каждой камеры и сводка сверху.
 *
 * Самопроверка на реальном скриншоте станции — test/javasync2/TTSSelfTest
 * (файл test/data/TTS100-active_1.JPG: камера 1 «Soaking…» 79.98, камера 2
 * «Idle» 24.58).
 *
 * Java 1.6, без внешних библиотек. Снимок экрана — через
 * W2200ScreenAnalyzer.captureScreen().
 */
public class TTSScreenAnalyzer {

    /** У установки TTS-100 ровно ДВЕ камеры (первая сверху, вторая снизу). */
    public static final int MAX_CAMERAS = 2;

    /** Состояние камеры: работа (Soaking/Measure/Position/…). */
    public static final String STATE_RUN = "RUN";
    /** Состояние камеры: тест завершён/простой (Test complete/Idle). */
    public static final String STATE_IDLE = "IDLE";
    /** Состояние камеры: ошибка (Error …). */
    public static final String STATE_ERROR = "ERROR";
    /** Сообщение не распознано. */
    public static final String STATE_UNKNOWN = "UNKNOWN";

    /** Результат анализа одной камеры. */
    public static class CameraInfo {
        /** Номер камеры: 1 — верхняя панель, 2 — нижняя. */
        public int camera;
        /** Статус-бокс сообщения на экране. */
        public int boxX, boxY, boxW, boxH;
        /** Текст сообщения (OCR; null — не распознан). */
        public String message;
        /** Состояние: RUN/IDLE/ERROR/UNKNOWN. */
        public String state;
        /** Температура текстом («79.98», '?' — знак не распознан; null — нет). */
        public String tempText;
        /** Температура числом (Double.NaN — не распознана). */
        public double tempValue;

        public CameraInfo() {
            tempValue = Double.NaN;
        }

        /** Состояние по-русски. */
        public String stateRu() {
            return stateRu(state);
        }

        /** Состояние по-русски для заданного значения. */
        public static String stateRu(String state) {
            if (STATE_RUN.equals(state)) {
                return "Работаем";
            }
            if (STATE_IDLE.equals(state)) {
                return "Тест завершён (ожидание)";
            }
            if (STATE_ERROR.equals(state)) {
                return "ОШИБКА";
            }
            return "нет данных";
        }
    }

    /** Результат анализа экрана TTS-100. */
    public static class ScreenResult {
        /** Камеры в порядке сверху вниз (1..2, обычно ровно 2). */
        public List cameras = new ArrayList();
        /** Окно TTS-100 найдено (найден хотя бы один статус-бокс). */
        public boolean present;
        /** Аннотированный PNG (null — аннотировать не удалось). */
        public byte[] annotatedPng;
        /** Размер снимка (0 — снимок не удался). */
        public int width, height;
    }

    // ------------------------------------------------------------------
    //  Шаблоны глифов шрифта панелей (высота прописных 12 px, штрих 2 px,
    //  Tahoа-подобный). Сняты с реального скриншота станции: строка статуса
    //  «Soaking.... Soak time left: 214» и «Idle», подписи панелей
    //  «Chamber:», «Wheel:», «Position:», «Temp Step: 16 of 17»,
    //  «(Setpoint 80.0)». Результат шаблона — СТРОКА: слитные пары дают
    //  два знака («ft» в «left»). Знаки, которых на экране нет (E, c, M, u,
    //  строчные цифры 3/5/9), распознаются как '?'; E добавлен от руки
    //  (только улучшает вид сообщения, классификация от него не зависит).
    // ------------------------------------------------------------------
    static final String[][] GLYPHS = {
        {"S", "..######..", ".##....##.", "##......##", "##........", ".##.......",
            "..######..", ".......##.", "........##", "........##", "##......##",
            ".##....##.", "..######.."},
        {"S", "..#####..", ".#.....#.", "#.......#", "#........", ".#.......",
            "..#####..", ".......#.", "........#", "........#", "#.......#",
            ".#.....#.", "..#####.."},
        {"o", "..####..", ".##..##.", "##....##", "##....##", "##....##", "##....##",
            "##....##", "##....##", ".##..##.", "..####.."},
        {"o", "..###..", ".#...#.", "#.....#", "#.....#", "#.....#", "#.....#",
            "#.....#", "#.....#", ".#...#.", "..###.."},
        {"a", ".######.", "##....##", "......##", "......##", ".#######", "##....##",
            "##....##", "##....##", ".#######"},
        {"a", ".######..", "##....##.", "......##.", "......##.", ".#######.",
            "##....##.", "##....##.", "##....##.", ".########"},
        {"k", "##......", "##......", "##......", "##...##.", "##..##..", "##.##...",
            "####....", "####....", "##.##...", "##..##..", "##...##.", "##....##"},
        {"i", "##", "..", "..", "##", "##", "##", "##", "##", "##", "##", "##", "##"},
        {"n", "######..", "###..##.", "##....##", "##....##", "##....##", "##....##",
            "##....##", "##....##", "##....##"},
        {"g", "..######", ".##..###", "##....##", "##....##", "##....##", "##....##",
            ".##..###", "..######", "......##", "......##", ".....##.", ".#####.."},
        {".", "##"},
        {"t", "..##..", "..##..", "..##..", "######", "..##..", "..##..", "..##..",
            "..##..", "..##..", "..##..", "..##..", "...##."},
        {"t", "..#..", "..#..", "..#..", "#####", "..#..", "..#..", "..#..",
            "..#..", "..#..", "..#..", "..#..", "...#."},
        {"m", "#####..###..", "###.####.##.", "##...##...##", "##...##...##",
            "##...##...##", "##...##...##", "##...##...##", "##...##...##",
            "##...##...##"},
        {"m", "#.##...##..", "##..#.#..#.", "#....#....#", "#....#....#", "#....#....#",
            "#....#....#", "#....#....#", "#....#....#", "#....#....#"},
        {"e", "..####..", ".##..##.", "##....##", "##....##", "########", "##......",
            "##....##", ".##..##.", "..####.."},
        {"e", "..###..", ".#...#.", "#.....#", "#.....#", "#######", "#......",
            "#.....#", ".#...#.", "..###.."},
        {"l", "##", "##", "##", "##", "##", "##", "##", "##", "##", "##", "##", "##"},
        {"d", "......##", "......##", "......##", "..######", ".##..###", "##....##",
            "##....##", "##....##", "##....##", "##....##", ".##..###", "..######"},
        {"I", "##", "##", "##", "##", "##", "##", "##", "##", "##", "##", "##", "##"},
        {"ft", "...###..##..", "..##....##..", "..##....##..", "####.#######",
            "..##....##..", "..##....##..", "..##....##..", "..##....##..",
            "..##....##..", "..##....##..", "..##....##..", "..##.....##."},
        {":", "#", ".", ".", ".", ".", ".", ".", ".", "#"},
        {"2", "..####..", ".##..##.", "##....##", "##....##", "......##", ".....##.",
            "....##..", "...##...", "..##....", ".##.....", "##......", "########"},
        {"1", "..##", "####", "..##", "..##", "..##", "..##", "..##", "..##",
            "..##", "..##", "..##", "..##"},
        {"1", "..#", "###", "..#", "..#", "..#", "..#", "..#", "..#", "..#",
            "..#", "..#", "..#"},
        {"4", ".....##.", "....###.", "....###.", "...####.", "..##.##.", "..##.##.",
            ".##..##.", "##...##.", "########", ".....##.", ".....##.", ".....##."},
        {"6", "..###..", ".#...#.", "#.....#", "#......", "#.###..", "##...#.",
            "#.....#", "#.....#", ".#...#.", "..###.."},
        {"7", "#######", "......#", "......#", ".....#.", ".....#.", "....#..",
            "....#..", "....#..", "...#...", "...#...", "...#...", "...#..."},
        {"f", "...##", "..#..", "..#..", "#####", "..#..", "..#..", "..#..",
            "..#..", "..#..", "..#..", "..#..", "..#.."},
        {"p", "#.###..", "##...#.", "#.....#", "#.....#", "#.....#", "#.....#",
            "##...#.", "#.###..", "#......", "#......"},
        {"P", "######..", "#.....#.", "#......#", "#......#", "#......#", "#.....#.",
            "######..", "#.......", "#.......", "#.......", "#.......", "#......."},
        {"s", ".####.", "#....#", "#.....", "#.....", ".####.", ".....#",
            ".....#", "#....#", ".####."},
        {"h", "#......", "#......", "#......", "#.###..", "##...#.", "#.....#",
            "#.....#", "#.....#", "#.....#", "#.....#", "#.....#", "#.....#"},
        {"b", "#......", "#......", "#...#..", "#.###..", "##...#.", "#.....#",
            "#.....#", "#.....#", "#.....#", "#.....#", "##...#.", "#.###.."},
        {"C", "...####...", ".##....##.", ".#......#.", "#........#", "#.........",
            "#.........", "#.........", "#.........", "#........#", ".#......#.",
            ".##....##.", "...####..."},
        {"W", "#.............#", "#......#......#", ".#.....#.....#.", ".#.....#.....#.",
            ".#....#.#....#.", "..#...#.#...#..", "..#...#.#...#..", "...#.#...#.#...",
            "...#.#...#.#...", "....#.....#....", "....#.....#....", "....#.....#...."},
        {"T", "#########", "....#....", "....#....", "....#....", "....#....",
            "....#....", "....#....", "....#....", "....#....", "....#....",
            "....#....", "....#...."},
        {"r", "#.##", "##..", "#...", "#...", "#...", "#...", "#...", "#...", "#..."},
        {"E", "######.", "##.....", "##.....", "##.....", "#####..", "##.....",
            "##.....", "##.....", "##.....", "##.....", "##.....", "######."},
        {"8", ".###.", "#...#", "#...#", "#...#", ".###.", "#...#", "#...#", "#...#", ".###."},
        {"0", ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
        {"(", "..#", ".#.", ".#.", "#..", "#..", "#..", "#..", "#..", "#..", "#..", ".#.", ".#.", "..#"},
        {")", "#..", ".#.", ".#.", "..#", "..#", "..#", "..#", "..#", "..#", "..#", ".#.", ".#.", "#.."},
        // крупные цифры блока Temperature (высота 23 px, жирный шрифт)
        {"7", "################", "################", "################",
            "............####", "...........####.", "..........####..", "..........###...",
            ".........####...", ".........###....", "........####....", "........###.....",
            ".......####.....", ".......###......", ".......###......", "......####......",
            "......###.......", "......###.......", ".....####.......", ".....###........",
            ".....###........", ".....###........", ".....###........", ".....###........"},
        {"9", ".....#####.....", "...#########...", "..###########..", ".#####...#####.",
            ".###.......###.", "####.......####", "###.........###", "###.........###",
            "###.........###", "####.......####", ".###.......####", ".#####...######",
            "..#############", "...########.###", ".....####...###", "............###",
            "............###", ".###.......####", ".###.......###.", "..####...#####.",
            "..###########..", "...#########...", ".....#####....."},
        {"8", "......####......", "....########....", "...##########...",
            "..####....####..", "..###......###..", ".###........###.", ".###........###.",
            ".###........###.", "..###......###..", "..############..", "...##########...",
            "..############..", ".####......####.", ".###........###.", "###..........###",
            "###..........###", "###..........###", "###..........###",
            ".###........###.", ".####......####.", "..############..",
            "...##########...", ".....######....."},
        {"2", "......####......", "....########....", "...##########...",
            "..####....####..", "..###......###..", ".###........###.", ".###........###.",
            "............###.", "............###.", "...........###..", "..........####..",
            "........#####...", "......######....", ".....#####......", "....####........",
            "...####.........", "..####..........", "..###...........", ".###............",
            ".###............", "################", "################", "################"},
        {"4", ".........####...", "........#####...", "........#####...",
            ".......######...", "......#######...", "......###.###...",
            ".....####.###...", "....####..###...", "....###...###...",
            "...####...###...", "..####....###...", "..###.....###...",
            ".####.....###...", ".###......###...", "####......###...",
            "################", "################", "################",
            "..........###...", "..........###...", "..........###...",
            "..........###...", "..........###..."},
        {"5", "...############.", "...############.", "...############.",
            "...###..........", "..###...........", "..###...........", "..###...........",
            "..###.######....", ".#############..", ".##############.", ".####......####.",
            ".###........####", ".............###", ".............###", ".............###",
            ".............###", "###..........###", "###..........###",
            ".###........###.", ".####......####.", "..############..",
            "...##########...", ".....######....."},
        {".", "###", "###", "###"},
    };

    /** Порог маски: серый текст (140..180) на светлом фоне панелей (232). */
    private static final int DARK_THRESHOLD = 200;
    /** Статус-бокс: тёмная верхняя кромка начинается в полосе x 20..60. */
    private static final int BOX_X0_MIN = 20, BOX_X0_MAX = 60;
    /** Длина тёмной кромки статус-бокса (px). */
    private static final int BOX_LEN_MIN = 600, BOX_LEN_MAX = 800;
    /** Строки кромки ближе 3 px — одна и та же граница. */
    private static final int BORDER_CLUSTER_GAP = 3;
    /** Кандидаты дальше 100 px от предыдущего — начало новой группы
     *  (верх статус-бокса; кромки таблицы идут чаще). */
    private static final int GROUP_GAP = 100;
    /** У статус-бокса ниже кромки нет ещё одной длинной кромки (+5..+35:
     *  сетки таблицы и двойные рамки отсекаются). */
    private static final int NO_RUN_BELOW_FROM = 5, NO_RUN_BELOW_TO = 35;
    /** …и в полосе текста (+3..+23) есть тёмные пиксели (сообщение). */
    private static final int TEXT_DARK_MIN = 8;
    /** Полоса OCR сообщения относительно верхней кромки бокса. */
    private static final int MSG_DY0 = 3, MSG_DY1 = 23;
    /** Полоса OCR температуры относительно кромки (крупные цифры слева). */
    private static final int TEMP_DX0 = 14, TEMP_DX1 = 130;
    private static final int TEMP_DY0 = -78, TEMP_DY1 = -50;
    /** Пробел в сообщении при зазоре >= 4 px, в температуре >= 6 px. */
    private static final int SPACE_GAP = 4, SPACE_GAP_TEMP = 6;

    /** Маска тёмных пикселей снимка (яркость < 200). */
    static boolean[][] dark;
    static int maskW, maskH;

    /** Полный анализ экрана: снимок (через W2200ScreenAnalyzer), поиск
     *  статус-боксов, OCR сообщений и температур, аннотирование. */
    public static ScreenResult analyze() {
        BufferedImage img = W2200ScreenAnalyzer.captureScreen();
        return analyze(img);
    }

    /** Анализ ГОТОВОГО снимка (без Robot): самопроверка OCR, прогон на
     *  сохранённых экранах; ScreenShotSync передаёт тот же снимок, что уже
     *  снят для W2200/KH7700. */
    public static ScreenResult analyze(BufferedImage img) {
        ScreenResult res = new ScreenResult();
        if (img == null) {
            return res;
        }
        res.width = img.getWidth();
        res.height = img.getHeight();
        buildMasks(img);

        int[][] tops = findMessageBoxes();
        int count = Math.min(tops.length, MAX_CAMERAS);
        if (tops.length > MAX_CAMERAS) {
            // «камер» больше двух — ошибка определения, лишние отбрасываются
            web.WebServer.STATUS.logThrottled("tts-extra-boxes", "WARN",
                    "Найдено больше " + MAX_CAMERAS + " статус-боксов TTS-100 — лишние отброшены");
        }
        for (int i = 0; i < count; i++) {
            CameraInfo ci = new CameraInfo();
            ci.camera = i + 1;
            ci.boxX = tops[i][0];
            ci.boxY = tops[i][1];
            ci.boxW = tops[i][2] - tops[i][0] + 1;
            ci.boxH = tops[i][3] - tops[i][1] + 1;
            ci.message = ocrLine(ci.boxX + 3, ci.boxY + MSG_DY0,
                    ci.boxX + ci.boxW - 4, ci.boxY + MSG_DY1, SPACE_GAP);
            ci.state = classify(ci.message);
            readTemperature(res.width, res.height, ci);
            res.cameras.add(ci);
            res.present = true;
        }

        res.annotatedPng = annotate(img, res);
        return res;
    }

    /** Маска тёмных пикселей из одной массовой выборки RGB. */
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

    /**
     * Поиск статус-боксов сообщений. Кромка статус-бокса — сплошной тёмный
     * горизонтальный отрезок длиной BOX_LEN_MIN..MAX, начинающийся в полосе
     * x 20..60 (кромки таблицы и сетка тоже подходят, но они отбрасываются:
     * ниже кромки статус-бокса нет ещё одной длинной кромки на +5..+35 px,
     * а в полосе текста +3..+23 есть тёмные пиксели). Кандидаты, отстоящие
     * от предыдущего дальше GROUP_GAP, — верх статус-бокса (у панелей камер
     * кромки идут пачками: бокс + рамки таблицы). Возвращает отсортированные
     * по y int[]{x0, y0, x1, y1-нижняя}.
     */
    static int[][] findMessageBoxes() {
        List cands = new ArrayList(); // int[]{top, x0, x1}
        int prevTop = -1000;
        for (int y = 0; y < maskH; y++) {
            // ищем сплошной тёмный отрезок с x0 в полосе BOX_X0_MIN..MAX
            int runX0 = -1, best0 = -1, best1 = -1, bestLen = 0, cur0 = -1;
            int limit = Math.min(maskW, BOX_X0_MAX + BOX_LEN_MAX + 2);
            for (int x = 0; x < limit; x++) {
                if (dark[y][x]) {
                    if (cur0 < 0) {
                        cur0 = x;
                    }
                } else if (cur0 >= 0) {
                    int len = x - cur0;
                    if (len >= BOX_LEN_MIN && len <= BOX_LEN_MAX
                            && cur0 >= BOX_X0_MIN && cur0 <= BOX_X0_MAX
                            && len > bestLen) {
                        best0 = cur0;
                        best1 = x - 1;
                        bestLen = len;
                    }
                    cur0 = -1;
                }
            }
            if (cur0 >= 0) {
                int len = limit - cur0;
                if (len >= BOX_LEN_MIN && len <= BOX_LEN_MAX
                        && cur0 >= BOX_X0_MIN && cur0 <= BOX_X0_MAX && len > bestLen) {
                    best0 = cur0;
                    best1 = limit - 1;
                }
            }
            if (best0 < 0) {
                continue;
            }
            // у статус-бокса ниже кромки (+5..+35) нет ещё одной длинной кромки
            if (hasLongRunBelow(y, best0, best1)) {
                continue;
            }
            // …и в полосе текста есть тёмные пиксели (сообщение)
            if (!hasTextBelow(y, best0, best1)) {
                continue;
            }
            if (!cands.isEmpty()) {
                int[] last = (int[]) cands.get(cands.size() - 1);
                if (y - last[0] <= BORDER_CLUSTER_GAP) {
                    continue; // та же кромка (2 px толщиной)
                }
                if (y - last[0] <= GROUP_GAP) {
                    continue; // кромка из той же группы (таблица и т.п.)
                }
            }
            cands.add(new int[]{y, best0, best1});
            prevTop = y;
        }
        int[][] boxes = new int[cands.size()][];
        for (int i = 0; i < cands.size(); i++) {
            int[] c = (int[]) cands.get(i);
            boxes[i] = new int[]{c[1], c[0], c[2], Math.min(c[0] + MSG_DY1 + 2, maskH - 1)};
        }
        return boxes;
    }

    /** Есть ли ниже y (на +5..+35) ещё один длинный тёмный отрезок. */
    private static boolean hasLongRunBelow(int y, int x0, int x1) {
        for (int yy = y + NO_RUN_BELOW_FROM; yy <= y + NO_RUN_BELOW_TO && yy < maskH; yy++) {
            int run = 0, best = 0;
            for (int x = x0; x <= x1 + 6 && x < maskW; x++) {
                if (dark[yy][x]) {
                    run++;
                    if (run > best) {
                        best = run;
                    }
                } else {
                    run = 0;
                }
            }
            if (best >= BOX_LEN_MIN) {
                return true;
            }
        }
        return false;
    }

    /** Есть ли в полосе текста под кромкой тёмные пиксели (сообщение). */
    private static boolean hasTextBelow(int y, int x0, int x1) {
        int cnt = 0;
        for (int yy = y + MSG_DY0; yy <= y + MSG_DY1 && yy < maskH; yy++) {
            for (int x = x0 + 3; x <= x1 - 3 && x < maskW; x++) {
                if (dark[yy][x] && ++cnt >= TEXT_DARK_MIN) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Классификация сообщения (регистр не важен):
     *   «rror» -> ERROR; «dle»/«idle»/«omplete» -> IDLE («Idle» распознаётся
     *   как «Idle» или «ldle» — прописная I и строчная l пиксельно
     *   идентичны, поэтому «dle» без первой буквы); «oaking»/«oak»/«eas»/
     *   «ositio» и любое другое непустое -> RUN; пустое/не распознано ->
     *   UNKNOWN. Первые буквы E/C/M/u не участвуют — их шрифта на экране
     *   нет (см. комментарий к классу).
     */
    static String classify(String message) {
        if (message == null) {
            return STATE_UNKNOWN;
        }
        String low = message.toLowerCase();
        if (low.indexOf("rror") >= 0) {
            return STATE_ERROR;
        }
        if (low.indexOf("idle") >= 0 || low.indexOf("dle") >= 0
                || low.indexOf("omplete") >= 0) {
            return STATE_IDLE;
        }
        if (low.indexOf("oaking") >= 0 || low.indexOf("oak") >= 0
                || low.indexOf("eas") >= 0 || low.indexOf("ositio") >= 0) {
            return STATE_RUN;
        }
        if (low.trim().length() == 0) {
            return STATE_UNKNOWN;
        }
        // другой вариант рабочего сообщения (их «возможны еще варианты»)
        return STATE_RUN;
    }

    // ------------------------------------------------------------------
    //  OCR строки текста (сообщение / крупные цифры температуры)
    // ------------------------------------------------------------------

    /**
     * OCR одной строки: строки тёмных пикселей высотой 4..26, знаки —
     * связные по столбцам области (разделяются любым светлым столбцом),
     * пробел при зазоре >= spaceGap, КРОМЕ знаков после узких глифов
     * («1», «I», «l», «i»): у них межбуквенный зазор равен межсловному
     * («214», «Idle»), поэтому после узкого знака пробел ставится только
     * при зазоре >= spaceGap + 2. Сопоставление со шаблонами GLYPHS —
     * МАСШТАБИРУЮЩЕЕ (шаблон растягивается под размер найденного глифа),
     * поэтому подходят шаблоны и панели (12 px), и мелкого текста (9..10 px).
     */
    static String ocrLine(int x0, int y0, int x1, int y1, int spaceGap) {
        int ty0 = -1, ty1 = -1;
        for (int y = Math.max(0, y0); y <= Math.min(maskH - 1, y1); y++) {
            int cnt = 0;
            for (int x = Math.max(0, x0); x <= Math.min(maskW - 1, x1); x++) {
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
        if (ty0 < 0 || ty1 - ty0 + 1 < 4 || ty1 - ty0 + 1 > 26) {
            return null;
        }
        StringBuffer sb = new StringBuffer();
        int prevEnd = -1;
        char lastChar = 0;
        for (int x = Math.max(0, x0); x <= Math.min(maskW - 1, x1); x++) {
            boolean colDark = false;
            for (int y = ty0; y <= ty1; y++) {
                if (dark[y][x]) {
                    colDark = true;
                    break;
                }
            }
            if (colDark) {
                int gap = prevEnd >= 0 ? x - prevEnd - 1 : 0;
                boolean narrowPrev = lastChar == '1' || lastChar == 'I'
                        || lastChar == 'l' || lastChar == 'i';
                if (prevEnd >= 0 && gap >= spaceGap && (!narrowPrev || gap >= spaceGap + 2)) {
                    sb.append(' ');
                }
                int gx = x;
                while (x + 1 <= Math.min(maskW - 1, x1)) {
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
                String rec = matchGlyph(gx, ty0, x, ty1);
                sb.append(rec);
                lastChar = rec.length() > 0
                        ? rec.charAt(rec.length() - 1) : '?';
                prevEnd = x;
            }
        }
        return fixKnownWords(sb.toString());
    }

    /**
     * Пост-нормализация известных слов статуса: прописная «I» и строчная
     * «l» в этом шрифте пиксельно идентичны, поэтому «Idle» всегда
     * распознаётся как «ldle» — для показа в чате/web исправляем на
     * известные слова (классификация от этого не зависит — см. classify).
     */
    static String fixKnownWords(String s) {
        if (s == null) {
            return null;
        }
        String r = s;
        int p = r.indexOf("ldle");
        while (p >= 0) {
            r = r.substring(0, p) + "Idle" + r.substring(p + 4);
            p = r.indexOf("ldle", p + 4);
        }
        return r;
    }

    /**
     * Сопоставление глифа с шаблонами GLYPHS. Шаблон МАСШТАБИРУЕТСЯ
     * (nearest neighbor) под размер глифа по обеим осям, поэтому шаблоны
     * одного шрифта разного кегля совместимы. Порог: gw*hgt/4 + 3
     * несовпадений. Прописная «I» и строчная «l» в этом шрифте пиксельно
     * идентичны — выбирается «l» (шаблон раньше), «Idle» восстанавливается
     * пост-нормализацией fixKnownWords. Возвращает строку-результат
     * шаблона или '?'.
     */
    static String matchGlyph(int x0, int y0, int x1, int y1) {
        int gw = x1 - x0 + 1;
        int gh = y1 - y0 + 1;
        if (gw <= 0 || gh <= 0 || x0 < 0 || y0 < 0 || x1 >= maskW || y1 >= maskH) {
            return "?";
        }
        boolean[][] px = new boolean[gh][gw];
        int firstDark = -1, lastDark = -1;
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                px[y][x] = dark[y0 + y][x0 + x];
                if (px[y][x]) {
                    if (firstDark < 0) {
                        firstDark = y;
                    }
                    lastDark = y;
                }
            }
        }
        if (firstDark < 0) {
            return "?";
        }
        int hgt = lastDark - firstDark + 1;
        String best = "?";
        int bestScore = Integer.MAX_VALUE;
        for (int t = 0; t < GLYPHS.length; t++) {
            String[] tpl = GLYPHS[t];
            int tw = tpl[1].length();
            int firstTpl = firstDarkRow(tpl), lastTpl = lastDarkRow(tpl);
            int thgt = lastTpl - firstTpl + 1;
            if (firstTpl < 0) {
                continue;
            }
            if (Math.abs(thgt - hgt) > 3 || Math.abs(tw - gw) > 4) {
                continue;
            }
            int sc = 0;
            int cap = gw * hgt / 4 + 3;
            for (int y = 0; y < hgt && sc <= cap; y++) {
                // строка шаблона, растянутая под hgt строк глифа
                // (ty — абсолютный индекс строки шаблона, 1..tpl.length-1)
                int ty = firstTpl;
                if (thgt > 1 && hgt > 1) {
                    ty = firstTpl + (y * (thgt - 1)) / (hgt - 1);
                }
                for (int x = 0; x < gw; x++) {
                    int tx = (tw > 1 && gw > 1) ? (x * (tw - 1)) / (gw - 1) : 0;
                    boolean tv = (ty >= 1 && ty < tpl.length && tx < tpl[ty].length())
                            && tpl[ty].charAt(tx) == '#';
                    if (px[firstDark + y][x] != tv) {
                        sc++;
                    }
                }
            }
            if (sc <= cap && sc < bestScore) {
                bestScore = sc;
                best = tpl[0];
            }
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
     * Температура камеры: крупные цифры в блоке «Temperature:» слева над
     * статус-боксом. Текст без пробелов (зазор цифра-точка достигает 5 px);
     * значение разбирается только если нет '?'.
     */
    private static void readTemperature(int w, int h, CameraInfo ci) {
        int x0 = ci.boxX + TEMP_DX0, x1 = ci.boxX + TEMP_DX1;
        int y0 = ci.boxY + TEMP_DY0, y1 = ci.boxY + TEMP_DY1;
        if (x1 >= w || y1 >= h || y0 < 0) {
            return;
        }
        String text = ocrLine(x0, y0, x1, y1, SPACE_GAP_TEMP);
        if (text == null) {
            return;
        }
        ci.tempText = text;
        if (text.indexOf('?') < 0) {
            String num = text.replace(" ", "");
            ci.tempValue = KH7700ScreenAnalyzer.parseTemp(num);
        }
    }

    // ------------------------------------------------------------------
    //  Аннотирование скриншота
    // ------------------------------------------------------------------

    /** Цвет состояния: работа — зелёный, ожидание — синий, ошибка — красный. */
    static int stateColor(String state) {
        if (STATE_ERROR.equals(state)) {
            return 0xCC0000;
        }
        if (STATE_RUN.equals(state)) {
            return 0x00A000;
        }
        if (STATE_IDLE.equals(state)) {
            return 0x0033CC;
        }
        return 0x808080;
    }

    /** Состояние коротко для подписи: Работаем/Ожидание/ОШИБКА/нет данных. */
    static String stateShort(String state) {
        if (STATE_ERROR.equals(state)) {
            return "ОШИБКА";
        }
        if (STATE_RUN.equals(state)) {
            return "Работаем";
        }
        if (STATE_IDLE.equals(state)) {
            return "Ожидание";
        }
        return "нет данных";
    }

    /**
     * Рамки и подписи: статус-бокс каждой камеры — цветом состояния,
     * температура — синей рамкой, у каждого бокса подпись
     * «Камера N: состояние — «сообщение»», сверху — сводка по обеим камерам.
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
            int run = 0, idle = 0, err = 0, unknown = 0;
            for (int i = 0; i < res.cameras.size(); i++) {
                CameraInfo ci = (CameraInfo) res.cameras.get(i);
                int color = stateColor(ci.state);
                g.setColor(new java.awt.Color(color));
                g.setStroke(new java.awt.BasicStroke(3f));
                g.drawRect(ci.boxX - 4, ci.boxY - 4, ci.boxW + 8, ci.boxH + 8);
                if (STATE_RUN.equals(ci.state)) {
                    run++;
                } else if (STATE_IDLE.equals(ci.state)) {
                    idle++;
                } else if (STATE_ERROR.equals(ci.state)) {
                    err++;
                } else {
                    unknown++;
                }
                // рамка температуры (если распознана)
                if (ci.tempText != null) {
                    g.setColor(new java.awt.Color(0x0033CC));
                    g.setStroke(new java.awt.BasicStroke(2f));
                    g.drawRect(ci.boxX + TEMP_DX0 - 6, ci.boxY + TEMP_DY0 - 4,
                            TEMP_DX1 - TEMP_DX0 + 12, TEMP_DY1 - TEMP_DY0 + 8);
                }
                // подпись состояния над боксом
                String label = "Камера " + ci.camera + ": " + stateShort(ci.state);
                if (ci.message != null && ci.message.length() > 0) {
                    String m = ci.message;
                    if (m.length() > 55) {
                        m = m.substring(0, 55) + "…";
                    }
                    label += "  «" + m + "»";
                }
                if (ci.tempText != null) {
                    label += "  T=" + ci.tempText;
                }
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 15));
                int tw = g.getFontMetrics().stringWidth(label) + 8;
                int ly = ci.boxY - 10;
                if (ly < 20) {
                    ly = ci.boxY + ci.boxH + 16;
                }
                g.setColor(new java.awt.Color(0, 0, 0, 200));
                g.fillRect(ci.boxX - 2, ly - 16, tw, 22);
                g.setColor(new java.awt.Color(color));
                g.fillRect(ci.boxX - 2, ly - 16, 3, 22);
                g.setColor(java.awt.Color.WHITE);
                g.drawString(label, ci.boxX + 6, ly);
            }
            // сводка сверху
            if (res.present) {
                StringBuffer sb = new StringBuffer("TTS-100 (камер: ");
                sb.append(res.cameras.size()).append(")");
                if (err > 0) {
                    sb.append(", ОШИБКА: ").append(err);
                }
                if (run > 0) {
                    sb.append(", работают: ").append(run);
                }
                if (idle > 0) {
                    sb.append(", ожидают: ").append(idle);
                }
                if (unknown > 0) {
                    sb.append(", нет данных: ").append(unknown);
                }
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 18));
                String s = sb.toString();
                int tw = g.getFontMetrics().stringWidth(s) + 10;
                int sx = 20, sy = Math.max(30, res.height / 12);
                g.setColor(new java.awt.Color(0, 0, 0, 210));
                g.fillRect(sx - 4, sy - 20, tw, 26);
                g.setColor(new java.awt.Color(0, 0, 0));
                g.drawString(s, sx, sy);
            }
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            System.err.println("[TTSScreenAnalyzer] annotate failed: " + t);
            return null;
        }
    }
}
