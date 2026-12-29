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
 *     затем «°C»;
 *   - в ЗАГОЛОВКЕ окна, в левом верхнем углу рядом с иконкой приложения,
 *     — имя файла установки («211226 - W-2200 [Chamber 1]» ->
 *     «211226»); оно выделяется рамкой на аннотированном снимке и
 *     попадает в сообщение на сервер.
 *
 * Алгоритм (проверен на реальных скриншотах W-2200 rev. 8.00/8.05,
 * разный масштаб окон, активные и неактивные окна):
 *   1. Robot делает полный снимок экрана.
 *   2. По всему экрану ищутся красные и зелёные индикаторы (связные
 *      области характерного цвета, почти квадратные 35..120 px).
 *   3. В полосе правее каждого индикатора (dx 150..320) ищутся текстовые
 *      строки; строка значения отличается кластером «°C» на dx 260..300
 *      от края индикатора; число — кластер левее «°C» (dx 180..270).
 *      Рамки полей (тёмно-красная у остановленной камеры, зелёная у
 *      работающей) срезаются геометрически.
 *   4. Числа распознаются шаблонным OCR (моноширинный шрифт полей
 *      W-2200, 5x9). «Off» для остановленной камеры.
 *   5. Заголовок окна: имя файла установки из левого верхнего угла
 *      (пороги 190/210 — заголовок активного окна блёклый), целиком —
 *      цифры, дефисы и буквы («211226-5ch1»).
 *   6. Сообщение на экране: диалог «Status» (кнопка OK) или
 *      «Chamber Timeout» (кнопки Retry/Cancel) — текст сообщения
 *      распознаётся интерфейсным шрифтом. Пара «O»+«K» подтверждается
 *      ГЕОМЕТРИЕЙ КНОПКИ (нижняя грань под парой + верхняя грань или
 *      ребро), иначе «O» и «K» находятся в произвольном тексте таблиц
 *      (C1/L Run Information) и иконок, где никакого сообщения нет.
 *      Варианты Win10 rev 8.00 и WinXP rev 6.92 (Setup_M_Type 27)
 *      разбираются одними правилами: у XP рёбра рамки диалога темнее
 *      порога и исключаются при разбивке строк (иначе заголовок
 *      диалога склеивается с текстом в «строку» 70+ px).
 *   7. «Run Finished …» / «Run Stopped …» (статус-бар окна или
 *      диалог) — камера СТОИТ, несмотря на красный индикатор СТАРТ/
 *      СТОП: цикл уже завершился, индикатор остаётся до закрытия
 *      диалога. Статус-бар — нижняя строка текста окна камеры.
 *   8. Снимок аннотируется: рамки вокруг индикаторов, полей, имени файла
 *      установки в заголовке и сообщения; подписи крупным шрифтом — на
 *      сервере оператору не нужно искать цифры самому.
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
        /**
         * Имя файла установки из ЗАГОЛОВКА ОКНА — левый верхний угол
         * окна, сразу после иконки приложения: «211226 - W-2200 [Chamber 1]»
         * -> «211226», «211226-5ch1 - W-2200 [Chamber 2]» -> «211226-5ch1».
         * null — не распознано.
         */
        public String setupFile;
        /** Рамка имени файла установки в заголовке окна (0 — не найдено). */
        public int sfX, sfY, sfW, sfH;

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
        /** Текст сообщения на экране (диалог с кнопкой OK/Retry/Cancel); null — сообщения нет. */
        public String message;
        /**
         * Имя файла установки ПЕРВОЙ камеры (совместимость с прежним
         * полем dataFile — текст сообщения на сервере); null — не распознано.
         */
        public String dataFile;
        /** Рамка сообщения на скриншоте (0 — нет). */
        public int msgX, msgY, msgW, msgH;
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
    //  высота: заголовки окон, диалоги, панели W-2200). Собраны с реальных
    //  скриншотов станции (порог 190: текст заголовка светло-серый на
    //  неактивном окне; чёрный текст диалогов). Один символ может иметь
    //  НЕСКОЛЬКО вариантов растра — matchGlyphT выбирает лучший по score.
    //  «3», «7», «8» — из сообщений диалогов реальных скриншотов
    //  («23-Dec-2026», «09:47:18», «18:20:54»); «U», «P», «p» — из
    //  диалога «Chamber Timeout» («Unable», «Press», «stop»); «y» — из
    //  «Run Stopped by Operator».
    // ------------------------------------------------------------------
    static final String[][] GLYPHS_UI = {
        {"-", "###"},
        {"-", "##"},
        {".", "#", "#"},
        {".", "#"},
        {"0", ".###.", "#..#.", "#...#", "#...#", "#...#", "#...#", "#..#.", ".###."},
        {"0", ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
        {"1", "..#", "###", "..#", "..#", "..#", "..#", "..#", "..#"},
        {"1", "..#", "###", "..#", "..#", "..#", "..#", "..#", "..#", "..#"},
        {"2", "####.", "...#.", "...#.", "...#.", "..#..", ".#...", "#....", "#####"},
        {"2", ".###.", "#...#", "....#", "....#", "...#.", "..#..", ".#...", "#....", "#####"},
        {"2", ".##.", "...#", "...#", "...#", "....", ".#..", "#...", "#...", "####"},
        {"3", "####", "...#", "...#", ".##.", "...#", "...#", "...#", "###."},
        {"4", "...#.", "..##.", "..##.", ".#.#.", ".#.#.", "#..#.", "#####", "...#.", "...#."},
        {"4", "...##.", "...##.", "..#.#.", ".#..#.", ".#..#.", "######", "....#.", "....#."},
        {"5", "####", "#...", "#...", "####", "...#", "...#", "...#", "###."},
        {"5", "#####", "#....", "#....", "####.", "#...#", "....#", "....#", "#...#", ".###."},
        {"6", ".###.", "##...", "#....", "####.", "#..##", "#...#", "#..##", ".###."},
        {"6", ".###.", "#...#", "#....", "#....", "####.", "#...#", "#...#", "#...#", ".###."},
        {"6", "..##.", ".....", "#....", "####.", "#....", "#...#", "#...#", "#..#.", ".###."},
        {"7", "#####", "...#.", "...#.", "..#..", "..#..", ".#...", ".#...", ".#..."},
        {"8", ".###.", "#..#.", "#..#.", ".##..", "#..#.", "#...#", "#..##", ".###."},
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
        {"P", "####.", "#...#", "#...#", "#..##", "####.", "#....", "#....", "#...."},
        {"R", "####..", "#...#.", "#...#.", "#...#.", "####..", "#..#..", "#...#.", "#....#"},
        {"R", "#####.", "#....#", "#....#", "#....#", "#####.", "#....#", "#....#", "#....#", "#....#"},
        {"S", "#", ".", ".", ".", "#", "#", "#"},
        {"S", ".###", "#...", "#...", ".#..", "..##", "...#", "...#", "####"},
        {"T", "#"},
        {"U", "#....#", "#....#", "#....#", "#....#", "#....#", "#....#", "##..##", ".####."},
        {"a", ".###.", "....#", ".####", "#...#", "#...#", ".####"},
        {"a", "####", "...#", ".###", "#..#", "#..#", "####"},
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
        {"o", ".###.", "##..#", "#...#", "#...#", "##..#", ".###."},
        {"p", "#####", "##..#", "#...#", "#...#", "##.##", "####.", "#...."},
        {"p", "#.##.", "##..#", "#...#", "#...#", "##..#", "####.", "#....", "#...."},
        {"r", "##", "#.", "#.", "#.", "#.", "#."},
        {"s", ".##", "#..", "##.", "..#", "..#", "###"},
        {"s", ".##.", "#..#", ".#..", "..#.", "#..#", ".##."},
        {"t", "#.", "#.", "##", "#.", "#.", "#.", "#.", ".#"},
        {"t", ".#..", ".#..", "####", ".#..", ".#..", ".#..", ".#..", ".###"},
        {"u", "#...#", "#...#", "#...#", "#...#", "#...#", ".####"},
        {"u", "#...#", "#...#", "#...#", "#...#", "#..##", ".##.#"},
        {"w", "#..#..#", "#..#..#", "#.#.#.#", "#.#.#.#", ".#...#.", ".#...#."},
        {"y", ".....", ".....", "#...#", ".#..#", ".#.#.", ".#.#.", "..##.", "..#.."},
        {"y", "#...#", ".#..#", ".#.#.", ".#.#.", "..##.", "..#..", "..#..", "##..."},
    };

    /** Порог бинаризации текста (тёмный текст на светлом фоне диалогов).
     *  110, а не 130: сообщения W-2200 рисуются ЖИРНЫМ шрифтом, у жирных
     *  соседних цифр антиалиасинг соприкасается (например «24» в «24-Dec»
     *  сливалось в один глиф) — более тёмный порог оставляет только ядра
     *  глифов и разводит их. */
    private static final int DARK_THRESHOLD = 110;
    /**
     * Маска полей значений камер. Порог 100 отсекает посторонние тёмные
     * включения, но ВКЛЮЧАЕТ ЗЕЛЁНЫЙ знак «-» перед температурой
     * (W-2200 рисует минус зелёным 0,204,0 — яркость 120, порогом 100 он
     * терялся, и знак температуры читался только по счастливому совпадению
     * с фрагментом соседней цифры). Зелёная РАМКА поля (работающая камера)
     * тоже попадает в маску — она убирается геометрически (см.
     * stripBorderRows/trimBorderCols в readChamberFields).
     */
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
    // darkLo — порог 130 (текст диалогов, кнопки).
    static boolean[][] darkLo;
    /**
     * Маска полей значений: тёмное ИЛИ зелёное (знак «-» температуры;
     * зелёная рамка работающей камеры попадает сюда же и убирается
     * геометрически — stripBorderRows/trimBorderCols).
     */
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
     *   - имя файла установки W2200 из заголовка каждого окна («211226 -
     *     W-2200 [Chamber 1]» -> «211226»; имя — в левом верхнем углу
     *     окна, сразу после иконки приложения);
     *   - сообщение на экране (модальный диалог: «Run Finished ...» с
     *     кнопкой OK, «Chamber Timeout / Unable to reach temperature.»
     *     с кнопками Retry/Cancel и т.п.).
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
            ci.setupFile = readChamberSetupFile(img, ci);
            if (res.dataFile == null && ci.setupFile != null) {
                res.dataFile = ci.setupFile;
            }
            res.chambers.add(ci);
        }
        MessageInfo mi = findPopupMessage(img);
        if (mi != null) {
            res.message = mi.text;
            res.msgX = mi.x;
            res.msgY = mi.y;
            res.msgW = mi.w;
            res.msgH = mi.h;
        }
        // Сообщение «Run Finished» / «Run Stopped» на экране: камера с
        // этим сообщением СТОИТ — НЕСМОТРЯ на состояние индикатора
        // СТАРТ/СТОП (цикл уже завершился, а красный индикатор остаётся
        // до закрытия диалога). Признак в двух местах:
        //   1) СТАТУС-БАР каждого окна камеры (нижняя строка текста
        //      окна) — «Run Finished 25-Dec-2026 07:18:20...»;
        //   2) МОДАЛЬНЫЙ ДИАЛОГ над окном камеры (окна камер идут
        //      сверху вниз: диалог относится к последней камере, чей
        //      индикатор выше него).
        for (int i = 0; i < res.chambers.size(); i++) {
            ChamberInfo ci = (ChamberInfo) res.chambers.get(i);
            int nextIndY = i + 1 < inds.size() ? ((int[]) inds.get(i + 1))[1] : -1;
            String bar = readChamberStatusBar(ci, nextIndY);
            if (isRunEndedText(bar)) {
                ci.running = false;
            }
        }
        if (mi != null && isRunEndedText(mi.text)) {
            int ch = chamberIndexAt(mi.y + mi.h / 2, inds);
            for (int i = 0; i < res.chambers.size(); i++) {
                ChamberInfo ci = (ChamberInfo) res.chambers.get(i);
                if (ci.chamber == ch) {
                    ci.running = false;
                }
            }
        }
        res.annotatedPng = annotate(img, res);
        return res;
    }

    /**
     * Текст сообщения говорит о ЗАВЕРШЕНИИ цикла («Run Finished …» /
     * «Run Stopped by Operator …»): фрагменты без первых букв —
     * заглавные R/F/S в строке статуса прорисованы иначе и читаются
     * неправильно («un Pinished»), строчные «inish»/«un topped»
     * читаются устойчиво.
     */
    static boolean isRunEndedText(String text) {
        if (text == null) {
            return false;
        }
        String low = text.toLowerCase();
        return low.indexOf("inish") >= 0 || low.indexOf("un topped") >= 0;
    }

    /**
     * Номер камеры, над чьим окном находится точка (диалог принадлежит
     * окну камеры). Окна камер идут сверху вниз, окно камеры i — от её
     * индикатора до индикатора следующей: диалог ниже индикатора
     * камеры i, но выше индикатора камеры i+1, принадлежит камере i+1.
     */
    static int chamberIndexAt(int y, List inds) {
        int cnt = 0;
        for (int i = 0; i < inds.size(); i++) {
            if (((int[]) inds.get(i))[1] <= y) {
                cnt++;
            }
        }
        return Math.max(1, cnt);
    }

    /**
     * Статус-бар окна камеры: НИЖНЯЯ строка текста окна (полоса поиска —
     * от полей значений вниз до заголовка следующего окна камеры, у
     * последней камеры — до панели задач). Рамки окон и панели задач —
     * сплошные тёмные линии — отбрасываются (это не текст); колонки
     * рамки окна (вертикали) не мешают разбивке на строки. Строка
     * статуса: «Run Finished 25-Dec-2026 07:18:20...», «Ready»,
     * «Measuring setup parameters [A022]...» (Win10 rev 8.00, Segoe UI)
     * и «Run Finished 26-Dec-2026 16:07:08...» (XP rev 6.92) — один
     * набор шаблонов GLYPHS_UI читает оба варианта.
     */
    static String readChamberStatusBar(ChamberInfo ci, int nextIndY) {
        int y0 = ci.indY + ci.indH + 40; // ниже полей значений камеры
        int y1 = nextIndY > 0 ? nextIndY - 100 : maskH - 31;
        if (y1 - y0 < 12 || y0 < 0) {
            return null;
        }
        List lines = textLinesNoVerticals(darkLo, 0, y0, maskW - 1, y1, 2);
        for (int i = lines.size() - 1; i >= 0; i--) {
            int[] ln = (int[]) lines.get(i);
            int h = ln[1] - ln[0] + 1;
            if (h < 5 || h > 14) {
                continue; // не строка текста
            }
            // сплошная тёмная линия (рамка окна/панели задач) — не текст;
            // 200 px: рамка окна 800+ px, панель задач во всю ширину, а
            // кромка панели статус-бара (119 px, входит в строку текста
            // верхним рядом) — не рамка
            if (solidRunLen(darkLo, 0, maskW - 1, ln[0]) >= 200
                    || solidRunLen(darkLo, 0, maskW - 1, ln[1]) >= 200) {
                continue;
            }
            return recognizeUI(darkLo, 0, ln[0], maskW - 1, ln[1], true);
        }
        return null;
    }

    /**
     * Маски тёмных пикселей из ОДНОЙ массовой выборки RGB (быстрее
     * попиксельного getRGB на порядки: весь экран — один проход).
     */
    private static void buildMasks(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] rgb = img.getRGB(0, 0, w, h, null, 0, w);
        boolean[][] lo = new boolean[h][];
        boolean[][] fld = new boolean[h][];
        for (int y = 0; y < h; y++) {
            boolean[] loR = new boolean[w];
            boolean[] fdR = new boolean[w];
            int base = y * w;
            for (int x = 0; x < w; x++) {
                int c = rgb[base + x];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int lum = (r * 77 + g * 151 + b * 28) >> 8;
                if (lum < DARK_THRESHOLD) {
                    loR[x] = true;
                }
                // поле значения: тёмное ИЛИ зелёное (знак «-» у температуры)
                if (lum < FIELD_THRESHOLD || (g >= 180 && r <= 70 && b <= 70)) {
                    fdR[x] = true;
                }
            }
            lo[y] = loR;
            fld[y] = fdR;
        }
        darkLo = lo;
        darkFld = fld;
        maskW = w;
        maskH = h;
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
     *
     * У ОСТАНОВЛЕННОЙ камеры поля обведены ТЁМНО-КРАСНОЙ рамкой, у
     * работающей — зелёной; обе рамки темнее порога и склеивают строку
     * (высота 16 вместо 9) и столбцы кластеров. Рамка убирается:
     *   - stripBorderRows — сплошные строки сверху/снизу;
     *   - trimBorderCols — сплошные колонки (высотой во всю строку) по
     *     краям кластеров; они отделены от текста пустым промежутком,
     * поэтому обрезка останавливается на нём.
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
            if (rh < 6 || rh > 22) {
                continue;
            }
            // рамка поля: убрать сплошные строки сверху/снизу
            ln = stripBorderRows(darkFld, x0, x1, ln[0], ln[1]);
            if (ln == null) {
                continue;
            }
            rh = ln[1] - ln[0] + 1;
            if (rh < 6 || rh > 12) {
                continue;
            }
            List cl = clusters(darkFld, x0, x1, ln[0], ln[1]);
            // рамка поля попадает в кластеры краями — обрезаем ДО проверок
            List tc = new ArrayList();
            for (int k = 0; k < cl.size(); k++) {
                tc.add(trimBorderCols(darkFld, (int[]) cl.get(k), ln[0], ln[1]));
            }
            // кластер «°C»
            int degIdx = -1;
            for (int k = 0; k < tc.size(); k++) {
                int[] c = (int[]) tc.get(k);
                int dx = c[0] - ix, cw = c[1] - c[0] + 1;
                if (dx >= DEG_DX0 && dx <= DEG_DX1 && cw >= 4 && cw <= 16) {
                    degIdx = k;
                    break;
                }
            }
            if (degIdx < 0) {
                continue; // не строка значения
            }
            int[] degc = (int[]) tc.get(degIdx);
            // кластер числа: левее «°C», самый правый из подходящих
            int[] valc = null;
            for (int k = 0; k < tc.size(); k++) {
                if (k == degIdx) {
                    continue;
                }
                int[] c = (int[]) tc.get(k);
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

    /**
     * Сплошные строки рамки поля: строка, в которой есть тёмный отрезок
     * длиной >= 50 px (рамка поля ~60 px, текст — короткие штрихи глифов).
     * Возвращает внутренний диапазон [top,bottom] без сплошных строк
     * сверху/снизу или null, если внутри ничего не осталось.
     */
    static int[] stripBorderRows(boolean[][] mask, int x0, int x1, int y0, int y1) {
        int top = y0, bottom = y1;
        while (top <= bottom && solidRowWithoutText(mask, x0, x1, top)) {
            top++;
        }
        while (bottom >= top && solidRowWithoutText(mask, x0, x1, bottom)) {
            bottom--;
        }
        if (bottom - top + 1 < 5) {
            return null;
        }
        return new int[]{top, bottom};
    }

    /**
     * Строка — СПЛОШНАЯ РАМКА без текста: есть отрезок >= 50 px, и ВНЕ
     * его (±2) тёмных пикселей меньше 2. Сплошная полоса с текстом на
     * тех же строках (полоса баннера за диалогом) рамкой НЕ считается.
     */
    private static boolean solidRowWithoutText(boolean[][] mask, int x0, int x1, int y) {
        int run = 0, maxRun = 0, maxRunEnd = -1;
        for (int x = x0; x <= x1; x++) {
            if (mask[y][x]) {
                run++;
                if (run > maxRun) {
                    maxRun = run;
                    maxRunEnd = x;
                }
            } else {
                run = 0;
            }
        }
        if (maxRun < 50) {
            return false;
        }
        int barS = Math.max(x0, maxRunEnd - maxRun + 1 - 2);
        int barE = Math.min(x1, maxRunEnd + 2);
        int outside = 0;
        for (int x = x0; x <= x1 && outside < 2; x++) {
            if (x >= barS && x <= barE) {
                continue;
            }
            if (mask[y][x]) {
                outside++;
            }
        }
        return outside < 2;
    }

    /** Самый длинный горизонтальный тёмный отрезок в строке. */
    static int solidRunLen(boolean[][] mask, int x0, int x1, int y) {
        int best = 0, run = 0;
        for (int x = x0; x <= x1; x++) {
            if (mask[y][x]) {
                run++;
                if (run > best) {
                    best = run;
                }
            } else {
                run = 0;
            }
        }
        return best;
    }

    /**
     * Колонки вертикальной рамки поля: у края кластера подряд идущие
     * колонки, тёмные во ВСЕХ строках диапазона. Обрезка идёт не дальше 5
     * колонций (рамка 3-4 px) и останавливается на пустом промежутке
     * между рамкой и текстом.
     */
    static int[] trimBorderCols(boolean[][] mask, int[] cluster, int y0, int y1) {
        int a = cluster[0], b = cluster[1];
        int hgt = y1 - y0 + 1;
        int trimmed = 0;
        while (a <= b && trimmed < 5 && fullCol(mask, a, y0, y1, hgt)) {
            a++;
            trimmed++;
        }
        trimmed = 0;
        while (b >= a && trimmed < 5 && fullCol(mask, b, y0, y1, hgt)) {
            b--;
            trimmed++;
        }
        if (b < a) {
            return cluster;
        }
        return new int[]{a, b};
    }

    /** Колонка тёмная во всём диапазоне строк (допуск 0 пустых). */
    private static boolean fullCol(boolean[][] mask, int x, int y0, int y1, int hgt) {
        for (int y = y0; y <= y1; y++) {
            if (!mask[y][x]) {
                return false;
            }
        }
        return true;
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

    /**
     * Строки текста без ДЛИННЫХ ВЕРТИКАЛЬНЫХ линий и СПЛОШНЫХ ПОЛОС:
     * колонки с тёмным вертикальным пробегом >= 40 строк (рёбра рамки
     * диалога, рамка окна) не учитываются при подсчёте тёмных пикселей
     * строки, а строки со сплошным тёмным отрезком >= 40 px (баннер
     * аннотации «СООБЩЕНИЕ», рамка-выделение текста, кромки окна)
     * считаются РАЗДЕЛИТЕЛЯМИ — разрывают строку. Без этого рамка
     * диалога Win-классики (Setup_M_Type 27, Windows XP) склеивает
     * заголовок диалога с текстом в одну «строку» 70+ px, а баннер
     * аннотации (на снимках, сохранённых сервером с рамками) — с
     * текстом сообщения в строку 40+ px.
     */
    static List textLinesNoVerticals(boolean[][] mask, int x0, int y0, int x1, int y1, int minCnt) {
        int w = x1 - x0 + 1;
        // копия окна, в которой стёрты ДЛИННЫЕ ВЕРТИКАЛЬНЫЕ ПРОБЕГИ
        // (>= 20 строк — не текст: рамки диалогов/окон 40+, баннер
        // аннотации 24, тёмная ячейка таблицы ~20; глиф не выше 12,
        // ЖИРНЫЙ текст диалогов XP — до 16). Стирается ТОЛЬКО САМ
        // ПРОБЕГ: баннер висит НАД текстом сообщения на тех же x —
        // столбец целиком стирать нельзя, пропадёт текст под баннером
        boolean[][] mm = new boolean[y1 - y0 + 1][w];
        for (int y = y0; y <= y1; y++) {
            System.arraycopy(mask[y], x0, mm[y - y0], 0, w);
        }
        for (int x = 0; x < w; x++) {
            int run = 0;
            for (int y = 0; y <= y1 - y0; y++) {
                if (mm[y][x]) {
                    run++;
                } else {
                    if (run >= 20) {
                        for (int k = y - run; k < y; k++) {
                            mm[k][x] = false;
                        }
                    }
                    run = 0;
                }
            }
            if (run >= 20) {
                for (int k = y1 - y0 + 1 - run; k <= y1 - y0; k++) {
                    mm[k][x] = false;
                }
            }
        }
        List out = new ArrayList();
        boolean inLine = false;
        int start = 0;
        for (int y = 0; y <= y1 - y0; y++) {
            int dark = 0, firstX = -1, lastX = -1;
            for (int x = 0; x < w; x++) {
                if (mm[y][x]) {
                    dark++;
                    if (firstX < 0) {
                        firstX = x;
                    }
                    lastX = x;
                }
            }
            // строка ТЕКСТА (тёмные знаки на светлом фоне) занимает
            // ~30..60 % своего размаха; «ИНВЕРСНЫЙ» текст (баннер
            // аннотации — тёмная плашка с белыми буквами, сплошная
            // полоса рамки/кромки, тёмная ячейка таблицы) — 70..100 %.
            // Строки с плотностью >= 70 % — РАЗДЕЛИТЕЛИ: баннер на
            // сохранённых сервером снимках не должен склеиваться с
            // текстом сообщения и разрезать его
            boolean textRow = false;
            if (dark >= minCnt && firstX >= 0) {
                int span = lastX - firstX + 1;
                if (span < 20 || dark * 10 < span * 7) {
                    textRow = true;
                }
            }
            if (textRow && !inLine) {
                inLine = true;
                start = y;
            } else if (!textRow && inLine) {
                inLine = false;
                if (y - start >= 5) {
                    out.add(new int[]{start + y0, y - 1 + y0});
                }
            }
        }
        if (inLine && y1 + 1 - (start + y0) >= 5) {
            out.add(new int[]{start + y0, y1});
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
     * Имя файла установки W2200 из ЗАГОЛОВКА ОКНА — оно в левом верхнем
     * углу окна, сразу после иконки приложения: «211226 - W-2200
     * [Chamber 1]» -> «211226», «211226-5ch1 - W-2200 [Chamber 2]» ->
     * «211226-5ch1». Имя может содержать не только цифры: цифры, дефисы
     * и буквы (например «5ch1»); чтение останавливается на пробеле
     * (зазор >= 4 px) или нераспознанном глифе — так отсекается
     * « - W-2200 [Chamber N]».
     *
     * Заголовок рисуется ПО-РАЗНОМУ: у неактивного окна — серый текст
     * на сером фоне (порог 190), у активного в светлой теме — очень
     * блёклый серый текст на белом (порог 190 даёт одни обрывки,
     * читается порогом 210). Пробуем оба порога.
     *
     * Поиск: полоса до 160 px НАД индикатором камеры; в ней — «светлые
     * полосы» (строки, где >= 50% пикселей светлее 200: фон окна; тёмный
     * рабочий стол вокруг отсекается). Сплошные тёмные колонки полосы
     * (тёмная полоса рабочего стола слева от окна) из маски исключаются,
     * иначе они склеивают все строки полосы в одну «строку текста».
     */
    private static String readChamberSetupFile(BufferedImage img, ChamberInfo ci) {
        int ix = ci.indX, iy = ci.indY;
        int bx0 = Math.max(0, ix - 450), bx1 = Math.min(maskW - 1, ix + 150);
        int by0 = Math.max(0, iy - 160), by1 = Math.max(0, iy - 20);
        if (bx1 - bx0 < 200 || by1 - by0 < 30) {
            return null;
        }
        // светлые полосы (фон окна)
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
            for (int ti = 0; ti < TITLE_THRESHOLDS.length; ti++) {
                boolean[][] m = buildTitleMask(img, bx0, bd[0], bx1, bd[1], TITLE_THRESHOLDS[ti]);
                List rows = titleTextLines(m, 0, m.length - 1);
                for (int ri = 0; ri < rows.size(); ri++) {
                    int[] ln = (int[]) rows.get(ri);
                    int rh = ln[1] - ln[0] + 1;
                    if (rh < 8 || rh > 16) {
                        continue;
                    }
                    List gl = clustersSingle(m, 0, m[0].length - 1, ln[0], ln[1]);
                    if (gl.size() < 5 || gl.size() > 40) {
                        continue;
                    }
                    int[] idx = new int[2];
                    String name = readNameRun(m, gl, ln[0], ln[1], idx);
                    if (name != null) {
                        int[] g0 = (int[]) gl.get(idx[0]);
                        int[] g1 = (int[]) gl.get(idx[1]);
                        ci.sfX = bx0 + g0[0] - 4;
                        ci.sfY = bd[0] + ln[0] - 2;
                        ci.sfW = g1[1] - g0[0] + 9;
                        ci.sfH = rh + 5;
                        return name;
                    }
                }
            }
        }
        return null;
    }

    /** Пороги маски заголовка: неактивное окно (серое) и активное (блёклое). */
    private static final int[] TITLE_THRESHOLDS = {190, 210};

    /**
     * Локальная маска полосы заголовка (порог thr) с исключением сплошных
     * тёмных колонок: колонка, тёмная в >= 90% строк полосы — фон
     * (тёмная полоса рабочего стола слева от окна), текстом быть не может.
     */
    private static boolean[][] buildTitleMask(BufferedImage img, int x0, int y0, int x1, int y1, int thr) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        boolean[][] m = new boolean[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                m[y][x] = lumAt(img, x0 + x, y0 + y) < thr;
            }
        }
        for (int x = 0; x < w; x++) {
            int dark = 0;
            for (int y = 0; y < h; y++) {
                if (m[y][x]) {
                    dark++;
                }
            }
            if (dark * 10 >= h * 9) {
                for (int y = 0; y < h; y++) {
                    m[y][x] = false;
                }
            }
        }
        return m;
    }

    /** Строки текста в локальной маске заголовка (minCnt 15 — иконка не склеивает). */
    private static List titleTextLines(boolean[][] m, int y0, int y1) {
        return textLines(m, 0, y0, m[0].length - 1, y1, 15);
    }

    /**
     * Имя файла установки: ПЕРВАЯ ЦИФРА + последующие глифы [0-9A-Za-z-].
     * До первой цифры глифы пропускаются (иконка приложения и пр.).
     * Глифы читаются ПОЛНЫМ набором GLYPHS_UI (буквы тоже входят в имя:
     * «211226-5ch1»): строгий цифровой набор здесь не годится — буква
     * «c» укладывается в его допуск и читается как «5». Остановка: пробел
     * (зазор >= 4 px), нераспознанный глиф «?», не-имя (не буква/цифра/
     * дефис) или 16 глифов. Цифр в имени должно быть >= 4 (даты-имена
     * вида 211226). idxOut[0]/[1] — индексы первого/последнего глифа имени.
     */
    static String readNameRun(boolean[][] mask, List gl, int y0, int y1, int[] idxOut) {
        StringBuffer run = new StringBuffer();
        int runStart = -1, runEnd = -1, digits = 0;
        boolean started = false;
        int prevEnd = -1;
        for (int k = 0; k < gl.size() && k < 18; k++) {
            int[] g = (int[]) gl.get(k);
            if (started && prevEnd >= 0 && g[0] - prevEnd - 1 >= 4) {
                break; // пробел — конец имени
            }
            char ch = matchGlyphT(mask, g[0], y0, g[1], y1, GLYPHS_UI, 0);
            boolean isDigit = ch >= '0' && ch <= '9';
            boolean okChar = isDigit || ch == '-' || (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
            if (!started && !isDigit) {
                prevEnd = g[1];
                continue; // пропустить иконку до первой цифры
            }
            if (!okChar) {
                break; // «?», скобки, «W» и пр. — имя закончилось
            }
            if (isDigit) {
                digits++;
            }
            if (!started) {
                started = true;
                runStart = k;
            }
            run.append(ch);
            runEnd = k;
            prevEnd = g[1];
        }
        if (run.length() >= 4 && digits >= 4) {
            idxOut[0] = runStart;
            idxOut[1] = runEnd;
            return run.toString();
        }
        return null;
    }

    /**
     * Сообщение на экране W2200: модальный диалог. Два вида:
     *   1) «Status» — текст (например «Run Finished 21-Dec-2026 16:05:29...»,
     *      у остановленной камеры «Run Stopped by Operator...») и КНОПКА OK.
     *      Текст может быть обведён красной рамкой-выделением (сплошные
     *      строки рамки склеивают строку текста в «строку» высотой 18 —
     *      рамка срезается stripBorderRows). У активного окна пара глифов
     *      «O»+«K» шире, чем раньше (зазор до 8 px).
     *   2) «Chamber Timeout» («Unable to reach temperature.» / «Press
     *      Retry...» / «Press Cancel...») — ДВЕ кнопки С РАМКАМИ (Retry |
     *      Cancel); пары глифов OK здесь нет. Кнопки ищутся как ПРИМЫКАЮЩИЕ
     *      прямоугольники: тёмная линия-верх (40..130 px) + такая же
     *      линия-низ через 14..30 строк, зазор между кнопками 2..15 px.
     *
     * Проверяется сначала пара кнопок с рамками (диалог ошибки важнее),
     * затем пара «O»+«K».
     */
    static MessageInfo findPopupMessage(BufferedImage img) {
        MessageInfo mi = findBorderedButtonMessage(img);
        if (mi != null) {
            return mi;
        }
        return findOkButtonMessage(img);
    }

    /**
     * Пара кнопок с рамками (Retry | Cancel): в строке y — тёмные
     * горизонтальные отрезки 40..130 px; два отрезка с зазором 2..15 px и
     * близкой шириной — края кнопок. Кнопка ПОДТВЕРЖДАЕТСЯ либо такой же
     * линией (верх/низ кнопки) в 14..30 строках выше или ниже, либо
     * вертикальным ребром (бок кнопки) высотой >= 10 строк; хотя бы у
     * одной кнопки пары должна быть парная линия (JPEG-скриншот может
     * «съесть» одну из линий, как верх кнопки Cancel на контрольном
     * Erorr.jpg). Текст сообщения — верхняя строка текста в 90 px над
     * кнопками.
     */
    static MessageInfo findBorderedButtonMessage(BufferedImage img) {
        for (int y = 0; y + 30 < maskH; y++) {
            List runs = darkRuns(darkLo, y, 40, 130);
            for (int i = 0; i + 1 < runs.size(); i++) {
                int[] a = (int[]) runs.get(i);
                for (int j = i + 1; j < runs.size(); j++) {
                    int[] b = (int[]) runs.get(j);
                    int wa = a[1] - a[0] + 1, wb = b[1] - b[0] + 1;
                    int gap = b[0] - a[1] - 1;
                    if (gap < 2 || gap > 15 || Math.abs(wa - wb) > 30) {
                        continue;
                    }
                    boolean aLine = hasRunCounterpart(a, y);
                    boolean bLine = hasRunCounterpart(b, y);
                    boolean aEdge = aLine || hasVerticalEdge(a, y);
                    boolean bEdge = bLine || hasVerticalEdge(b, y);
                    // КНОПКИ изнутри СВЕТЛЫЕ (серые с тёмным текстом);
                    // залитая тёмным ячейка таблицы Run Information тоже
                    // даёт пару «граней» с парной линией (высота ячейки
                    // 14..30) — но внутри она тёмная (>= 60 % пикселей)
                    boolean aInteriorOk = !aLine || runInteriorIsLight(a, y);
                    boolean bInteriorOk = !bLine || runInteriorIsLight(b, y);
                    if (aEdge && bEdge && (aLine || bLine) && aInteriorOk && bInteriorOk) {
                        // текст над кнопками (верхняя подходящая строка);
                        // вертикали рамки диалога не склеивают строки
                        // (диалоги Win-классики — см. textLinesNoVerticals)
                        int wx0 = Math.max(0, a[0] - 100), wx1 = Math.min(maskW - 1, b[1] + 60);
                        List rows = textLinesNoVerticals(darkLo, wx0, Math.max(0, y - 90), wx1, y - 6, 2);
                        for (int ri = 0; ri < rows.size(); ri++) {
                            MessageInfo mi = readMessageLine(img, (int[]) rows.get(ri), wx0, wx1, 130, a[0], b[1]);
                            if (mi != null) {
                                return mi;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Есть ли такая же линия (±3 px) в 14..30 строках выше или ниже. */
    private static boolean hasRunCounterpart(int[] run, int y) {
        for (int dir = -1; dir <= 1; dir += 2) {
            for (int d = 14; d <= 30; d++) {
                int yy = y + dir * d;
                if (yy < 0 || yy >= maskH) {
                    continue;
                }
                List runs = darkRuns(darkLo, yy, 40, 130);
                for (int k = 0; k < runs.size(); k++) {
                    int[] r = (int[]) runs.get(k);
                    if (Math.abs(r[0] - run[0]) <= 3 && Math.abs(r[1] - run[1]) <= 3) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * ВНУТРЕННОСТЬ кнопки СВЕТЛАЯ: между гранью и её парной линией
     * (14..30 строк, та же ширина ±3) — серый фон кнопки с тёмным
     * текстом (< 60 % тёмного). Тёмная ЗАЛИТКА (ячейка таблицы) — не
     * кнопка. Парной линии нет — считаем светлой (кнопка подтверждена
     * только ребром, JPEG мог съесть линию).
     */
    private static boolean runInteriorIsLight(int[] run, int y) {
        for (int dir = -1; dir <= 1; dir += 2) {
            for (int d = 14; d <= 30; d++) {
                int yy = y + dir * d;
                if (yy < 0 || yy >= maskH) {
                    continue;
                }
                List runs = darkRuns(darkLo, yy, 40, 130);
                for (int k = 0; k < runs.size(); k++) {
                    int[] r = (int[]) runs.get(k);
                    if (Math.abs(r[0] - run[0]) <= 3 && Math.abs(r[1] - run[1]) <= 3) {
                        int mid = y + dir * Math.max(3, d / 2);
                        if (mid < 0 || mid >= maskH) {
                            return true;
                        }
                        int len = run[1] - run[0] - 3;
                        if (len <= 0) {
                            return true;
                        }
                        int darkCnt = 0;
                        for (int x = run[0] + 2; x <= run[1] - 2; x++) {
                            if (darkLo[mid][x]) {
                                darkCnt++;
                            }
                        }
                        return darkCnt * 10 < len * 6; // < 60 % тёмного
                    }
                }
            }
        }
        return true;
    }

    /** Есть ли вертикальное ребро (бок кнопки) у края линии: колонка
     *  тёмная в >= 10 строках из 14..30 выше или ниже. */
    private static boolean hasVerticalEdge(int[] run, int y) {
        for (int dir = -1; dir <= 1; dir += 2) {
            for (int dx = 0; dx <= 2; dx++) {
                for (int side = 0; side <= 1; side++) {
                    int x = side == 0 ? run[0] + dx : run[1] - dx;
                    if (x < 0 || x >= maskW) {
                        continue;
                    }
                    int dark = 0;
                    for (int d = 0; d < 30; d++) {
                        int yy = y + dir * d;
                        if (yy >= 0 && yy < maskH && darkLo[yy][x]) {
                            dark++;
                        }
                    }
                    if (dark >= 10) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Тёмные горизонтальные отрезки длиной minLen..maxLen в строке y. */
    static List darkRuns(boolean[][] mask, int y, int minLen, int maxLen) {
        List out = new ArrayList();
        int x = 0;
        while (x < maskW) {
            if (!mask[y][x]) {
                x++;
                continue;
            }
            int st = x;
            while (x < maskW && mask[y][x]) {
                x++;
            }
            int len = x - st;
            if (len >= minLen && len <= maxLen) {
                out.add(new int[]{st, x - 1});
            }
        }
        return out;
    }

    /**
     * Пара глифов «O»+«K» (кнопка OK диалога «Status»). Проверки шире
     * прежних: у активного окна W-2200 кнопка крупнее — «O» 4..10 px,
     * «K» 3..8 px, зазор между ними до 8 px, высота строки 8..11.
     *
     * Пара — КНОПКА, а не случайные буквы: под парой (1..10 строк) —
     * тёмная НИЖНЯЯ ГРАНЬ кнопки (отрезок 20..110 px), причём пара
     * сидит ВНУТРИ грани с полями >= 8 px (у ложной пары «Off» в поле
     * значения текст прижат к левой рамке поля — поля нет), и у кнопки
     * есть либо верхняя грань (14..35 строк выше, тот же отрезок ±6),
     * либо вертикальное ребро >= 10 строк у края (у кнопки Win10 видны
     * только нижняя грань и правое ребро). Пары глифов в полосе панели
     * задач не рассматриваются: светлые цифры часов/кнопок в тёмной
     * панели дают произвольные «пары» и «грани».
     */
    static MessageInfo findOkButtonMessage(BufferedImage img) {
        int taskbarSkip = Math.max(1, maskH - 45);
        for (int y = 0; y + 12 <= maskH; y++) {
            for (int hh = 8; hh <= 11; hh++) {
                if (y + hh >= taskbarSkip) {
                    continue; // панель задач
                }
                List gl = clustersSingle(darkLo, 0, maskW - 1, y, y + hh);
                if (gl.size() < 2 || gl.size() > 500) {
                    continue;
                }
                for (int k = 0; k + 1 < gl.size(); k++) {
                    int[] a = (int[]) gl.get(k);
                    int[] b = (int[]) gl.get(k + 1);
                    int aw = a[1] - a[0] + 1, bw = b[1] - b[0] + 1;
                    int gap = b[0] - a[1] - 1;
                    if (aw < 4 || aw > 10 || bw < 3 || bw > 8 || gap < 0 || gap > 8) {
                        continue;
                    }
                    if (matchGlyphT(darkLo, a[0], y, a[1], y + hh, GLYPHS_UI, 0) != 'O') {
                        continue;
                    }
                    if (matchGlyphT(darkLo, b[0], y, b[1], y + hh, GLYPHS_UI, 0) != 'K') {
                        continue;
                    }
                    int[] btn = okButtonEdge(a[0], b[1], y + hh);
                    if (btn == null) {
                        continue; // под парой нет грани кнопки — ложная пара
                    }
                    if (!buttonHasTopOrEdge(btn)) {
                        continue; // грань есть, но это не кнопка (рамка поля и т.п.)
                    }
                    int wx0 = Math.max(0, a[0] - 400);
                    int wx1 = Math.min(maskW - 1, b[1] + 400);
                    List rows = textLinesNoVerticals(darkLo, wx0, Math.max(0, y - 90), wx1, y - 6, 2);
                    // кандидаты СНИЗУ ВВЕРХ; текст сообщения всегда над
                    // кнопкой В ПРЕДЕЛАХ ШИРИНЫ ДИАЛОГА — сначала нижняя
                    // из строк, чей распознанный текст пересекается с
                    // кнопкой по x (строки таблицы за диалогом кнопку не
                    // пересекают), иначе нижняя строка
                    List cands = new ArrayList();
                    for (int ri = rows.size() - 1; ri >= 0; ri--) {
                        int[] ln = (int[]) rows.get(ri);
                        if (y - ln[1] < 10) {
                            // строка на высоте САМОЙ КНОПКИ (кнопка выше
                            // своей пары глифов): в ней — текст таблицы
                            // установки ЗА диалогом, не текст сообщения
                            continue;
                        }
                        MessageInfo mi = readMessageLine(img, ln, wx0, wx1, 110, a[0], b[1]);
                        if (mi != null) {
                            cands.add(mi);
                        }
                    }
                    for (int ci = 0; ci < cands.size(); ci++) {
                        MessageInfo mi = (MessageInfo) cands.get(ci);
                        if (mi.x <= b[1] + 20 && mi.x + mi.w >= a[0] - 20) {
                            return mi;
                        }
                    }
                    if (!cands.isEmpty()) {
                        return (MessageInfo) cands.get(0);
                    }
                }
            }
        }
        return null;
    }

    /** Есть ли в строках ln[0..1] тёмный пиксель в полосе x0..x1. */
    static boolean lineTouchesX(int[] ln, int x0, int x1) {
        x0 = Math.max(0, x0);
        x1 = Math.min(maskW - 1, x1);
        if (x1 < x0) {
            return false;
        }
        for (int y = ln[0]; y <= ln[1]; y++) {
            for (int x = x0; x <= x1; x++) {
                if (darkLo[y][x]) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Нижняя грань кнопки под парой «O»+«K»: тёмный отрезок 20..110 px
     * в строках [pairY1+1 .. pairY1+10], накрывающий пару с полями
     * >= 8 px слева и справа. Возвращает int[]{x0, x1, y} или null.
     */
    private static int[] okButtonEdge(int a0, int b1, int pairY1) {
        for (int y = pairY1 + 1; y <= pairY1 + 10 && y < maskH; y++) {
            List runs = darkRuns(darkLo, y, 20, 110);
            for (int k = 0; k < runs.size(); k++) {
                int[] r = (int[]) runs.get(k);
                if (r[0] <= a0 - 8 && r[1] >= b1 + 8) {
                    return new int[]{r[0], r[1], y};
                }
            }
        }
        return null;
    }

    /**
     * Признак КНОПКИ у нижней грани: либо парная верхняя грань
     * (14..35 строк выше, отрезок той же ширины ±6 — рамка кнопки
     * Win-классики), либо вертикальное ребро (>= 10 тёмных строк из
     * 30 над гранью у её края, допуск ±4 px — у кнопки Win10 правое
     * ребро выступает за нижнюю грань на 4 px).
     */
    private static boolean buttonHasTopOrEdge(int[] btn) {
        for (int d = 14; d <= 35; d++) {
            int yy = btn[2] - d;
            if (yy < 0) {
                break;
            }
            List runs = darkRuns(darkLo, yy, 20, 110);
            for (int k = 0; k < runs.size(); k++) {
                int[] r = (int[]) runs.get(k);
                if (Math.abs(r[0] - btn[0]) <= 6 && Math.abs(r[1] - btn[1]) <= 6) {
                    return true;
                }
            }
        }
        for (int dx = 0; dx <= 4; dx++) {
            for (int side = 0; side <= 1; side++) {
                int x = side == 0 ? btn[0] + dx : btn[1] - dx;
                if (x < 0 || x >= maskW) {
                    continue;
                }
                int dark = 0;
                for (int y = Math.max(0, btn[2] - 30); y < btn[2]; y++) {
                    if (darkLo[y][x]) {
                        dark++;
                    }
                }
                if (dark >= 10) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Читает одну строку как текст сообщения. Порог thr подбирается под
     * диалог: 110 — сообщения «Status» (жирный шрифт: при 130 соседние
     * жирные цифры сливаются, например «24» в «24-Dec»); 130 — диалоги с
     * рамочными кнопками (JPEG-скриншоты: при 110 антиалиасинг разрывает
     * буквы, например «m» в «temperature»).
     *
     * Порядок: локальная маска строки (±35 строк контекста) -> убрать
     * тонкие ДЛИННЫЕ (40+ строк) вертикали — рёбра диалогового окна
     * (текст глифа выше 10 строк не бывает; рамка-выделение 18 строк и
     * баннер «СООБЩЕНИЕ» ниже порога) -> если строка высокая (15-30):
     * это текст в РАМКЕ-ВЫДЕЛЕНИИ — срезать вертикали рамки по её краям
     * (рамка шире текста, её вертикали срастаются с краями букв) и
     * сплошные строки рамки -> группа глифов: ПРИОРИТЕТ у групп,
     * пересекающихся по x с КНОПКОЙ (btnX0..btnX1, экранная координата;
     * на тех же строках за диалогом виден текст таблицы Run Information —
     * он ДЛИННЕЕ текста сообщения, но с кнопкой не пересекается), иначе
     * самая длинная (промежутки >= 20 px — мусор за пределами диалога)
     * -> распознавание интерфейсным шрифтом, >= 5 известных глифов,
     * ширина <= 400.
     */
    static MessageInfo readMessageLine(BufferedImage img, int[] ln0, int wx0, int wx1, int thr,
                                       int btnX0, int btnX1) {
        int mh = ln0[1] - ln0[0] + 1;
        if (mh < 7 || mh > 30) {
            return null;
        }
        // локальная маска с контекстом (для поиска длинных вертикальных линий)
        int rs = Math.max(0, ln0[0] - 35);
        int re = Math.min(maskH - 1, ln0[1] + 35);
        int ws = Math.max(0, wx0), we = Math.min(maskW - 1, wx1);
        int w = we - ws + 1, hh = re - rs + 1;
        if (w < 10 || hh < mh) {
            return null;
        }
        boolean[][] m = new boolean[hh][w];
        for (int y = 0; y < hh; y++) {
            for (int x = 0; x < w; x++) {
                m[y][x] = lumAt(img, ws + x, rs + y) < thr;
            }
        }
        // стереть ДЛИННЫЕ ВЕРТИКАЛЬНЫЕ ПРОБЕГИ (>= 20 строк — не
        // текст; глиф не выше 12, ЖИРНЫЙ текст диалогов XP — до 16):
        // рёбра рамки диалога (40+), тёмные ячейки таблицы (~20) и
        // БАННЕР АННОТАЦИИ «СООБЩЕНИЕ» (24 строки, тёмная плашка с
        // белым текстом). Стирается ТОЛЬКО САМ ПРОБЕГ: баннер висит
        // НАД текстом сообщения на тех же x — столбец целиком стирать
        // нельзя, пропадёт текст под баннером
        for (int x = 0; x < w; x++) {
            int run = 0;
            for (int y = 0; y < hh; y++) {
                if (m[y][x]) {
                    run++;
                } else {
                    if (run >= 20) {
                        for (int k = y - run; k < y; k++) {
                            m[k][x] = false;
                        }
                    }
                    run = 0;
                }
            }
            if (run >= 20) {
                for (int k = hh - run; k < hh; k++) {
                    m[k][x] = false;
                }
            }
        }
        // строка в локальных координатах
        int ly0 = ln0[0] - rs, ly1 = ln0[1] - rs;
        int[] ln = new int[]{ly0, ly1};
        // РАМКА-ВЫДЕЛЕНИЕ вокруг текста (красная, у «Run Finished…»):
        // сплошные строки рамки шире текста, её вертикали срастаются с
        // краями букв («Rrrn» вместо «Run»). Ищем сплошную строку (>= 50
        // px) РЯДОМ со строкой текста (в пределах ±6) и срезаем стойки
        // рамки ПО КРАЯМ СПЛОШНОГО ОТРЕЗКА — сама строка текста рамки
        // не касается (сплошные строки — разделители строк, см.
        // textLinesNoVerticals, в строку текста не попадают)
        int fr = -1;
        for (int d = 0; d <= 6 && fr < 0; d++) {
            if (ly0 - d >= 0 && solidRunLen(m, 0, w - 1, ly0 - d) >= 50) {
                fr = ly0 - d;
            } else if (ly1 + d < hh && solidRunLen(m, 0, w - 1, ly1 + d) >= 50) {
                fr = ly1 + d;
            }
        }
        if (fr >= 0) {
            int runS = -1, runE = -1, best = 0, run = 0, st = -1;
            for (int x = 0; x < w; x++) {
                if (m[fr][x]) {
                    if (st < 0) {
                        st = x;
                    }
                    run++;
                } else {
                    if (st >= 0 && run > best) {
                        best = run;
                        runS = st;
                        runE = x - 1;
                    }
                    st = -1;
                    run = 0;
                }
            }
            if (st >= 0 && run > best) {
                runS = st;
                runE = w - 1;
            }
            if (runS >= 0) {
                for (int x = runS; x <= runS + 4 && x < w; x++) {
                    for (int y = ly0; y <= ly1; y++) {
                        m[y][x] = false;
                    }
                }
                for (int x = Math.max(0, runE - 4); x <= runE; x++) {
                    for (int y = ly0; y <= ly1; y++) {
                        m[y][x] = false;
                    }
                }
            }
            ln = stripBorderRows(m, 0, w - 1, ly0, ly1);
            if (ln == null) {
                return null;
            }
        }
        List gl = clustersSingle(m, 0, w - 1, ln[0], ln[1]);
        if (gl.isEmpty()) {
            return null;
        }
        // группа глифов: приоритет — пересекающаяся по x с КНОПКОЙ
        // (текст таблицы за диалогом длиннее, но кнопки не касается),
        // иначе самая длинная (промежутки >= 20 px — мусор)
        int lb0 = btnX0 >= 0 ? btnX0 - ws - 20 : Integer.MAX_VALUE;
        int lb1 = btnX0 >= 0 ? btnX1 - ws + 20 : Integer.MIN_VALUE;
        int bestS = 0, bestCnt = 0, bestE = 0;
        int ovS = 0, ovCnt = 0, ovE = 0;
        int segS = 0;
        for (int k = 0; k <= gl.size(); k++) {
            boolean end = k == gl.size();
            if (!end && k > segS) {
                int[] g = (int[]) gl.get(k);
                int[] pg = (int[]) gl.get(k - 1);
                if (g[0] - pg[1] - 1 >= 20) {
                    end = true; // большой промежуток — конец группы
                }
            }
            if (end) {
                int[] gFirst = (int[]) gl.get(segS);
                int[] gLast = (int[]) gl.get(k - 1);
                if (k - segS > bestCnt) {
                    bestCnt = k - segS;
                    bestS = segS;
                    bestE = k - 1;
                }
                if (k - segS > ovCnt && gFirst[0] <= lb1 && gLast[1] >= lb0) {
                    ovCnt = k - segS;
                    ovS = segS;
                    ovE = k - 1;
                }
                segS = k;
            }
        }
        if (ovCnt >= 2) {
            bestCnt = ovCnt;
            bestS = ovS;
            bestE = ovE;
        }
        if (bestCnt < 2) {
            return null;
        }
        int[] first = (int[]) gl.get(bestS);
        int[] last = (int[]) gl.get(bestE);
        if (last[1] - first[0] + 1 > 700) {
            return null;
        }
        // строки ВЫБРАННОЙ группы глифов: на тех же строках за диалогом
        // идёт текст таблицы — группа даёт свою высоту текста (7..16);
        // глифы выравниваются по своим тёмным строкам (matchGlyphT)
        int ty0 = -1, ty1 = -1;
        for (int y = ln[0]; y <= ln[1]; y++) {
            for (int k = bestS; k <= bestE; k++) {
                int[] g = (int[]) gl.get(k);
                for (int x = g[0]; x <= g[1]; x++) {
                    if (m[y][x]) {
                        if (ty0 < 0) {
                            ty0 = y;
                        }
                        ty1 = y;
                        break;
                    }
                }
            }
        }
        if (ty0 < 0 || ty1 - ty0 + 1 < 5 || ty1 - ty0 + 1 > 16) {
            return null;
        }
        String txt = recognizeUI(m, first[0], ty0, last[1], ty1, true);
        // рамка-выделение по краям даёт «?» — срезаем
        while (txt.length() > 0 && txt.charAt(0) == '?') {
            txt = txt.substring(1);
        }
        while (txt.length() > 0 && txt.charAt(txt.length() - 1) == '?') {
            txt = txt.substring(0, txt.length() - 1);
        }
        int known = 0;
        for (int ci = 0; ci < txt.length(); ci++) {
            if (txt.charAt(ci) != '?') {
                known++;
            }
        }
        if (known >= 5) {
            MessageInfo mi = new MessageInfo();
            mi.text = txt;
            mi.x = ws + first[0] - 4;
            mi.y = rs + ty0 - 3;
            mi.w = last[1] - first[0] + 9;
            mi.h = ty1 - ty0 + 6;
            return mi;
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
            // рамки имени файла установки в заголовках окон (левый верхний
            // угол окна, рядом с иконкой) — по одной на каждое окно камеры
            if (res != null) {
                for (int i = 0; i < chambers.size(); i++) {
                    ChamberInfo ci = (ChamberInfo) chambers.get(i);
                    if (ci.sfW <= 0 || ci.setupFile == null) {
                        continue;
                    }
                    g.setColor(new java.awt.Color(0x0033CC));
                    g.setStroke(new java.awt.BasicStroke(2f));
                    g.drawRect(ci.sfX, ci.sfY, ci.sfW, ci.sfH);
                    String label = "Файл установки: " + ci.setupFile + ".MDB";
                    int lx = ci.sfX;
                    int ly = ci.sfY + ci.sfH + 20;
                    g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 14));
                    int tw = g.getFontMetrics().stringWidth(label) + 8;
                    g.setColor(new java.awt.Color(0, 40, 140, 200));
                    g.fillRect(lx - 2, ly - 16, tw, 22);
                    g.setColor(java.awt.Color.WHITE);
                    g.drawString(label, lx + 2, ly);
                }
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
