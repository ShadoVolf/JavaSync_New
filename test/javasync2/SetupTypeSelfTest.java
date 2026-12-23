package javasync2;

/**
 * Самопроверка резолва кода набора файлов установки
 * (utyl.getSetupType -> resolveSetupType: machines.Setup_M_Type ?? M_Type).
 *
 * Раздельные Setup-файлы Saunders старого/нового формата: колонка
 * machines.Setup_M_Type задаёт установке отдельный набор, НЕ меняя
 * machines.M_Type (код типа уходит в данные измерений — MeasureSQL/DashBoard_New).
 * Сервер отдаёт резолвнутый код ключом Setup_Type; клиент обязан корректно
 * падать назад на M_Type для старого сервера (ключа нет), NULL-колонки и
 * пустых значений — тогда Setup-файлы ведутся по M_Type как раньше.
 */
public class SetupTypeSelfTest {

    public static void main(String[] args) {
        boolean ok = true;
        // На старом сервере ключа Setup_Type нет: getMachine не кладёт ключ
        ok &= check("старый сервер: нет Setup_Type -> M_Type", "1",
                utyl.resolveSetupType(null, "1"));
        // Колонка NULL: сервер отдаёт резолвнутый M_Type
        ok &= check("Setup_M_Type NULL -> M_Type", "1",
                utyl.resolveSetupType(null, "1"));
        // Пустые варианты значения колонки -> M_Type
        ok &= check("Setup_M_Type пустая строка -> M_Type", "1",
                utyl.resolveSetupType("", "1"));
        ok &= check("Setup_M_Type пробелы -> M_Type", "1",
                utyl.resolveSetupType("   ", "1"));
        ok &= check("Setup_M_Type «null» строкой -> M_Type", "1",
                utyl.resolveSetupType("null", "1"));
        // Колонка задана: отдельный набор (W2200(72739) — Saunders старого типа)
        ok &= check("Setup_M_Type=27 -> 27", "27",
                utyl.resolveSetupType("27", "1"));
        ok &= check("Setup_M_Type с пробелами -> 27", "27",
                utyl.resolveSetupType(" 27 ", "1"));
        // Особый тип «8» (маски KH2200) задаётся колонкой — перекрывает M_Type
        ok &= check("Setup_M_Type=8 -> 8", "8",
                utyl.resolveSetupType("8", "1"));
        // Оба null (маловероятно: машина не найдена) — null без NPE
        ok &= check("оба null -> null", "null",
                String.valueOf(utyl.resolveSetupType(null, null)));
        // getMachineID/getMachineType не тронуты: клиент по-прежнему шлёт
        // M_ID (ID машины) для данных и M_Type для калибровок
        System.out.println(ok ? "SELFTEST OK" : "SELFTEST FAIL");
        System.exit(ok ? 0 : 1);
    }

    private static boolean check(String what, String expected, String got) {
        boolean ok = expected.equals(got);
        System.out.println((ok ? "[OK]   " : "[FAIL] ") + what
                + (ok ? "" : ": ожидалось \"" + expected + "\", получено \"" + got + "\""));
        return ok;
    }
}
