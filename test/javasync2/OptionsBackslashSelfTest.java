package javasync2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;

/**
 * Самопроверка компенсации съедания «\» при сохранении настроек
 * (utyl.UpdateOptions -> doubleBackslashesInValues).
 *
 * Сервер подставляет значения настроек в MySQL строковым литералом, где
 * «\x» читается как «x»: «.+\.mdb» ложилось в БД как «.+.mdb», «C:\Dir» —
 * как «C:Dir». Клиент удваивает «\» в полях Value перед отправкой; после
 * «съедания» одного уровня сервером в БД сохраняется исходное значение.
 * Тест моделирует семантику литералов MySQL (\\→\, \x→x, \'→') и
 * проверяет полный цикл: исходное -> удвоенное -> «съеденное» == исходное.
 */
public class OptionsBackslashSelfTest {

    public static void main(String[] args) {
        boolean ok = true;

        // 1. Типичные значения настроек: полный цикл удвоение -> съедание
        ok &= roundTrip(".+\\.mdb");           // фильтр файлов (регулярка)
        ok &= roundTrip("C:\\ProgramData\\Saunders"); // путь Windows
        ok &= roundTrip("C:\\Dir\\");          // значение на конце с «\»
        ok &= roundTrip("W2200_76648");        // без «\» — не меняется
        ok &= roundTrip(".+\\\\.mdb");         // реально набранные «\\» сохраняются как «\\»

        // 2. Удвоение меняет только Value, Parametr и не-строки не трогаются
        ArrayList data = new ArrayList();
        HashMap row = new HashMap();
        row.put("Parametr", "SetupFiltr");
        row.put("Value", ".+\\.mdb");
        data.add(row);
        HashMap extra = new HashMap();
        extra.put("Parametr", "Tmp");
        extra.put("Value", Integer.valueOf(42));
        data.add(extra);
        data.add("not-a-map");
        ArrayList fixed = utyl.doubleBackslashesInValues(data);
        HashMap r0 = (HashMap) fixed.get(0);
        ok &= check("Value удвоен", ".+\\\\.mdb", String.valueOf(r0.get("Value")));
        ok &= check("Parametr не тронут", "SetupFiltr", String.valueOf(r0.get("Parametr")));
        HashMap r1 = (HashMap) fixed.get(1);
        ok &= check("не-строка Value не тронута", "42", String.valueOf(r1.get("Value")));
        ok &= check("не-HashMap строка проходит как есть", "not-a-map",
                String.valueOf(fixed.get(2)));
        ok &= check("null на входе -> null", "null", String.valueOf(utyl.doubleBackslashesInValues(null)));

        System.out.println(ok ? "SELFTEST OK" : "SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }

    /** Полный цикл: исходное -> удвоенное -> «съедание» сервером == исходное. */
    private static boolean roundTrip(String original) {
        ArrayList data = new ArrayList();
        HashMap row = new HashMap();
        row.put("Parametr", "Test");
        row.put("Value", original);
        data.add(row);
        ArrayList fixed = utyl.doubleBackslashesInValues(data);
        String sent = String.valueOf(((HashMap) fixed.get(0)).get("Value"));
        String stored = mysqlLiteralEat(sent); // что «съест» сервер/MySQL
        boolean ok = stored.equals(original);
        System.out.println((ok ? "[OK]   " : "[FAIL] ")
                + "исходное \"" + original + "\" -> отправлено \"" + sent
                + "\" -> в БД \"" + stored + "\"");
        return ok;
    }

    /**
     * Модель записи строкового литерала MySQL без экранирования:
     * «\\» -> «\», «\'» -> «'», «\x» -> «x» (один уровень съедания).
     */
    private static String mysqlLiteralEat(String v) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) {
                sb.append(v.charAt(i + 1));
                i++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean check(String what, String expected, String got) {
        boolean ok = expected.equals(got);
        System.out.println((ok ? "[OK]   " : "[FAIL] ") + what
                + (ok ? "" : ": ожидалось \"" + expected + "\", получено \"" + got + "\""));
        return ok;
    }
}
