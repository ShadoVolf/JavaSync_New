package javasync2;

import java.awt.AWTError;
import java.awt.AWTException;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.StringTokenizer;
import javax.imageio.ImageIO;

/**
 * Анализ скриншотов экрана установки W2200 (Weiss / Saunders W-2200).
 *
 * На экране рабочей станции открыты одно или два окна программы W-2200
 * (Chamber 1 / Chamber 2). В панели каждого окна:
 *   - индикатор работы: КРАСНЫЙ восьмиугольник «STOP» — цикл идёт
 *     (статус «Работаем»); ЗЕЛЁНЫЙ круг «START» — камера остановлена
 *     (статус «Стоим»);
 *   - правее индикатора — поля значений Set / Actual (температуры),
 *     затем «°C».
 *
 * Алгоритм (проверен на реальных скриншотах W-2200 rev. 8.00/8.05,
 * разный масштаб окон):
 *   1. Robot делает полный снимок экрана.
 *   2. По всему экрану ищутся красные и зелёные индикаторы (связные
 *      области характерного цвета, почти квадратные 35..120 px).
 *   3. В полосе правее каждого индикатора (dx 150..320) ищутся текстовые
 *      строки; строка значения отличается кластером «°C» на dx 260..300
 *      от края индикатора; число — кластер левее «°C» (dx 180..270).
 *   4. Числа распознаются шаблонным OCR (моноширинный шрифт полей
 *      W-2200, 5x9). «Off» для остановленной камеры.
 *   5. Снимок аннотируется: рамки вокруг индикаторов и полей, подписи
 *      «Работаем/Стоим» и температур крупным шрифтом — на сервере
 *      оператору не нужно искать цифры самому.
 *
 * Java 1.6, без внешних библиотек.
 */
public class W2200ScreenAnalyzer {

    /** Результат анализа одной камеры (окна) W-2200. */
    public static class ChamberInfo {
        /** Номер камеры: 1 или 2 (порядок окон сверху вниз). */
        public int chamber;
        /** Прямоугольник индикатора на экране. */
        public int indX, indY, indW, indH;
        /** true — красный «STOP» (цикл идёт, «Работаем»); false — зелёный «START» («Стоим»). */
        public boolean running;
        /** Распознанный текст поля Set («-40.00°C», «Off°C», null — не найдено). */
        public String setText;
        /** Распознанный текст поля Actual. */
        public String actualText;
        /** Температура Set в °C (Double.NaN — не распознана). */
        public double setTemp;
        /** Температура Actual в °C. */
        public double actualTemp;
        /** Границы полей Set/Actual (для аннотирования). */
        public int setX, setY, setW, setH;
        public int actX, actY, actW, actH;

        public ChamberInfo() {
            setTemp = Double.NaN;
            actualTemp = Double.NaN;
        }

        /** Статус по-русски для журналов и подписи на скриншоте. */
        public String statusRu() {
            return running ? "Работаем" : "Стоим";
        }

        /** Статус по-английски. */
        public String statusEn() {
            return running ? "RUN" : "STOPPED";
        }

        /** Установлена ли температура (оба поля — числа). */
        public boolean hasTemps() {
            return !Double.isNaN(setTemp) && !Double.isNaN(actualTemp);
        }
    }

    /** Результат анализа экрана: список камер + аннотированный PNG. */
    public static class ScreenResult {
        public List chambers = new ArrayList();
        public byte[] annotatedPng;
        public int width, height;
    }

