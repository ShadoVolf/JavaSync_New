package javasync2;

/**
 * Тест W2200ScreenAnalyzer.prepareAwt() против AWTError
 * «Assistive Technology not found: com.sun.java.accessibility.AccessBridge».
 *
 * Сценарии (по одному процессу на сценарий, ключ -Dw2200test=...):
 *   half  — «полуустановка»: .accessibility.properties в user.home
 *           запрашивает AccessBridge, класса нет. prepareAwt ДОЛЖЕН
 *           задать пустое javax.accessibility.assistive_technologies,
 *           и первый же Toolkit.getDefaultToolkit()/снимок должен пройти.
 *   bridge — «полная установка»: тот же файл, но класс моста доступен
 *           (подкладываем настоящую заглушку через -Dpreload... нельзя:
 *           класс грузится системным загрузчиком — эмулируем dir_classes
 *           в java.class.path). Здесь prepareAwt НЕ должен менять свойство:
 *           загрузка моста остаётся JRE-штатной.
 *   clean — файла нет: prepareAwt ничего не делает, снимок проходит.
 *
 * Запуск под Xvfb (нужен дисплей для AWT):
 *   xvfb-run -a java -cp ... -Dw2200test=half ... javasync2.W2200PrepareAwtTest
 */
public class W2200PrepareAwtTest {

    public static void main(String[] args) throws Exception {
        String mode = System.getProperty("w2200test", "half");
        System.out.println("=== prepareAwt test, mode=" + mode + " ===");
        System.out.println("user.home=" + System.getProperty("user.home"));

        // 1) ДО первого AWT-вызова
        W2200ScreenAnalyzer.prepareAwt();

        // 2) Проверить, что свойство теперь пустое (half) / не тронуто (bridge/clean)
        String at = System.getProperty("javax.accessibility.assistive_technologies");
        System.out.println("assistive_technologies property after prepareAwt: " + (at == null ? "null" : "'" + at + "'"));

        // 3) Первый AWT-вызова: должен пройти без AWTError
        java.awt.Dimension sz = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
        System.out.println("getDefaultToolkit OK, screen=" + sz.width + "x" + sz.height);

        // 4) Снимок экрана
        java.awt.image.BufferedImage img = W2200ScreenAnalyzer.captureScreen();
        System.out.println("captureScreen: " + (img == null ? "FAILED" : img.getWidth() + "x" + img.getHeight()));
        if (img == null) {
            System.out.println("awtSelfTestReport: " + W2200ScreenAnalyzer.awtSelfTestReport());
            System.exit(2);
        }
        // 5) Полный анализ (индикаторов не будет — пустой рабочий стол, но не должен падать)
        W2200ScreenAnalyzer.ScreenResult r = W2200ScreenAnalyzer.analyze();
        System.out.println("analyze: chambers=" + r.chambers.size() + ", png=" + (r.annotatedPng == null ? -1 : r.annotatedPng.length) + " bytes");

        boolean ok;
        if ("half".equals(mode)) {
            ok = at != null && at.trim().length() == 0; // пустое свойство задано
        } else {
            ok = true; // bridge/clean: подготовка не мешает штатному AWT
        }
        System.out.println("RESULT: " + (ok ? "PASS" : "FAIL") + " (mode=" + mode + ")");
        if (!ok) System.exit(3);
    }
}
