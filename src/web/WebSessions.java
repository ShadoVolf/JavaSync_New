package web;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Сессии web-интерфейса (token -> имя пользователя). Живут до перезапуска
 * (по образцу TCH2200: перезапуск приложения сбрасывает сессии).
 *
 * Проверка логина/пароля выполняется в WebAuth: по таблице пользователей
 * MySQL (как в RocketBot), при недоступности БД — локальные пользователи.
 *
 * @author dima
 */
public class WebSessions {

    /** Имя cookie */
    public static final String COOKIE = "javasync_session";

    /** TTL сессии: 12 часов (как в TCH2200) */
    private static final long TTL_MS = 12L * 3600L * 1000L;

    /** Активные сессии: [token, user, isAdmin, lastAccessMs, mode, role] */
    private static final List<Object[]> SESSIONS = new ArrayList<Object[]>();
    private static final Random RND = new Random();

    private WebSessions() {
    }

    /** Результат входа: token либо причина отказа. */
    public static class LoginResult {

        public final String token;  // null — отказ
        public final String error;  // причина отказа для страницы входа

        LoginResult(String token, String error) {
            this.token = token;
            this.error = error;
        }
    }

    /**
     * Проверяет логин/пароль (WebAuth: таблица «пользователи» MySQL либо
     * локальные пользователи), создаёт сессию.
     */
    public static synchronized LoginResult login(String user, String pass, String ip) {
        WebAuth.AuthResult r = WebAuth.login(user, pass, ip);
        if (!r.ok) {
            return new LoginResult(null, r.error);
        }
        expire();
        String token = Long.toHexString(System.currentTimeMillis()) + Long.toHexString(RND.nextLong());
        SESSIONS.add(new Object[]{token, user == null ? "" : user.trim(),
            Boolean.valueOf(r.admin), Long.valueOf(System.currentTimeMillis()),
            r.mode, r.role == null ? "" : r.role});
        WebServer.STATUS.log("INFO", "Вход пользователя " + user + " ("
                + ("db".equals(r.mode) ? "таблица пользователей MySQL"
                    : ("server".equals(r.mode) ? "через сервер приложений" : "локальные пользователи"))
                + (r.admin ? ", Администратор)" : ")"),
                "User login " + user + " ("
                + ("db".equals(r.mode) ? "MySQL user table"
                    : ("server".equals(r.mode) ? "via application server" : "local users"))
                + (r.admin ? ", Administrator)" : ")"));
        return new LoginResult(token, null);
    }

    /** Имя пользователя по токену сессии (с проверкой TTL), иначе null. */
    public static synchronized String user(String token) {
        if (token == null) {
            return null;
        }
        expire();
        for (Iterator<Object[]> it = SESSIONS.iterator(); it.hasNext();) {
            Object[] s = it.next();
            if (token.equals(s[0])) {
                return String.valueOf(s[1]);
            }
        }
        return null;
    }

    /** Администратор ли пользователь сессии. */
    public static synchronized boolean isAdmin(String token) {
        if (token == null) {
            return false;
        }
        for (Iterator<Object[]> it = SESSIONS.iterator(); it.hasNext();) {
            Object[] s = it.next();
            if (token.equals(s[0])) {
                Object adm = s[2];
                return adm instanceof Boolean ? ((Boolean) adm).booleanValue() : "1".equals(adm);
            }
        }
        return false;
    }

    /**
     * Администратор ли пользователь по ИМЕНИ (для страниц, у которых на
     * руках только username). Смотрим активную сессию этого пользователя
     * (у неё точный флаг входа); сессии нет — локальный логин admin.
     */
    public static synchronized boolean isAdminByUser(String username) {
        if (username == null || username.length() == 0) {
            return false;
        }
        for (Iterator<Object[]> it = SESSIONS.iterator(); it.hasNext();) {
            Object[] s = it.next();
            if (username.equals(s[1])) {
                Object adm = s[2];
                return adm instanceof Boolean ? ((Boolean) adm).booleanValue() : "1".equals(adm);
            }
        }
        return "admin".equalsIgnoreCase(username.trim());
    }

    /** Режим авторизации сессии ("db"/"local") либо "". */
    public static synchronized String mode(String token) {
        Object[] s = session(token);
        return s == null ? "" : String.valueOf(s[4]);
    }

    /** Роль пользователя сессии (для отображения) либо "". */
    public static synchronized String role(String token) {
        Object[] s = session(token);
        return s == null ? "" : String.valueOf(s[5]);
    }

    private static Object[] session(String token) {
        if (token == null) {
            return null;
        }
        expire();
        for (Iterator<Object[]> it = SESSIONS.iterator(); it.hasNext();) {
            Object[] s = it.next();
            if (token.equals(s[0])) {
                return s;
            }
        }
        return null;
    }

    /** Удаляет сессию. */
    public static synchronized void drop(String token) {
        if (token == null) {
            return;
        }
        for (Iterator<Object[]> it = SESSIONS.iterator(); it.hasNext();) {
            if (token.equals(it.next()[0])) {
                it.remove();
            }
        }
    }

    /** Число активных сессий (для статуса). */
    public static synchronized int active() {
        expire();
        return SESSIONS.size();
    }

    private static void expire() {
        long now = System.currentTimeMillis();
        for (Iterator<Object[]> it = SESSIONS.iterator(); it.hasNext();) {
            Object[] s = it.next();
            if (now - ((Long) s[3]).longValue() > TTL_MS) {
                it.remove();
            }
        }
    }
}
