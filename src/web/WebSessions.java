package web;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Сессии web-интерфейса (token -> имя пользователя). Живут до перезапуска
 * (по образцу TCH2200: перезапуск приложения сбрасывает сессии).
 *
 * @author dima
 */
public class WebSessions {

    /** Имя cookie */
    public static final String COOKIE = "javasync_session";

    /** TTL сессии: 12 часов (как в TCH2200) */
    private static final long TTL_MS = 12L * 3600L * 1000L;

    /** Локальные пользователи web-интерфейса (пароли в открытом виде, как в TCH2200) */
    private static final List<String[]> USERS = new ArrayList<String[]>() {
        {
            add(new String[]{"admin", "admin", "1"});      // логин, пароль, is_admin
            add(new String[]{"operator", "operator", "0"});
        }
    };

    /** Активные сессии: [token, user, isAdmin, lastAccessMs] */
    private static final List<Object[]> SESSIONS = new ArrayList<Object[]>();
    private static final Random RND = new Random();

    private WebSessions() {
    }

    /**
     * Проверяет логин/пароль, создаёт сессию.
     * @return token либо null
     */
    public static synchronized String login(String user, String pass) {
        if (user == null || pass == null) {
            return null;
        }
        for (Iterator<String[]> it = USERS.iterator(); it.hasNext();) {
            String[] u = it.next();
            if (u[0].equals(user) && u[1].equals(pass)) {
                expire();
                String token = Long.toHexString(System.currentTimeMillis()) + Long.toHexString(RND.nextLong());
                SESSIONS.add(new Object[]{token, u[0], u[2], Long.valueOf(System.currentTimeMillis())});
                return token;
            }
        }
        return null;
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
                return "1".equals(s[2]);
            }
        }
        return false;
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
