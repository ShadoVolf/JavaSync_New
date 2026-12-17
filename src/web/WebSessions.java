package web;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сессии web-интерфейса (Java 17): token -> пользователь.
 *
 * Пароли хранятся как SHA-256 hex-хеши в коде (по образцу TCH2200:
 * «пароли сравниваются открытым текстом или hex-хешем SHA-256»).
 * Хеши соответствуют логинам admin/admin, operator/operator.
 *
 * @author dima
 */
public final class WebSessions {

    public static final String COOKIE = "javasync_session";
    public static final long TTL_MS = 12L * 3600L * 1000L; // 12 часов, как в TCH2200

    /** Пользователь web-интерфейса. */
    public record User(String name, String role, boolean admin, String passwordSha256) {
    }

    // admin/admin, operator/operator — SHA-256 hex
    private static final List<User> USERS = List.of(
            new User("admin", "Администратор", true, sha("admin")),
            new User("operator", "Оператор ПСИ", false, sha("operator")));

    /** Активная сессия. */
    private record Session(User user, long createdMs, long lastMs) {
    }

    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final SecureRandom RND = new SecureRandom();

    private WebSessions() {
    }

    static String sha(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Проверяет логин/пароль, создаёт сессию; возвращает token либо null. */
    public static synchronized String login(String user, String pass) {
        if (user == null || pass == null) {
            return null;
        }
        for (User u : USERS) {
            if (u.name().equals(user) && (u.passwordSha256().equals(sha(pass)))) {
                String token = Long.toHexString(System.currentTimeMillis())
                        + Long.toHexString(RND.nextLong());
                SESSIONS.put(token, new Session(u, System.currentTimeMillis(), System.currentTimeMillis()));
                return token;
            }
        }
        return null;
    }

    /** Пользователь сессии либо null. */
    public static synchronized User user(String token) {
        if (token == null) {
            return null;
        }
        var s = SESSIONS.get(token);
        if (s == null) {
            return null;
        }
        if (System.currentTimeMillis() - s.lastMs() > TTL_MS) {
            SESSIONS.remove(token);
            return null;
        }
        SESSIONS.put(token, new Session(s.user(), s.createdMs(), System.currentTimeMillis()));
        return s.user();
    }

    public static synchronized void drop(String token) {
        if (token != null) {
            SESSIONS.remove(token);
        }
    }

    public static synchronized int active() {
        return SESSIONS.size();
    }
}
