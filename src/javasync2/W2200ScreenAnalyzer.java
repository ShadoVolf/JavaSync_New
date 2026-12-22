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
        /** Текст сообщения на экране (диалог с кнопкой OK); null — сообщения нет. */
        public String message;
        /** Имя файла данных W2200 из заголовка окна (например "211226"); null — не распознано. */
        public String dataFile;
        /** Рамка сообщения на скриншоте (0 — нет). */
        public int msgX, msgY, msgW, msgH;
        /** Рамка имени файла в заголовке (0 — нет). */
        public int fileX, fileY, fileW, fileH;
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
        {"6", ".....", ".###.", "#...#", "#....", "#....", "####.", "#...#", "#...#", "#...#", ".###.", ".....", "....."},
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

    // ------------------------------------------------------------------
    //  Шаблоны глифов интерфейсного шрифта Windows (Segoe UI, ~8-9 px
    //  высота: заголовки окон, диалоги, панели W-2200). Собраны с реального
    //  скриншота станции (порог 190: текст заголовка светло-серый на
    //  неактивном окне). Один символ может иметь НЕСКОЛЬКО вариантов
    //  растра (чёрный текст диалогов и серый текст заголовков) —
    //  matchGlyphT выбирает лучший по.score. Глифы «7»/«8» на скриншоте
    //  не встретились — для заголовков используется цифровой набор
    //  GLYPHS_DIGITS (ниже), где 7/8 взяты из шрифта полей.
    // ------------------------------------------------------------------
    static final String[][] GLYPHS_UI = {
        {"-", "###"},
        {"-", "##"},
        {".", "#", "#"},
        {".", "#"},
        {"0", ".###.", "#..#.", "#...#", "#...#", "#...#", "#...#", "#..#.", ".###."},
        {"0", ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
        {"1", "..#", "###", "..#", "..#", "..#", "..#", "..#", "..#"},
        {"1", "..#", "###", "..#", "..#", "..#", "..#", "..#", "..#", "..#"},
        {"2", "####.", "...#.", "...#.", "...#.", "..#..", ".#...", "#....", "#####"},
        {"2", ".###.", "#...#", "....#", "....#", "...#.", "..#..", ".#...", "#....", "#####"},
        {"2", ".##.", "...#", "...#", "...#", "....", ".#..", "#...", "#...", "####"},
        {"4", "...#.", "..##.", "..##.", ".#.#.", ".#.#.", "#..#.", "#####", "...#.", "...#."},
        {"5", "####", "#...", "#...", "####", "...#", "...#", "...#", "###."},
        {"5", "#####", "#....", "#....", "####.", "#...#", "....#", "....#", "#...#", ".###."},
        {"6", ".###.", "##...", "#....", "####.", "#..##", "#...#", "#..##", ".###."},
        {"6", ".###.", "#...#", "#....", "#....", "####.", "#...#", "#...#", "#...#", ".###."},
        {"6", "..##.", ".....", "#....", "####.", "#....", "#...#", "#...#", "#..#.", ".###."},
        {"9", ".###.", "#..#.", "#...#", "#..##", "#####", "...#.", "...#", "###.."},
        {":", "#", "#", ".", ".", "#", "#"},
        {":", "#", ".", ".", ".", ".", "#"},
        {"C", ".####.", "#....#", "#.....", "#.....", "#.....", "#.....", "#.....", "#....#", ".####."},
        {"D", "#####.", "#...##", "#....#", "#....#", "#....#", "#....#", "#...##", "####.."},
        {"D", "####..", "#...#.", "#....#", "#....#", "#....#", "#....#", "#....#", "#...#.", "####.."},
        {"E", "#", ".", ".", ".", ".", ".", ".", ".", "#"},
        {"F", "#####", "#....", "#....", "####.", "#....", "#....", "#....", "#...."},
        {"F", "#"},
        {"K", "#..##", "#..#.", "#.#..", "##...", "###..", "#.#..", "#..#.", "#..##"},
        {"L", "#....", "#....", "#....", "#....", "#....", "#....", "#....", "#....", "#####"},
        {"O", "..####.", ".#...##", "#.....#", "#.....#", "#.....#", "#.....#", ".#...##", "..####."},
        {"R", "####..", "#...#.", "#...#.", "#...#.", "####..", "#..#..", "#...#.", "#....#"},
        {"R", "#####.", "#....#", "#....#", "#....#", "#####.", "#....#", "#....#", "#....#", "#....#"},
        {"S", "#", ".", ".", ".", "#", "#", "#"},
        {"T", "#"},
        {"a", ".###.", "....#", ".####", "#...#", "#...#", ".####"},
        {"b", "#....", "#....", "#....", "####.", "#...#", "#...#", "#...#", "#...#", "####."},
        {"c", ".###", "##..", "#...", "#...", "##..", ".###"},
        {"c", ".###.", "#...#", "#....", "#....", "#...#", ".###."},
        {"d", "....#", "....#", ".####", "##..#", "#...#", "#...#", "##..#", ".####"},
        {"d", "....#", "....#", "....#", ".####", "#...#", "#...#", "#...#", "#...#", ".####"},
        {"e", ".###", "#..#", "####", "#...", "##..", ".###"},
        {"e", ".###.", "#...#", "#####", "#....", "#...#", ".###."},
        {"f", ".#", "#.", "#.", "##", "#.", "#.", "#.", "#.", "#."},
        {"g", ".####", "#...#", "#...#", "#...#", "#...#", ".####"},
        {"h", "#....", "#....", "#.###", "##..#", "#...#", "#...#", "#...#", "#...#"},
        {"h", "#....", "#....", "#....", "#.##.", "##..#", "#...#", "#...#", "#...#", "#...#"},
        {"i", "#", ".", "#", "#", "#", "#", "#", "#"},
        {"i", "#", ".", ".", "#", "#", "#", "#", "#", "#"},
        {"k", "#....", "#....", "#....", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"},
        {"l", "#", "#", "#", "#", "#", "#", "#", "#", "#"},
        {"m", "###.##.", "#..#..#", "#..#..#", "#..#..#", "#..#..#", "#..#..#"},
        {"n", "#.###", "##..#", "#...#", "#...#", "#...#", "#...#"},
        {"n", "#.##.", "##..#", "#...#", "#...#", "#...#", "#...#"},
        {"o", ".###.", "#...#", "#...#", "#...#", "#...#", ".###."},
        {"r", "##", "#.", "#.", "#.", "#.", "#."},
        {"s", ".##", "#..", "##.", "..#", "..#", "###"},
        {"s", ".##.", "#..#", ".#..", "..#.", "#..#", ".##."},
        {"t", "#.", "#.", "##", "#.", "#.", "#.", "#.", ".#"},
        {"u", "#...#", "#...#", "#...#", "#...#", "#...#", ".####"},
        {"u", "#...#", "#...#", "#...#", "#...#", "#..##", ".##.#"},
        {"w", "#..#..#", "#..#..#", "#.#.#.#", "#.#.#.#", ".#...#.", ".#...#."},
    };

    /** Порог бинаризации текста (тёмный текст на светлом фоне полей). */
    private static final int DARK_THRESHOLD = 130;
    /** Порог для интерфейсного текста (светло-серый заголовок неактивного окна). */
    private static final int UI_THRESHOLD = 190;
    /** Порог для полей значений камер (отсекает посторонние тёмные включения). */
    private static final int FIELD_THRESHOLD = 100;
    /** Порог «светлого» фона окна (поиск полос заголовка/диалогов). */
    private static final int LIGHT_THRESHOLD = 200;
    /** Порог «достаточно красный» для индикатора STOP. */
    private static final int RED_R_MIN = 140, RED_OTHER_MAX = 95;
    /** Порог «достаточно зелёный» для индикатора START. */
    private static final int GREEN_G_MIN = 110, GREEN_OTHER_MAX = 115;
    /** Минимальный/максимальный размер индикатора (пиксели). */
    private static final int IND_MIN = 35, IND_MAX = 120;
    /** Максимум камер у одной установки W2200: всё сверх — ошибка определения. */
    public static final int MAX_CHAMBERS = 2;

    // Диапазоны (в пикселях от левого края индикатора)
    /** Полоса поиска текста: dx. */
    private static final int BAND_DX0 = 150, BAND_DX1 = 320;
    /** Кластер «°C»: признак строки значения. */
    private static final int DEG_DX0 = 260, DEG_DX1 = 300;
    /** Кластер числа: ширина. */
    private static final int VAL_MINW = 5, VAL_MAXW = 45;

    private static Robot robot;
    // Маски тёмных пикселей всего экрана: строятся ОДИН раз за цикл из
    // массовой выборки RGB (быстрее попиксельного getRGB в десятки раз).
    // darkLo — порог 130 (поля значений, текст диалогов); darkHi — порог
    // 190 (светло-серый текст заголовков неактивных окон).
    static boolean[][] darkLo;
    private static boolean[][] darkHi;
    /** Маска полей значений (порог 100): красный текст и чёрные подписи
     *  читаются так же, но посторонние тёмные включения (например, рамка
     *  аннотации, попавшая в переснимок) отсеиваются. */
    static boolean[][] darkFld;
    static int maskW, maskH;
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
        BufferedImage img = captureScreen();
        return analyze(img);
    }

    /**
     * Анализ ГОТОВОГО снимка (без Robot): самопроверка OCR, прогон на
     * сохранённых экранах. Кроме камер распознаёт:
     *   - имя файла данных W2200 из заголовка окна («211226 - W-2200
     *     [Chamber 1]» -> «211226») — светло-серый текст, порог 190;
     *   - сообщение на экране (модальный диалог с кнопкой OK, например
     *     «Run Finished 21-Dec-2026 16:05:29...»).
     */
    public static ScreenResult analyze(BufferedImage img) {
        ScreenResult res = new ScreenResult();
        if (img == null) {
            return res;
        }
        res.width = img.getWidth();
        res.height = img.getHeight();
        buildMasks(img);
        List inds = dedupIndicators(findIndicators(img));
        // У любой установки W2200 максимум 2 камеры. Индикаторы сверх двух
        // (камеры 3-6 и т.д.) — ошибка определения (ложный блоб: рамка,
        // другой красный/зелёный элемент экрана), они отбрасываются и
        // ни в статус, ни в таблицу w2200_status на сервере не попадают.
        if (inds.size() > MAX_CHAMBERS) {
            inds = inds.subList(0, MAX_CHAMBERS);
        }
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
        res.dataFile = findTitleFile(img, inds, res);
        MessageInfo mi = findPopupMessage(img);
        if (mi != null) {
            res.message = mi.text;
            res.msgX = mi.x;
            res.msgY = mi.y;
            res.msgW = mi.w;
            res.msgH = mi.h;
        }
        res.annotatedPng = annotate(img, res);
        return res;
    }

    /**
     * Маски тёмных пикселей двух порогов из ОДНОЙ массовой выборки RGB
     * (быстрее попиксельного getRGB на порядки: весь экран — один проход).
     */
    private static void buildMasks(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] rgb = img.getRGB(0, 0, w, h, null, 0, w);
        boolean[][] lo = new boolean[h][];
        boolean[][] hi = new boolean[h][];
        boolean[][] fld = new boolean[h][];
        for (int y = 0; y < h; y++) {
            boolean[] loR = new boolean[w];
            boolean[] hiR = new boolean[w];
            boolean[] fdR = new boolean[w];
            int base = y * w;
            for (int x = 0; x < w; x++) {
                int c = rgb[base + x];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int lum = (r * 77 + g * 151 + b * 28) >> 8;
                if (lum < DARK_THRESHOLD) {
                    loR[x] = true;
                }
                if (lum < UI_THRESHOLD) {
                    hiR[x] = true;
                }
                if (lum < FIELD_THRESHOLD) {
                    fdR[x] = true;
                }
            }
            lo[y] = loR;
            hi[y] = hiR;
            fld[y] = fdR;
        }
        darkLo = lo;
        darkHi = hi;
        darkFld = fld;
        maskW = w;
        maskH = h;
    }

    /** Тёмный пиксель по маске порога 190 (интерфейсный текст). */
    private static boolean isDarkHi(BufferedImage img, int x, int y) {
        if (darkHi != null && x >= 0 && x < maskW && y >= 0 && y < maskH) {
            return darkHi[y][x];
        }
        int c = img.getRGB(x, y);
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        int lum = (r * 77 + g * 151 + b * 28) >> 8;
        return lum < UI_THRESHOLD;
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

    /**
     * Убирает вложенные блобы ОДНОГО цвета: при некоторых масштабах
     * STOP-знак распадается на «кольцо» и «ядро» (белая окантовка между
     * ними) — остаётся внешний прямоугольник, иначе одна камера
     * учитывается дважды.
     */
    private static List dedupIndicators(List out) {
        List res = new ArrayList();
        for (int i = 0; i < out.size(); i++) {
            int[] b = (int[]) out.get(i);
            boolean drop = false;
            long areaB = (long) (b[2] - b[0] + 1) * (b[3] - b[1] + 1);
            for (int j = 0; j < out.size() && !drop; j++) {
                int[] c = (int[]) out.get(j);
                if (i == j) {
                    continue;
                }
                boolean cContainsB = c[0] <= b[0] && c[1] <= b[1] && c[2] >= b[2] && c[3] >= b[3];
                boolean bContainsC = b[0] <= c[0] && b[1] <= c[1] && b[2] >= c[2] && b[3] >= c[3];
                long areaC = (long) (c[2] - c[0] + 1) * (c[3] - c[1] + 1);
                if (c[4] == b[4] && cContainsB && areaC > areaB) {
                    // тот же цвет снаружи (кольцо/ядро STOP-знака) — внутренний лишний
                    drop = true;
                } else if (c[4] != b[4] && bContainsC && areaB > areaC) {
                    // внутри b блоб ДРУГОГО цвета (рамка-декорация вокруг
                    // индикатора, например рамка аннотации) — снаружи лишний
                    drop = true;
                }
            }
            if (!drop) {
                res.add(b);
            }
        }
        return res;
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
        List rows = textLines(darkFld, x0, y0, x1, y1, 2);
        List valueRows = new ArrayList();
        for (int i = 0; i < rows.size(); i++) {
            int[] ln = (int[]) rows.get(i);
            int rh = ln[1] - ln[0] + 1;
            if (rh < 6 || rh > 12) {
                continue;
            }
            List cl = clusters(darkFld, x0, x1, ln[0], ln[1]);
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
            ci.setText = recognize(darkFld, setR[2], setR[0], setR[4], setR[1]);
            ci.actualText = recognize(darkFld, actR[2], actR[0], actR[4], actR[1]);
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

    /** Горизонтальные строки тёмных пикселей в прямоугольнике (minCnt —
     *  минимум тёмных пикселей в строке: 2 для текста полей, 15 для
     *  заголовка окна — чтобы иконка приложения не склеивала строки). */
    static List textLines(boolean[][] mask, int x0, int y0, int x1, int y1, int minCnt) {
        List out = new ArrayList();
        boolean inLine = false;
        int start = 0;
        for (int y = y0; y <= y1; y++) {
            int dark = 0;
            for (int x = x0; x <= x1; x++) {
                if (mask[y][x]) {
                    dark++;
                }
            }
            if (dark >= minCnt && !inLine) {
                inLine = true;
                start = y;
            } else if (dark < minCnt && inLine) {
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
    private static List clusters(boolean[][] mask, int x0, int x1, int y0, int y1) {
        List raw = new ArrayList();
        boolean inC = false;
        int st = 0;
        for (int x = x0; x <= x1; x++) {
            boolean dark = false;
            for (int y = y0; y <= y1; y++) {
                if (mask[y][x]) {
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

    /** Тёмный пиксель (яркость < порога) — маска порога 130. */
    private static boolean isDark(BufferedImage img, int x, int y) {
        if (darkLo != null && x >= 0 && x < maskW && y >= 0 && y < maskH) {
            return darkLo[y][x];
        }
        int c = img.getRGB(x, y);
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        int lum = (r * 77 + g * 151 + b * 28) >> 8;
        return lum < DARK_THRESHOLD;
    }

    /** Яркость пикселя (для поиска светлых полос фона окна). */
    private static int lumAt(BufferedImage img, int x, int y) {
        int c = img.getRGB(x, y);
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        return (r * 77 + g * 151 + b * 28) >> 8;
    }

    /**
     * Сегментация строки на глифы по пустым колонкам (как в recognize).
     * Возвращает список int[]{x0, x1}.
     */
    static List clustersSingle(boolean[][] mask, int x0, int x1, int y0, int y1) {
        List out = new ArrayList();
        boolean inSeg = false;
        int segStart = 0;
        for (int x = x0; x <= x1; x++) {
            boolean dark = false;
            for (int y = y0; y <= y1; y++) {
                if (mask[y][x]) {
                    dark = true;
                    break;
                }
            }
            if (dark && !inSeg) {
                inSeg = true;
                segStart = x;
            } else if (!dark && inSeg) {
                inSeg = false;
                out.add(new int[]{segStart, x - 1});
            }
        }
        if (inSeg) {
            out.add(new int[]{segStart, x1});
        }
        return out;
    }

    /**
     * Шаблонный OCR строки шрифта ПОЛЕЙ (сегментация по тёмным колонкам).
     */
    private static String recognize(boolean[][] mask, int x0, int y0, int x1, int y1) {
        StringBuffer sb = new StringBuffer();
        List gl = clustersSingle(mask, x0, x1, y0, y1);
        for (int k = 0; k < gl.size(); k++) {
            int[] g = (int[]) gl.get(k);
            sb.append(matchGlyphT(mask, g[0], y0, g[1], y1, GLYPHS, 0));
        }
        return sb.toString();
    }

    /**
     * OCR строки ИНТЕРФЕЙСНЫМ шрифтом (GLYPHS_UI); spaces=true — пробел
     * вставляется при зазоре между глифами >= 4 px (граница слова).
     */
    static String recognizeUI(boolean[][] mask, int x0, int y0, int x1, int y1, boolean spaces) {
        StringBuffer sb = new StringBuffer();
        List gl = clustersSingle(mask, x0, x1, y0, y1);
        int prevEnd = -1;
        for (int k = 0; k < gl.size(); k++) {
            int[] g = (int[]) gl.get(k);
            if (spaces && prevEnd >= 0 && g[0] - prevEnd - 1 >= 4) {
                sb.append(' ');
            }
            sb.append(matchGlyphT(mask, g[0], y0, g[1], y1, GLYPHS_UI, 0));
            prevEnd = g[1];
        }
        return sb.toString();
    }

    /** Сопоставление глифа с шаблонами шрифта полей. */
    private static char matchGlyph(boolean[][] mask, int x0, int y0, int x1, int y1) {
        return matchGlyphT(mask, x0, y0, x1, y1, GLYPHS, 0);
    }

    /**
     * Сопоставление глифа с таблицей шаблонов (лучшее попиксельное
     * совпадение). maxScore > 0 — жёсткий предел расхождений (для
     * цифрового набора заголовка); 0 — обычный порог gw*hgt/2 + 3.
     */
    static char matchGlyphT(boolean[][] mask, int x0, int y0, int x1, int y1,
                                    String[][] table, int maxScore) {
        int gw = x1 - x0 + 1;
        int gh = y1 - y0 + 1;
        if (gw <= 0 || gh <= 0 || x0 < 0 || y0 < 0 || x1 >= maskW || y1 >= maskH) {
            return '?';
        }
        boolean[][] px = new boolean[gh][gw];
        int firstDark = -1, lastDark = -1;
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                px[y][x] = mask[y0 + y][x0 + x];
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
        for (int t = 0; t < table.length; t++) {
            String[] tpl = table[t];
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
        int cap = maxScore > 0 ? maxScore : gw * hgt / 2 + 3;
        if (bestScore > cap) {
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

    /** Результат распознавания сообщения на экране. */
    static class MessageInfo {
        String text;
        int x, y, w, h;
    }

    /** Цифровой набор для заголовка окна: цифры GLYPHS_UI + «7»/«8» из шрифта полей. */
    private static final String[][] GLYPHS_DIGITS = buildDigitsTable();

    private static String[][] buildDigitsTable() {
        List l = new ArrayList();
        for (int i = 0; i < GLYPHS_UI.length; i++) {
            String ch = GLYPHS_UI[i][0];
            if (ch.length() == 1 && ch.charAt(0) >= '0' && ch.charAt(0) <= '9') {
                l.add(GLYPHS_UI[i]);
            }
        }
        for (int i = 0; i < GLYPHS.length; i++) {
            String ch = GLYPHS[i][0];
            if (ch.equals("7") || ch.equals("8")) {
                l.add(GLYPHS[i]);
            }
        }
        return (String[][]) l.toArray(new String[0][]);
    }

    /**
     * Имя файла данных W2200 из заголовка окна: «211226 - W-2200 [Chamber 1]»
     * -> «211226» (дата YYMMDD; имя — в левом верхнем углу, до «- W»).
     *
     * Поиск: полоса до 160 px НАД первым индикатором камеры; в ней —
     * «светлые полосы» (строки, где >= 50% пикселей светлее 200: фон
     * окна; тёмный рабочий стол вокруг отсекается), внутри полосы строки
     * текста по порогу 190 (minCnt 15 — иконка приложения слева не
     * склеивает строки), у строки берётся ПЕРВАЯ последовательность
     * цифр длиной >= 4 (только цифровой набор: «6» серого заголовка не
     * путается с «b» из полного набора).
     */
    private static String findTitleFile(BufferedImage img, List inds, ScreenResult res) {
        if (inds.isEmpty()) {
            return null;
        }
        int[] r = (int[]) inds.get(0);
        int ix = r[0], iy = r[1];
        int bx0 = Math.max(0, ix - 450), bx1 = Math.min(maskW - 1, ix + 150);
        int by0 = Math.max(0, iy - 160), by1 = Math.max(0, iy - 20);
        if (bx1 - bx0 < 200 || by1 - by0 < 30) {
            return null;
        }
        // светлые полосы
        List bands = new ArrayList();
        int bs = -1;
        for (int y = by0; y <= by1; y++) {
            int light = 0;
            for (int x = bx0; x <= bx1; x++) {
                if (lumAt(img, x, y) >= LIGHT_THRESHOLD) {
                    light++;
                }
            }
            boolean lightRow = light >= (bx1 - bx0 + 1) / 2;
            if (lightRow && bs < 0) {
                bs = y;
            }
            if (!lightRow && bs >= 0) {
                if (y - bs >= 20) {
                    bands.add(new int[]{bs, y - 1});
                }
                bs = -1;
            }
        }
        if (bs >= 0 && by1 + 1 - bs >= 20) {
            bands.add(new int[]{bs, by1});
        }
        for (int bi = 0; bi < bands.size(); bi++) {
            int[] bd = (int[]) bands.get(bi);
            List rows = textLines(darkHi, bx0, bd[0], bx1, bd[1], 15);
            for (int ri = 0; ri < rows.size(); ri++) {
                int[] ln = (int[]) rows.get(ri);
                int rh = ln[1] - ln[0] + 1;
                if (rh < 8 || rh > 16) {
                    continue;
                }
                List gl = clustersSingle(darkHi, bx0, bx1, ln[0], ln[1]);
                if (gl.size() < 5 || gl.size() > 40) {
                    continue;
                }
                int[] idx = new int[2];
                String digits = leadingDigitRun(darkHi, gl, ln[0], ln[1], idx);
                if (digits != null) {
                    int[] g0 = (int[]) gl.get(idx[0]);
                    int[] g1 = (int[]) gl.get(idx[1]);
                    res.fileX = g0[0] - 4;
                    res.fileY = ln[0] - 2;
                    res.fileW = g1[1] - g0[0] + 9;
                    res.fileH = rh + 5;
                    return digits;
                }
            }
        }
        return null;
    }

    /**
     * Первая последовательность из >= 4 цифр в строке глифов (пропуская
     * значки перед числом — иконку приложения и пр.). idxOut[0]/[1] —
     * индексы первого/последнего глифа последовательности.
     */
    private static String leadingDigitRun(boolean[][] mask, List gl, int y0, int y1, int[] idxOut) {
        String run = "";
        int runStart = -1, runEnd = -1;
        boolean started = false;
        for (int k = 0; k < gl.size() && k < 12; k++) {
            int[] g = (int[]) gl.get(k);
            char ch = matchGlyphT(mask, g[0], y0, g[1], y1, GLYPHS_DIGITS, 12);
            if (ch >= '0' && ch <= '9') {
                if (!started) {
                    started = true;
                    runStart = k;
                }
                run += ch;
                runEnd = k;
            } else if (started) {
                break;
            }
        }
        if (run.length() >= 4) {
            idxOut[0] = runStart;
            idxOut[1] = runEnd;
            return run;
        }
        return null;
    }

    /**
     * Сообщение на экране W2200: модальный диалог с кнопкой OK — пара
     * глифов «O»+«K» (ширина 5..9 / 4..7, зазор 1..4, высота 7..10) в
     * строке, а ВЫШЕ кнопки в пределах 90 px — строка текста высотой
     * 7..14 шириной до 400 px (например «Run Finished 21-Dec-2026
     * 16:05:29...»). Возвращается БЛИЖАЙШАЯ к кнопке подходящая строка.
     */
    static MessageInfo findPopupMessage(BufferedImage img) {
        for (int y = 0; y + 12 <= maskH; y++) {
            for (int hh = 8; hh <= 10; hh++) {
                List gl = clustersSingle(darkLo, 0, maskW - 1, y, y + hh);
                if (gl.size() < 2 || gl.size() > 60) {
                    continue;
                }
                for (int k = 0; k + 1 < gl.size(); k++) {
                    int[] a = (int[]) gl.get(k);
                    int[] b = (int[]) gl.get(k + 1);
                    int aw = a[1] - a[0] + 1, bw = b[1] - b[0] + 1;
                    int gap = b[0] - a[1] - 1;
                    if (aw < 5 || aw > 9 || bw < 4 || bw > 7 || gap < 0 || gap > 4) {
                        continue;
                    }
                    if (matchGlyphT(darkLo, a[0], y, a[1], y + hh, GLYPHS_UI, 0) != 'O') {
                        continue;
                    }
                    if (matchGlyphT(darkLo, b[0], y, b[1], y + hh, GLYPHS_UI, 0) != 'K') {
                        continue;
                    }
                    int wx0 = Math.max(0, a[0] - 300);
                    int wx1 = Math.min(maskW - 1, b[1] + 120);
                    List rows = textLines(darkLo, wx0, Math.max(0, y - 90), wx1, y - 6, 2);
                    for (int ri = rows.size() - 1; ri >= 0; ri--) {
                        int[] ln = (int[]) rows.get(ri);
                        int mh = ln[1] - ln[0] + 1;
                        if (mh < 7 || mh > 14) {
                            continue;
                        }
                        List mgl = clustersSingle(darkLo, wx0, wx1, ln[0], ln[1]);
                        if (mgl.isEmpty()) {
                            continue;
                        }
                        int[] first = (int[]) mgl.get(0);
                        int[] last = (int[]) mgl.get(mgl.size() - 1);
                        if (last[1] - first[0] + 1 > 400) {
                            continue;
                        }
                        String txt = recognizeUI(darkLo, first[0], ln[0], last[1], ln[1], true);
                        int known = 0;
                        for (int ci = 0; ci < txt.length(); ci++) {
                            if (txt.charAt(ci) != '?') {
                                known++;
                            }
                        }
                        if (known >= 5) {
                            MessageInfo mi = new MessageInfo();
                            mi.text = txt;
                            mi.x = first[0] - 4;
                            mi.y = ln[0] - 3;
                            mi.w = last[1] - first[0] + 9;
                            mi.h = mh + 6;
                            return mi;
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Разбор температуры: "-40.00°C" -> -40.0; "-60.00." (хвостовая точка
     * от символа градуса) -> -60.0; "Off°C" -> NaN.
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
     * Рисует на копии снимка рамки вокруг индикаторов и полей, подписи
     * статуса и температур; возвращает PNG в байтах.
     */
    public static byte[] annotate(BufferedImage src, List chambers) {
        return annotate(src, chambers, null);
    }

    /** Аннотирование с результатом анализа: + рамка сообщения и имени файла. */
    public static byte[] annotate(BufferedImage src, ScreenResult res) {
        return annotate(src, res.chambers, res);
    }

    private static byte[] annotate(BufferedImage src, List chambers, ScreenResult res) {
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
            // рамка сообщения на экране (если найдено)
            if (res != null && res.msgW > 0) {
                g.setColor(new java.awt.Color(0xCC0000));
                g.setStroke(new java.awt.BasicStroke(3f));
                g.drawRect(res.msgX, res.msgY, res.msgW, res.msgH);
                String label = "СООБЩЕНИЕ: " + res.message;
                int lx = res.msgX;
                int ly = res.msgY - 8;
                if (ly < 20) {
                    ly = res.msgY + res.msgH + 18;
                }
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 16));
                int tw = g.getFontMetrics().stringWidth(label) + 8;
                g.setColor(new java.awt.Color(120, 0, 0, 200));
                g.fillRect(lx - 2, ly - 18, tw, 24);
                g.setColor(java.awt.Color.WHITE);
                g.drawString(label, lx + 2, ly);
            }
            // рамка имени файла в заголовке (если найдено)
            if (res != null && res.fileW > 0 && res.dataFile != null) {
                g.setColor(new java.awt.Color(0x0033CC));
                g.setStroke(new java.awt.BasicStroke(2f));
                g.drawRect(res.fileX, res.fileY, res.fileW, res.fileH);
                String label = "Файл: " + res.dataFile + ".MDB";
                int lx = res.fileX;
                int ly = res.fileY + res.fileH + 20;
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 14));
                int tw = g.getFontMetrics().stringWidth(label) + 8;
                g.setColor(new java.awt.Color(0, 40, 140, 200));
                g.fillRect(lx - 2, ly - 16, tw, 22);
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

    /** Число с двумя знаками (для подписи), например "-60.00". */
    private static String fmt(double v) {
        if (Double.isNaN(v)) {
            return "?";
        }
        double r = Math.round(v * 100.0) / 100.0;
        try {
            return String.format(java.util.Locale.US, "%.2f", r);
        } catch (Throwable t) {
            return String.valueOf(r);
        }
    }
}
