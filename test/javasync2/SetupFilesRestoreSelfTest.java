package javasync2;

import java.util.HashMap;
import java.util.Vector;

/**
 * Самопроверка восстановления набора файлов установки на ПК
 * (syncSetupFiles.Restore_Setup -> missingServerFiles) и обновления кэша
 * машины (utyl.getMachine -> machineCacheNeedsRefresh).
 *
 * Случай из практики — набор Setup_M_Type=27 (W2200(72739), Saunders
 * старого типа): первый цикл нового набора выгружал ВСЕ локальные файлы в
 * staging и удалял их локально (в основной таблице под кодом 27 файлов ещё
 * нет — все отмечались New). Дальше скачивание набора сервера выполнялось
 * только при наличии локальных файлов — установка оставалась ПУСТОЙ
 * навсегда. Проверяем обратное: пустой локальный набор получает ВСЕ файлы
 * набора сервера, совпавшие (FileName+Path+MD5) не перекачиваются, битые
 * строки набора (NULL MD5) не роняют цикл.
 */
public class SetupFilesRestoreSelfTest {

    public static void main(String[] args) {
        boolean ok = true;

        // --- missingServerFiles: восстановление пустого ПК ---
        Vector server = new Vector();
        server.add(file("a.qcc", "C:\\Setup", "md5-a"));
        server.add(file("b.qcc", "C:\\Setup", "md5-b"));
        // ПК ПУСТ (файлы выгружены и удалены первым циклом): недостают ВСЕ
        ok &= check("пустой ПК: недостают все файлы набора", "2",
                String.valueOf(syncSetupFiles.missingServerFiles(server, new Vector()).size()));

        // Совпавший файл (FileName+Path+MD5) не перекачивается
        Vector local1 = new Vector();
        local1.add(local("a.qcc", "C:\\Setup", "md5-a"));
        Vector miss1 = syncSetupFiles.missingServerFiles(server, local1);
        ok &= check("совпавший файл не скачивается", "1", String.valueOf(miss1.size()));
        ok &= check("скачивается именно b.qcc", "b.qcc",
                ((HashMap) miss1.get(0)).get("FileName").toString());

        // Тот же файл, ДРУГОЙ MD5 (на сервере обновлённая версия) — скачать
        Vector local2 = new Vector();
        local2.add(local("a.qcc", "C:\\Setup", "md5-OLD"));
        ok &= check("изменившийся файл скачивается", "2",
                String.valueOf(syncSetupFiles.missingServerFiles(server, local2).size()));

        // Тот же MD5, но ДРУГОЙ путь — это другой файл, скачать
        Vector local3 = new Vector();
        local3.add(local("a.qcc", "C:\\Other", "md5-a"));
        ok &= check("файл в другом пути скачивается", "2",
                String.valueOf(syncSetupFiles.missingServerFiles(server, local3).size()));

        // Битая строка набора (NULL MD5 в основной таблице): раньше NULL
        // ронял цикл NPE — теперь строка пропускается без падения
        Vector serverBad = new Vector();
        HashMap bad = file("c.qcc", "C:\\Setup", null);
        serverBad.add(bad);
        serverBad.add(file("a.qcc", "C:\\Setup", "md5-a"));
        ok &= check("строка без MD5 пропускается", "1",
                String.valueOf(syncSetupFiles.missingServerFiles(serverBad, new Vector()).size()));

        // Пустые наборы — без NPE и без скачивания
        ok &= check("пустой набор сервера: скачивать нечего", "0",
                String.valueOf(syncSetupFiles.missingServerFiles(new Vector(), new Vector()).size()));

        // --- machineCacheNeedsRefresh: кэш машины (Setup_Type) ---
        ok &= check("кэш null -> обновить", "true",
                String.valueOf(utyl.machineCacheNeedsRefresh(null)));
        HashMap oldServer = new HashMap();
        oldServer.put("Type", "1");
        ok &= check("кэш со старого сервера (без Setup_Type) -> обновить", "true",
                String.valueOf(utyl.machineCacheNeedsRefresh(oldServer)));
        HashMap nullKey = new HashMap();
        nullKey.put("Type", "1");
        nullKey.put("Setup_Type", null);
        ok &= check("Setup_Type null -> обновить", "true",
                String.valueOf(utyl.machineCacheNeedsRefresh(nullKey)));
        HashMap emptyKey = new HashMap();
        emptyKey.put("Type", "1");
        emptyKey.put("Setup_Type", "   ");
        ok &= check("Setup_Type пробелы -> обновить", "true",
                String.valueOf(utyl.machineCacheNeedsRefresh(emptyKey)));
        HashMap nullString = new HashMap();
        nullString.put("Type", "1");
        nullString.put("Setup_Type", "null");
        ok &= check("Setup_Type «null» строкой -> обновить", "true",
                String.valueOf(utyl.machineCacheNeedsRefresh(nullString)));
        HashMap fresh = new HashMap();
        fresh.put("Type", "1");
        fresh.put("Setup_Type", "27");
        ok &= check("Setup_Type=27 (новый сервер) -> кэш актуален", "false",
                String.valueOf(utyl.machineCacheNeedsRefresh(fresh)));

        // --- scanLocalFiles: скан локального набора НЕ отменяет раздел ---
        // Реальный случай установки 72739 (Setup_M_Type=27): каталога
        // SetupFileDirectory на ПК НЕТ — «Error path not found». Раньше
        // исключение уходило в общий catch раздела настроек и ОТМЕНЯЛО
        // Restore_Setup: файлы, перенесённые командой в основную таблицу,
        // оставались в БД и никогда не попадали на диск («в основной
        // таблице есть, на диск не пишутся»). Теперь скан возвращает
        // ПУСТЫЙ набор — цикл доходит до восстановления набора с сервера
        LocalFileSearch finder = new LocalFileSearch();
        Vector missingDir = syncSetupFiles.scanLocalFiles(finder,
                "C:\\NoSuchSetupDir_72739", ".+\\.qcc", "47");
        ok &= check("скан отсутствующего каталога: пустой набор без исключения", "true",
                String.valueOf(missingDir != null && missingDir.size() == 0));
        // Пустой локальный набор → весь набор сервера недостаёт (так файлы
        // из основной таблицы попадают на диск даже без каталога: каталог
        // создаёт само сохранение, saveToDisk -> createPath -> mkdirs)
        ok &= check("скан без каталога: скачивается весь набор сервера", "2",
                String.valueOf(syncSetupFiles.missingServerFiles(server, missingDir).size()));
        // Существующий каталог с файлом под маской — скан возвращает файл,
        // путь верхнего уровня «...» (относительный, как в основной таблице)
        java.io.File scanDir = null;
        boolean scanFileReady = false;
        try {
            scanDir = java.io.File.createTempFile("setupscan-dir", "");
            scanDir.delete();
            scanDir.mkdirs();
            scanDir.deleteOnExit();
            java.io.File scanFile = new java.io.File(scanDir, "a.qcc");
            java.io.FileOutputStream scanOut = new java.io.FileOutputStream(scanFile);
            scanOut.write(1);
            scanOut.close();
            scanFile.deleteOnExit();
            scanFileReady = true;
        } catch (java.io.IOException ioEx) {
            System.out.println("[WARN] тестовый каталог не создан: " + ioEx);
        }
        if (scanFileReady) {
            //как в цикле Sync(): RootPath задаётся перед сканом — путь
            //верхнего уровня в наборе относительный («...»)
            finder.RootPath = scanDir.getAbsolutePath();
            Vector foundDir = syncSetupFiles.scanLocalFiles(finder,
                    scanDir.getAbsolutePath(), ".+\\.qcc", "47");
            ok &= check("скан существующего каталога: файл найден", "true",
                    String.valueOf(foundDir != null && foundDir.size() == 1));
            ok &= check("скан: путь верхнего уровня «...»", "...",
                    ((HashMap) foundDir.get(0)).get("Path").toString());
        }

        // --- eqStr ---
        ok &= check("eqStr null-safe", "false",
                String.valueOf(syncSetupFiles.eqStr(null, "x")));
        ok &= check("eqStr равные", "true",
                String.valueOf(syncSetupFiles.eqStr("a", "a")));

        System.out.println(ok ? "SELFTEST OK" : "SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }

    private static HashMap file(String name, String path, String md5) {
        HashMap m = new HashMap();
        m.put("FileName", name);
        m.put("Path", path);
        m.put("MD5", md5);
        m.put("ID", "1");
        return m;
    }

    private static HashMap local(String name, String path, String md5) {
        HashMap m = new HashMap();
        m.put("File", name);
        m.put("Path", path);
        m.put("MD5", md5);
        return m;
    }

    private static boolean check(String what, String expected, String got) {
        boolean ok = expected.equals(got);
        System.out.println((ok ? "[OK]   " : "[FAIL] ") + what
                + (ok ? "" : ": ожидалось \"" + expected + "\", получено \"" + got + "\""));
        return ok;
    }
}
