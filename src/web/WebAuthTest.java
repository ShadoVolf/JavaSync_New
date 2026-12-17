package web;

import java.util.ArrayList;
import java.util.List;

/**
 * Юнит-тест внутренних механизмов WebAuth (без MySQL-сервера):
 * - проверка пароля (открытый текст / MD5 / SHA-1 / SHA-256 hex, пустой);
 * - подбор колонок таблицы пользователей;
 * - лимит попыток входа (8 в минуту с одного IP);
 * - загрузка JDBC-драйвера из lib/MySQL (URLClassLoader).
 * Запуск: cd <каталог_с_lib/MySQL> && java -cp ... web.WebAuthTest
 */
public class WebAuthTest {

    static int failed = 0;

    public static void main(String[] args) throws Exception {
        // --- пароли ---
        check(WebAuth.verifyPassword("secret", "secret"), "plaintext ok");
        check(!WebAuth.verifyPassword("secret", "wrong"), "plaintext wrong");
        check(!WebAuth.verifyPassword("", "secret"), "empty stored denied");
        check(!WebAuth.verifyPassword(null, "secret"), "null stored denied");
        check(WebAuth.verifyPassword("5ebe2294ecd0e0f08eab7690d2a6ee69", "secret"), "md5 hex ok");
        check(WebAuth.verifyPassword("e5e9fa1ba31ecd1ae84f75caaa474f3a663f05f4", "secret"), "sha1 hex ok");
        check(WebAuth.verifyPassword("2bb80d537b1da3e38bd30361aa855686bde0eacd7162fef6a25fe97bf527a25b", "secret"), "sha256 hex ok");
        check(!WebAuth.verifyPassword("2bb80d537b1da3e38bd30361aa855686bde0eacd7162fef6a25fe97bf527a25b", "wrong"), "sha256 hex wrong");
        check(WebAuth.verifyPassword("5EBE2294ECD0E0F08EAB7690D2A6EE69", "secret"), "md5 hex uppercase ok");
        check(!WebAuth.verifyPassword("abc", "secret"), "non-hex short denied");

        // --- нормализация логинов вида «Прокофьев Д.В.» ---
        check("Прокофьев Д.В.".equals(WebAuth.normalizeLogin("  Прокофьев  Д.В.  ")),
                "normalizeLogin trims and collapses spaces");
        check("Прокофьев Д.В.".equals(WebAuth.normalizeLogin("Прокофьев\u00A0Д.В.")),
                "normalizeLogin replaces NBSP with space");
        check("".equals(WebAuth.normalizeLogin("   \t\n ")), "normalizeLogin spaces only -> empty");
        check(WebAuth.loginKey("Прокофьев Д.В.").equals(WebAuth.loginKey("Прокофьев  Д. В.")),
                "loginKey ignores space differences (Д.В. vs Д. В.)");
        check(WebAuth.loginKey("ПРОКОФЬЕВ д.в.").equals(WebAuth.loginKey("Прокофьев Д.В.")),
                "loginKey case-insensitive");
        check(WebAuth.loginKey("Прокофьев\u00A0Д.В.").equals(WebAuth.loginKey("Прокофьев Д.В.")),
                "loginKey ignores NBSP");

        // --- подбор колонок (как в RocketBot: синонимы без учёта регистра) ---
        List cols = new ArrayList();
        cols.add("id");
        cols.add("login");
        cols.add("password");
        cols.add("Role");
        check("login".equals(WebAuth.pickColumn(cols, WebAuth.LOGIN_CANDIDATES)), "login column picked");
        check("password".equals(WebAuth.pickColumn(cols, WebAuth.PASSWORD_CANDIDATES)), "password column picked");
        check("Role".equals(WebAuth.pickColumn(cols, WebAuth.ROLE_CANDIDATES)), "Role column picked (case)");
        List cyr = new ArrayList();
        cyr.add("логин");
        cyr.add("пароль");
        check("логин".equals(WebAuth.pickColumn(cyr, WebAuth.LOGIN_CANDIDATES)), "cyrillic login column");
        check("пароль".equals(WebAuth.pickColumn(cyr, WebAuth.PASSWORD_CANDIDATES)), "cyrillic password column");
        List none = new ArrayList();
        none.add("id");
        none.add("name");
        check(WebAuth.pickColumn(none, WebAuth.PASSWORD_CANDIDATES) == null, "no password column -> null");

        // --- лимит попыток: 8 в минуту с одного IP ---
        for (int i = 1; i <= 8; i++) {
            check(WebAuth.loginAllowed("10.0.0.1"), "attempt " + i + " allowed");
        }
        check(!WebAuth.loginAllowed("10.0.0.1"), "attempt 9 blocked");
        check(WebAuth.loginAllowed("10.0.0.2"), "another ip not affected");

        // --- вход в целом: локальный режим без БД ---
        WebAuth.AuthResult okAdmin = WebAuth.login("admin", "admin", "10.1.1.1");
        check(okAdmin.ok && okAdmin.admin && "local".equals(okAdmin.mode), "local admin login");
        WebAuth.AuthResult okOp = WebAuth.login("operator", "operator", "10.1.1.2");
        check(okOp.ok && !okOp.admin, "local operator login");
        WebAuth.AuthResult bad = WebAuth.login("admin", "nope", "10.1.1.3");
        check(!bad.ok && bad.error != null, "local bad password denied");

        // --- драйвер из lib/MySQL (запуск из каталога репозитория) ---
        Object drv = WebAuth.mysqlDriver();
        if (drv != null) {
            System.out.println("[OK] mysql driver loaded via " + drv.getClass().getName());
        } else {
            System.out.println("[INFO] mysql driver not found (lib/MySQL нет в classpath/каталоге) — фолбэк на локальных");
        }

        // --- подключение к недоступной БД: не должно падать, должен быть фолбэк ---
        javasync2.OptionsSync.setConfig(new java.util.LinkedHashMap());
        // БД не настроена -> локальный режим без сетевых вызовов
        check(!WebAuth.dbConfigured(), "db not configured when no keys");
        check("Локальные пользователи".equals(WebAuth.modeTitle()), "mode title local");

        System.out.println(failed == 0 ? "WEBAUTH TESTS PASSED" : ("WEBAUTH TESTS FAILED: " + failed));
        System.exit(failed == 0 ? 0 : 1);
    }

    static void check(boolean cond, String name) {
        System.out.println((cond ? "[OK] " : "[FAIL] ") + name);
        if (!cond) {
            failed++;
        }
    }
}