    // ------------------------------------------------------------------
    //  Шаблоны глифов (моноширинный шрифт значений полей W-2200, 5x9).
    //  Собраны с реальных скриншотов W-2200 (rev. 8.00/8.05).
    //  Формат: {символ, строка-высот...} — строки от первой тёмной до
    //  последней; каждая строка одинаковой ширины.
    // ------------------------------------------------------------------
    private static final String[][] GLYPHS = {
        {"0", ".....", ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.", ".....", "....."},
        {"1", "...", "...", "..#", "###", "..#", "..#", "..#", "..#", "..#", "..#", "..#", "..."},
        {"2", ".....", ".###.", "#...#", "....#", "....#", "...#.", "..#..", ".#...", "#....", "#####", ".....", "....."},
        {"3", ".....", ".###.", "#...#", "....#", "....#", "..##.", "....#", "....#", "#...#", ".###.", ".....", "....."},
        {"4", "......", "......", "...#..", "..##..", "..##..", ".#.#..", ".#.#..", "#..#..", "#####.", "...#..", "...#..", "......"},
        {"5", ".....", "#####", "#....", "#....", "####.", "#...#", "....#", "....#", "#...#", ".###.", ".....", "....."},
        {"6", "...", ".###.", "#...#", "#....", "####.", "#...#", "#...#", ".###.", "..."},
        {"7", ".....", "#####", "....#", "...#.", "...#.", "..#..", "..#..", ".#...", ".#...", ".#...", ".....", "....."},
        {"8", ".....", ".###.", "#...#", "#...#", "#...#", ".###.", "#...#", "#...#", "#...#", ".###.", ".....", "....."},
        {"9", ".....", ".###.", "#...#", "#...#", "#...#", ".####", "....#", "....#", "#...#", ".###.", ".....", "....."},
        {".", "..", "..", "..", "..", "..", "..", "..", "..", "..", "#.", ".."},
        {"-", "...", "...", "...", "...", "...", "...", "...", "##.", "...", "...", "...", "..."},
        {":", ".", ".", ".", "#", ".", ".", ".", ".", "#", "."},
        {"O", "......", ".####.", "#....#", "#....#", "#....#", "#....#", "#....#", "#....#", "#....#", ".####.", "......", "......"},
        {"f", "..", ".#", "#.", "#.", "##", "#.", "#.", "#.", "#.", "#.", "..", ".."},
        {"R", "...#...", "...#...", "..#.#..", "..#.#..", ".#...#.", ".#...#.", ".#####.", "#.....#", "#.....#", ".......", ".......", "......."},
        {"e", ".....", ".....", ".....", ".###.", "#...#", "#....", "#...#", "#...#", ".###.", ".....", ".....", "....."},
        {"C", ".......", ".......", ".####..", "#....#.", "#......", "#......", "#......", "#......", "#......", "#....#.", ".####..", "......."},
        {"\u00b0", "...", ".#.", "#.#", ".#.", "..."},
    };

    /** Порог бинаризации текста (тёмный текст на светлом фоне полей). */
    private static final int DARK_THRESHOLD = 130;
    /** Порог «достаточно красный» для индикатора STOP. */
    private static final int RED_R_MIN = 140, RED_OTHER_MAX = 95;
    /** Порог «достаточно зелёный» для индикатора START. */
    private static final int GREEN_G_MIN = 110, GREEN_OTHER_MAX = 115;
    /** Минимальный/максимальный размер индикатора (пиксели). */
    private static final int IND_MIN = 35, IND_MAX = 120;

    // Диапазоны (в пикселях от левого края индикатора)
    /** Полоса поиска текста: dx. */
    private static final int BAND_DX0 = 150, BAND_DX1 = 320;
    /** Кластер «°C»: признак строки значения. */
    private static final int DEG_DX0 = 260, DEG_DX1 = 300;
    /** Кластер числа: ширина. */
    private static final int VAL_MINW = 5, VAL_MAXW = 45;

    private static Robot robot;
    /** Статус самодиагностики AWT для web-страницы клиента (см. prepareAwt()). */
    private static volatile String awtProblem = "";

    private static synchronized Robot robot() throws AWTException {
        if (robot == null) {
            robot = new Robot();
        }
        return robot;
    }

    /**
     * Устранение «полуустановленного» Java Access Bridge ДО первого AWT-вызова.
     *
     * Диагноз (подтверждён по исходникам OpenJDK 7u/8u/11u, Toolkit.java):
     * при ПЕРВОМ обращении к AWT Toolkit.getDefaultToolkit() читает
     * %USERPROFILE%\.accessibility.properties, а при его отсутствии —
     * %JAVA_HOME%\lib\accessibility.properties. Строка
     * «assistive_technologies=com.sun.java.accessibility.AccessBridge»
     * заставляет loadAssistiveTechnologies() загрузить класс AccessBridge
     * системным загрузчиком; если jar моста (jaccess.jar / access-bridge-*.jar)
     * НЕ в classpath/библиотеках JRE — ClassNotFoundException ->
     * AWTError «Assistive Technology not found» — падает ЛЮБОЕ AWT-приложение
     * машины, включая наш Robot().
     *
     * Лечение без правки файлов JRE: свойство
     * «javax.accessibility.assistive_technologies» перекрывает файл —
     * задать ПУСТУЮ строку (StringTokenizer("") даёт 0 токенов, загрузка AT
     * полностью пропускается: javax.accessibility.AccessBridge целиком
     * подсунул этот приём в свой README, «Java 1.6 compatibility mode»).
     * Ещё одно свойство-ловушка: screen_magnifier_present=true —
     * переводит Toolkit в режим совместимости «экранная лупа»: составные
     * изображения рисуются через drawVolatileImage; на робочастотных окнах
     * W-2200 снятие экрана выдавало БЕЛЫЕ кадры. Гасим тоже.
     *
     * Вызывать строго ДО первого AWT-вызова в JVM (по умолчанию — не трогаем:
     * если мост установлен полностью, экранные дикторы/лупа должны работать).
     */
    private static boolean awtPrepared = false;

    /**
     * Вызывается из JavaSync2.main()/WebDevMain.main() ДО любого AWT-вызова.
     * Идемпотентен; см. awtSelfHelp().
     */
    public static void prepareAwt() {
        if (awtPrepared) {
            return;
        }
        awtPrepared = true;
        try {
            awtSelfHelp();
        } catch (Throwable t) {
            // самопомощь не должна уронить запуск программы
            System.err.println("[W2200ScreenAnalyzer] prepareAwt failed (ignored): " + t);
        }
    }

    private static void awtSelfHelp() {
        // 1) Headless-режим: снимка не будет, но лечение свойств ниже всё равно
        //    нужно — getDefaultToolkit() вызывает loadAssistiveTechnologies()
        //    и в headless-пути (HeadlessToolkit), AWTError «Assistive Technology
        //    not found» возможен и без монитора. Поэтому только диагноз, без return.
        if (Boolean.getBoolean("java.awt.headless") || GraphicsEnvironment.isHeadless()) {
            if (awtProblem.length() == 0) {
                awtProblem = "Java работает в headless-режиме: снимок экрана невозможен (нет монитора/X-сервера).";
            }
        }
        // 2) Полуустановленный Access Bridge. Свойство перекрывает файл
        //    (проверяется первым), файл — запасной источник. Если запрошенный
        //    класс AT недоступен системному загрузчику, любой источник —
        //    «полуустановка»: AWTError упадёт в getDefaultToolkit(). Лечим
        //    заданием ПУСТОЙ строки (StringTokenizer("") -> 0 токенов,
        //    loadAssistiveTechnologies пропустит загрузку целиком).
        String at = System.getProperty("javax.accessibility.assistive_technologies");
        if (at == null || at.trim().length() == 0) {
            if (at == null) {
                String fileAt = readAccessibilityPropertiesAssistive();
                if (fileAt != null && fileAt.trim().length() > 0 && !assistiveClassResolvable(fileAt)) {
                    System.setProperty("javax.accessibility.assistive_technologies", "");
                    System.out.println("[W2200ScreenAnalyzer] Access Bridge запрошен в accessibility.properties ("
                            + fileAt + "), но класс не найден — типичная «полуустановка» после апгрейда JRE. "
                            + "Задано пустое javax.accessibility.assistive_technologies (мост для этой JVM отключён). "
                            + "Полное решение на станции: переустановить Java Access Bridge или удалить строку "
                            + "assistive_technologies из " + accessibilityFileCandidates());
                }
            }
        } else if (!assistiveClassResolvable(at)) {
            // задан -Djavax.accessibility.assistive_technologies=..., класса нет:
            // лечим так же — пустая строка отключает загрузку AT
            System.setProperty("javax.accessibility.assistive_technologies", "");
            System.out.println("[W2200ScreenAnalyzer] Системное свойство javax.accessibility.assistive_technologies="
                    + at + " запрашивает недоступный класс — заменено пустой строкой (загрузка AT отключена).");
        }
        // 3) Экранная лупа из файла (белые снимки в совместимом режиме)
        String mag = System.getProperty("javax.accessibility.screen_magnifier_present");
        if (mag == null) {
            String fileMag = readAccessibilityPropertiesMagnifier();
            if ("true".equalsIgnoreCase(fileMag)) {
                System.setProperty("javax.accessibility.screen_magnifier_present", "false");
                System.out.println("[W2200ScreenAnalyzer] screen_magnifier_present=true из accessibility.properties "
                        + "отключён (совместимый режим «лупы» даёт пустые/белые снимки экрана).");
            }
        }
    }

    /**
     * Список мест, где accessibility.properties ищется в этом порядке
     * (как в Toolkit.initAssistiveTechnologies): per-user, затем system-wide.
     */
    private static String accessibilityFileCandidates() {
        StringBuffer sb = new StringBuffer();
        try {
            sb.append(System.getProperty("user.home")).append(File.separator).append(".accessibility.properties");
        } catch (Exception ignore) {
        }
        sb.append(" или ");
        try {
            sb.append(System.getProperty("java.home")).append(File.separator)
                    .append("lib").append(File.separator).append("accessibility.properties");
        } catch (Exception ignore) {
        }
        return sb.toString();
    }

    /** assistive_technologies из файла (или null, если файла/строки нет). */
    private static String readAccessibilityPropertiesAssistive() {
        Properties p = readAccessibilityProperties();
        return p == null ? null : p.getProperty("assistive_technologies");
    }

    /** screen_magnifier_present из файла (или null). */
    private static String readAccessibilityPropertiesMagnifier() {
        Properties p = readAccessibilityProperties();
        return p == null ? null : p.getProperty("screen_magnifier_present");
    }

    /** Читает accessibility.properties (per-user, затем system-wide); null — нет файла. */
    private static Properties readAccessibilityProperties() {
        // Кешируем: вызывается 2 раза на цикл экрана, файл маленький
        if (accessibilityProps != null) {
            return accessibilityProps;
        }
        Properties p = new Properties();
        boolean loaded = false;
        String sep = File.separator;
        try {
            File user = new File(System.getProperty("user.home") + sep + ".accessibility.properties");
            if (user.isFile()) {
                FileInputStream in = new FileInputStream(user);
                try {
                    p.load(in);
                } finally {
                    in.close();
                }
                loaded = true;
            }
        } catch (Exception ignore) {
        }
        if (!loaded) {
            try {
                File sys = new File(System.getProperty("java.home") + sep + "lib" + sep + "accessibility.properties");
                if (sys.isFile()) {
                    FileInputStream in = new FileInputStream(sys);
                    try {
                        p.load(in);
                    } finally {
                        in.close();
                    }
                    loaded = true;
                }
            } catch (Exception ignore) {
            }
        }
        accessibilityProps = loaded ? p : null;
        return accessibilityProps;
    }

    private static Properties accessibilityProps;

    /** Можно ли загрузить указанные классы AT системным загрузчиком. */
    private static boolean assistiveClassResolvable(String classNames) {
        ClassLoader cl = ClassLoader.getSystemClassLoader();
        StringTokenizer st = new StringTokenizer(classNames, " ,");
        while (st.hasMoreTokens()) {
            String name = st.nextToken().trim();
            if (name.length() == 0) {
                continue;
            }
            try {
                if (cl != null) {
                    cl.loadClass(name);
                } else {
                    Class.forName(name);
                }
            } catch (Throwable notFound) {
                return false;
            }
        }
        return true;
    }

    /** Результат самодиагностики AWT (пусто — всё в порядке) для web-клиента. */
    public static String awtSelfTestReport() {
        return awtProblem;
    }

    /**
     * Полный снимок экрана. Возвращает null при неудаче (headless и пр.).
     */
    public static BufferedImage captureScreen() {
        try {
            Dimension size = Toolkit.getDefaultToolkit().getScreenSize();
            Rectangle rect = new Rectangle(0, 0, size.width, size.height);
            return robot().createScreenCapture(rect);
        } catch (Throwable t) {
            // Диагноз и лечение AWTError «Assistive Technology not found» /
            // «screen magnifier» — до первого AWT-вызова слишком поздно, но
            // Toolkit.getDefaultToolkit() в этих версиях кеширует сам toolkit
            // ДО бросания AWTError, поэтому повтор снимка на следующем цикле
            // обычно проходит. Здесь же расшифровываем ошибку оператору.
            if (t instanceof AWTError && t.getMessage() != null
                    && t.getMessage().indexOf("Assistive Technology not found") >= 0) {
                awtProblem = "На станции включён Java Access Bridge, но его библиотека не установлена в этой JRE "
                        + "(«полуустановка»): " + t.getMessage() + ". ПЕРВЫЙ снимок не удался; повтор на следующем цикле. "
                        + "Лечение (одно из): (а) задать пустое системное свойство javax.accessibility.assistive_technologies "
                        + "(уже пробуется автоматически до старта AWT); (б) переустановить Java Access Bridge под эту JRE; "
                        + "(в) удалить строку assistive_technologies из файла accessibility.properties ("
                        + accessibilityFileCandidates() + ").";
            } else if (t instanceof AWTError && t.getMessage() != null
                    && t.getMessage().indexOf("screen magnifier") >= 0) {
                awtProblem = "Toolkit в режиме «экранной лупы» (screen_magnifier_present): " + t.getMessage();
            } else {
                awtProblem = String.valueOf(t);
            }
            System.err.println("[W2200ScreenAnalyzer] capture failed: " + t);
            return null;
        }
    }

    /**
     * Полный анализ экрана: снимок, поиск индикаторов, OCR температур,
     * аннотирование. Chambers может быть пуст (окна не открыты),
     * annotatedPng — снимок даже без найденных окон.
     */
    public static ScreenResult analyze() {
        ScreenResult res = new ScreenResult();
        BufferedImage img = captureScreen();
        if (img == null) {
            return res;
        }
        res.width = img.getWidth();
        res.height = img.getHeight();
        List inds = findIndicators(img);
        int chamberNo = 0;
        for (int i = 0; i < inds.size(); i++) {
            int[] r = (int[]) inds.get(i);
            chamberNo++;
            ChamberInfo ci = new ChamberInfo();
            ci.chamber = chamberNo;
            ci.indX = r[0];
            ci.indY = r[1];
            ci.indW = r[2] - r[0] + 1;
            ci.indH = r[3] - r[1] + 1;
            ci.running = r[4] == 1; // 1 = красный STOP (работаем)
            readChamberFields(img, ci);
            res.chambers.add(ci);
        }
        res.annotatedPng = annotate(img, res.chambers);
        return res;
    }

    /**
     * Поиск индикаторов STOP/START по всему экрану.
     * Возвращает список int[]{x0, y0, x1, y1, running} (упорядочен по y).
     */
    private static List findIndicators(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        boolean[][] red = new boolean[h][w];
        boolean[][] green = new boolean[h][w];
        int[] rgb = img.getRGB(0, 0, w, h, null, 0, w);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = rgb[y * w + x];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r >= RED_R_MIN && g <= RED_OTHER_MAX && b <= RED_OTHER_MAX) {
                    red[y][x] = true;
                } else if (g >= GREEN_G_MIN && r <= GREEN_OTHER_MAX && b <= GREEN_OTHER_MAX) {
                    green[y][x] = true;
                }
            }
        }
        List out = new ArrayList();
        collectBlobs(red, 1, out, w, h);
        collectBlobs(green, 0, out, w, h);
        Collections.sort(out, new Comparator() {
            public int compare(Object a, Object b) {
                return ((int[]) a)[1] - ((int[]) b)[1];
            }
        });
        return out;
    }

    /** Связные области одного цвета; крупные почти-квадраты -> int[]{x0,y0,x1,y1,flag}. */
    private static void collectBlobs(boolean[][] mask, int flag, List out, int w, int h) {
        boolean[][] seen = new boolean[h][w];
        int[] stack = new int[w * h];
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                if (seen[y][x] || !mask[y][x]) {
                    continue;
                }
                int sp = 0;
                stack[sp++] = x;
                stack[sp++] = y;
                seen[y][x] = true;
                int x0 = x, x1 = x, y0 = y, y1 = y;
                while (sp > 0) {
                    int cy = stack[--sp];
                    int cx = stack[--sp];
                    if (cx < x0) x0 = cx;
                    if (cx > x1) x1 = cx;
                    if (cy < y0) y0 = cy;
                    if (cy > y1) y1 = cy;
                    for (int dy = -2; dy <= 2; dy += 2) {
                        for (int dx = -2; dx <= 2; dx += 2) {
                            if (dx == 0 && dy == 0) {
                                continue;
                            }
                            int nx = cx + dx, ny = cy + dy;
                            if (nx < 0 || ny < 0 || nx >= w || ny >= h || seen[ny][nx] || !mask[ny][nx]) {
                                continue;
                            }
                            seen[ny][nx] = true;
                            stack[sp++] = nx;
                            stack[sp++] = ny;
                        }
                    }
                }
                int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
                if (bw >= IND_MIN && bw <= IND_MAX && bh >= IND_MIN && bh <= IND_MAX
                        && bw * 2 > bh && bh * 2 > bw) {
                    out.add(new int[]{x0, y0, x1, y1, flag});
                }
            }
        }
    }

    /**
     * Читает поля Set/Actual одной камеры.
     * Строка значения = текстовая строка с кластером «°C» (dx 260..300);
     * число — кластер левее «°C» (ширина 5..45, dx >= 180).
     * Первая строка значения — Set, вторая — Actual.
     */
    private static void readChamberFields(BufferedImage img, ChamberInfo ci) {
        int w = img.getWidth(), h = img.getHeight();
        int ix = ci.indX;
        int x0 = Math.max(0, ix + BAND_DX0);
        int x1 = Math.min(w - 1, ix + BAND_DX1);
        int y0 = Math.max(0, ci.indY - 30);
        int y1 = Math.min(h - 1, ci.indY + ci.indH + 30);
        if (x1 - x0 < 40 || y1 - y0 < 40) {
            return;
        }
        List rows = textLines(img, x0, y0, x1, y1);
        List valueRows = new ArrayList();
        for (int i = 0; i < rows.size(); i++) {
            int[] ln = (int[]) rows.get(i);
            int rh = ln[1] - ln[0] + 1;
            if (rh < 6 || rh > 12) {
                continue;
            }
            List cl = clusters(img, x0, x1, ln[0], ln[1]);
            // кластер «°C»
            int degIdx = -1;
            for (int k = 0; k < cl.size(); k++) {
                int[] c = (int[]) cl.get(k);
                int dx = c[0] - ix, cw = c[1] - c[0] + 1;
                if (dx >= DEG_DX0 && dx <= DEG_DX1 && cw >= 4 && cw <= 16) {
                    degIdx = k;
                    break;
                }
            }
            if (degIdx < 0) {
                continue; // не строка значения
            }
            int[] degc = (int[]) cl.get(degIdx);
            // кластер числа: левее «°C», самый правый из подходящих
            int[] valc = null;
            for (int k = 0; k < cl.size(); k++) {
                if (k == degIdx) {
                    continue;
                }
                int[] c = (int[]) cl.get(k);
                int cw = c[1] - c[0] + 1;
                int dx = c[0] - ix;
                if (cw >= VAL_MINW && cw <= VAL_MAXW && dx >= 180 && c[1] < degc[0]) {
                    if (valc == null || c[1] > valc[1]) {
                        valc = c;
                    }
                }
            }
            if (valc == null) {
                continue;
            }
            // полный текст значения: от числа до «°C» включительно
            valueRows.add(new int[]{ln[0], ln[1], valc[0], valc[1], degc[1]});
        }
        if (valueRows.size() >= 2) {
            int[] setR = (int[]) valueRows.get(0);
            int[] actR = (int[]) valueRows.get(1);
            ci.setText = recognize(img, setR[2], setR[0], setR[4], setR[1]);
            ci.actualText = recognize(img, actR[2], actR[0], actR[4], actR[1]);
            ci.setX = setR[2] - 4;
            ci.setY = setR[0] - 2;
            ci.setW = setR[4] - setR[2] + 9;
            ci.setH = setR[1] - setR[0] + 5;
            ci.actX = actR[2] - 4;
            ci.actY = actR[0] - 2;
            ci.actW = actR[4] - actR[2] + 9;
            ci.actH = actR[1] - actR[0] + 5;
            ci.setTemp = parseTemp(ci.setText);
            ci.actualTemp = parseTemp(ci.actualText);
        }
    }

    /** Горизонтальные строки тёмных пикселей в прямоугольнике. */
    private static List textLines(BufferedImage img, int x0, int y0, int x1, int y1) {
        List out = new ArrayList();
        boolean inLine = false;
        int start = 0;
        for (int y = y0; y <= y1; y++) {
            int dark = 0;
            for (int x = x0; x <= x1; x++) {
                if (isDark(img, x, y)) {
                    dark++;
                }
            }
            if (dark >= 2 && !inLine) {
                inLine = true;
                start = y;
            } else if (dark < 2 && inLine) {
                inLine = false;
                if (y - start >= 5) {
                    out.add(new int[]{start, y - 1});
                }
            }
        }
        if (inLine && y1 + 1 - start >= 5) {
            out.add(new int[]{start, y1});
        }
        return out;
    }

    /** Кластеры тёмных колонок (разделённые промежутком >= 6 px). */
    private static List clusters(BufferedImage img, int x0, int x1, int y0, int y1) {
        List raw = new ArrayList();
        boolean inC = false;
        int st = 0;
        for (int x = x0; x <= x1; x++) {
            boolean dark = false;
            for (int y = y0; y <= y1; y++) {
                if (isDark(img, x, y)) {
                    dark = true;
                    break;
                }
            }
            if (dark && !inC) {
                inC = true;
                st = x;
            } else if (!dark && inC) {
                inC = false;
                raw.add(new int[]{st, x - 1});
            }
        }
        if (inC) {
            raw.add(new int[]{st, x1});
        }
        // слить с зазором < 6
        List merged = new ArrayList();
        for (int i = 0; i < raw.size(); i++) {
            int[] c = (int[]) raw.get(i);
            if (!merged.isEmpty()) {
                int[] m = (int[]) merged.get(merged.size() - 1);
                if (c[0] - m[1] - 1 < 6) {
                    m[1] = c[1];
                    continue;
                }
            }
            merged.add(new int[]{c[0], c[1]});
        }
        return merged;
    }

    /** Тёмный пиксель (яркость < порога). */
    private static boolean isDark(BufferedImage img, int x, int y) {
        int c = img.getRGB(x, y);
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        int lum = (r * 77 + g * 151 + b * 28) >> 8;
        return lum < DARK_THRESHOLD;
    }

    /**
     * Шаблонный OCR строки (сегментация по тёмным колонкам).
     */
    private static String recognize(BufferedImage img, int x0, int y0, int x1, int y1) {
        StringBuffer sb = new StringBuffer();
        boolean inSeg = false;
        int segStart = 0;
        for (int x = x0; x <= x1; x++) {
            boolean dark = false;
            for (int y = y0; y <= y1; y++) {
                if (isDark(img, x, y)) {
                    dark = true;
                    break;
                }
            }
            if (dark && !inSeg) {
                inSeg = true;
                segStart = x;
            } else if (!dark && inSeg) {
                inSeg = false;
                sb.append(matchGlyph(img, segStart, y0, x - 1, y1));
            }
        }
        if (inSeg) {
            sb.append(matchGlyph(img, segStart, y0, x1, y1));
        }
        return sb.toString();
    }

    /** Сопоставление глифа с шаблонами (лучшее попиксельное совпадение). */
    private static char matchGlyph(BufferedImage img, int x0, int y0, int x1, int y1) {
        int gw = x1 - x0 + 1;
        int gh = y1 - y0 + 1;
        if (gw <= 0 || gh <= 0) {
            return '?';
        }
        boolean[][] px = new boolean[gh][gw];
        int firstDark = -1, lastDark = -1;
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                px[y][x] = isDark(img, x0 + x, y0 + y);
                if (px[y][x]) {
                    if (firstDark < 0) firstDark = y;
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
        for (int t = 0; t < GLYPHS.length; t++) {
            String[] tpl = GLYPHS[t];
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
                        boolean rv = (ry >= 0 && ry < gh && x < gw) && px[ry][x];
                        boolean tv = (ty >= 1 && ty <= tpl.length - 1 && x < tpl[ty].length()) && tpl[ty].charAt(x) == '#';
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
        if (bestScore > gw * hgt / 2 + 3) {
            return '?';
        }
        return best;
    }

    private static int firstDarkRow(String[] tpl) {
        for (int y = 1; y < tpl.length; y++) {
            if (tpl[y].indexOf('#') >= 0) {
                return y;
            }
        }
        return -1;
    }

    private static int lastDarkRow(String[] tpl) {
        for (int y = tpl.length - 1; y >= 1; y--) {
            if (tpl[y].indexOf('#') >= 0) {
                return y;
            }
        }
        return -1;
    }

    /**
     * Разбор температуры: "-40.00°C" -> -40.0; "Off°C" -> NaN.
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
     * Рисует на копии снимка рамки вокруг индикаторов и полей, подписи
     * статуса и температур; возвращает PNG в байтах.
     */
    public static byte[] annotate(BufferedImage src, List chambers) {
        try {
            BufferedImage img = new BufferedImage(src.getWidth(), src.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.drawImage(src, 0, 0, null);
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            } catch (Throwable ignore) {
            }
            for (int i = 0; i < chambers.size(); i++) {
                ChamberInfo ci = (ChamberInfo) chambers.get(i);
                int color = ci.running ? 0x00CC00 : 0xCC0000;
                g.setColor(new java.awt.Color(color));
                g.setStroke(new java.awt.BasicStroke(3f));
                g.drawRect(ci.indX - 4, ci.indY - 4, ci.indW + 8, ci.indH + 8);
                if (ci.setW > 0) {
                    g.drawRect(ci.setX, ci.setY, ci.setW, ci.setH);
                }
                if (ci.actW > 0) {
                    g.drawRect(ci.actX, ci.actY, ci.actW, ci.actH);
                }
                String label = "CAMERA " + ci.chamber + ": " + ci.statusRu()
                        + (ci.hasTemps() ? "  Set=" + fmt(ci.setTemp) + "  Actual=" + fmt(ci.actualTemp)
                        : (ci.setText != null ? "  Set=" + ci.setText
                        + (ci.actualText != null ? "  Actual=" + ci.actualText : "") : ""));
                int lx = ci.indX + ci.indW + 10;
                int ly = ci.indY - 8;
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 16));
                int tw = g.getFontMetrics().stringWidth(label) + 8;
                g.setColor(new java.awt.Color(0, 0, 0, 200));
                g.fillRect(lx - 2, ly - 18, tw, 24);
                g.setColor(java.awt.Color.WHITE);
                g.drawString(label, lx + 2, ly);
            }
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            System.err.println("[W2200ScreenAnalyzer] annotate failed: " + t);
            return new byte[0];
        }
    }

    /** Число с двумя знаками (для подписи). */
    private static String fmt(double v) {
        return Double.isNaN(v) ? "?" : (Math.round(v * 100.0) / 100.0 + "");
    }
}
