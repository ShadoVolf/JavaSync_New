package web;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javasync2.utyl;

/**
 * Самопроверка страницы «Файлы набора» (web.WebSetupFiles) и путей
 * сохранения файлов набора с ПОД-ПАПКАМИ (utyl.setupSavePath).
 *
 * Случай из практики — набор Setup_M_Type=27 (W2200(72739)): строки набора
 * могут лежать в под-папках (Path «Sub»/«Sub1\Sub2»), быть вставлены в БД
 * вручную с «/» вместо «\» или без Path вовсе; автоскачивание берёт только
 * Status='3' и код FileType маски, а принудительная запись с веб-страницы
 * пишет выбранные/все строки напрямую — путь должен строиться правильно
 * в любом случае.
 */
public class WebSetupFilesSelfTest {

    public static void main(String[] args) throws Exception {
        boolean ok = true;

        // --- selectedIds: чекбоксы f_<ID> из формы POST ---
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("f_12", "on");
        form.put("f_2", "on");
        form.put("f_1", "on");
        form.put("other", "value");
        List<String> ids = WebSetupFiles.selectedIds(form);
        ok &= check("выбранные ID в числовом порядке", "[1, 2, 12]", ids.toString());
        ok &= check("форма без выбора — пустой список", "0",
                String.valueOf(WebSetupFiles.selectedIds(new LinkedHashMap<String, String>()).size()));
        ok &= check("null-форма — пустой список", "0",
                String.valueOf(WebSetupFiles.selectedIds(null).size()));

        // --- setupSavePath: под-папки в Path строки набора ---
        File root = File.createTempFile("setupfiles-page-test", "");
        root.delete();
        root.mkdirs();
        root.deleteOnExit();
        String rootPath = root.getAbsolutePath();

        ok &= check("под-папка Path=Sub", path(rootPath, "Sub", "a.qcc"),
                utyl.setupSavePath(row("a.qcc", "Sub"), rootPath));
        ok &= check("вложенные под-папки Sub1\\Sub2", path(rootPath, "Sub1" + File.separator + "Sub2", "b.ini"),
                utyl.setupSavePath(row("b.ini", "Sub1\\Sub2"), rootPath));        ok &= check("«/» в Path приводится к разделителю ОС", path(rootPath, "Sub1" + File.separator + "Sub2", "c.mct"),
                utyl.setupSavePath(row("c.mct", "Sub1/Sub2"), rootPath));
        ok &= check("Path=«...» — файл в корне набора", path(rootPath, null, "d.qcc"),
                utyl.setupSavePath(row("d.qcc", "..."), rootPath));
        ok &= check("Path NULL — файл в корне набора", path(rootPath, null, "e.qcc"),
                utyl.setupSavePath(row("e.qcc", null), rootPath));
        ok &= check("Path пустой — файл в корне набора", path(rootPath, null, "f.qcc"),
                utyl.setupSavePath(row("f.qcc", ""), rootPath));
        ok &= check("корень с завершающим разделителем — без задвоения",
                path(rootPath, "Sub", "g.qcc"),
                utyl.setupSavePath(row("g.qcc", "Sub"), rootPath + File.separator));

        // каталоги под-папок действительно создаются (mkdirs), как это
        // делает saveToDisk при записи файла набора
        File nested = new File(utyl.setupSavePath(row("h.qcc", "SubA/SubB"), rootPath));
        ok &= check("mkdirs создал вложенные каталоги", "true",
                String.valueOf(nested.getParentFile().mkdirs() || nested.getParentFile().isDirectory()));

        System.out.println(ok ? "SELFTEST OK" : "SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }

    private static HashMap row(String fileName, String rowPath) {
        HashMap m = new HashMap();
        m.put("FileName", fileName);
        m.put("Path", rowPath);
        return m;
    }

    /** Ожидаемый путь: root[/sub]/name — через File, без ручных разделителей. */
    private static String path(String root, String sub, String name) {
        File f = new File(root);
        if (sub != null) {
            f = new File(f, sub);
        }
        return new File(f, name).getAbsolutePath();
    }

    private static boolean check(String what, String expected, String got) {
        boolean ok = expected.equals(got);
        System.out.println((ok ? "[OK]   " : "[FAIL] ") + what
                + (ok ? "" : ": ожидалось \"" + expected + "\", получено \"" + got + "\""));
        return ok;
    }
}
