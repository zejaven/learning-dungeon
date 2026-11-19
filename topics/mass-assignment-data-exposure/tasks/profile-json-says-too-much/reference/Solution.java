import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Leaves a getter out of the JSON, like Jackson's @JsonIgnore. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@interface JsonIgnore {
}

/**
 * A small JSON writer that behaves like Jackson's default: a bean is written
 * through its public getters (getX / isX), a record through its components,
 * nested objects and lists recursively. Keys are sorted by name.
 * Framework code: use it, do not change it.
 */
final class Json {
    private Json() {
    }

    static String write(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String s) {
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof Collection<?> items) {
            List<String> parts = new ArrayList<>();
            for (Object item : items) {
                parts.add(write(item));
            }
            return "[" + String.join(",", parts) + "]";
        }
        Map<String, Object> props = new TreeMap<>();
        try {
            if (value.getClass().isRecord()) {
                for (RecordComponent rc : value.getClass().getRecordComponents()) {
                    Method m = rc.getAccessor();
                    m.setAccessible(true);
                    props.put(rc.getName(), m.invoke(value));
                }
            } else {
                for (Method m : value.getClass().getMethods()) {
                    String name = propertyName(m);
                    if (name != null && !m.isAnnotationPresent(JsonIgnore.class)) {
                        props.put(name, m.invoke(value));
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        List<String> parts = new ArrayList<>();
        props.forEach((k, v) -> parts.add(write(k) + ":" + write(v)));
        return "{" + String.join(",", parts) + "}";
    }

    private static String propertyName(Method m) {
        if (m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())
                || m.getDeclaringClass() == Object.class) {
            return null;
        }
        String n = m.getName();
        if (n.startsWith("get") && n.length() > 3) {
            return decapitalize(n.substring(3));
        }
        if (n.startsWith("is") && n.length() > 2 && m.getReturnType() == boolean.class) {
            return decapitalize(n.substring(2));
        }
        return null;
    }

    private static String decapitalize(String s) {
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
}

/** The user entity, as stored. */
class User {
    private final long id;
    private final String displayName;
    private final String email;
    private final boolean emailVerified;
    private final long creditLimit;
    private final String passwordHash;
    private final String mfaSecret;      // TOTP seed, added with two-factor login
    private final int riskScore;         // internal fraud score
    private final User referredBy;       // who invited this user, may be null

    User(long id, String displayName, String email, boolean emailVerified, long creditLimit,
         String passwordHash, String mfaSecret, int riskScore, User referredBy) {
        this.id = id;
        this.displayName = displayName;
        this.email = email;
        this.emailVerified = emailVerified;
        this.creditLimit = creditLimit;
        this.passwordHash = passwordHash;
        this.mfaSecret = mfaSecret;
        this.riskScore = riskScore;
        this.referredBy = referredBy;
    }

    public long getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getEmail() {
        return email;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public long getCreditLimit() {
        return creditLimit;
    }

    @JsonIgnore
    public String getPasswordHash() {
        return passwordHash;
    }

    public String getMfaSecret() {
        return mfaSecret;
    }

    public int getRiskScore() {
        return riskScore;
    }

    public User getReferredBy() {
        return referredBy;
    }
}

/** In-memory stand-in for the user table. */
class UserRepository {
    private final Map<Long, User> rows = new LinkedHashMap<>();

    void save(User u) {
        rows.put(u.getId(), u);
    }

    User find(long id) {
        return rows.get(id);
    }

    List<User> findAll() {
        return new ArrayList<>(rows.values());
    }
}

/**
 * What the own profile page shows: an allowlist. A field added to User later
 * stays on the server until someone adds it here on purpose.
 */
record ProfileResponse(long id, String displayName, String email, boolean emailVerified,
                       long creditLimit, String referredBy) {
    static ProfileResponse from(User u) {
        User ref = u.getReferredBy();
        return new ProfileResponse(u.getId(), u.getDisplayName(), u.getEmail(), u.isEmailVerified(),
                u.getCreditLimit(), ref == null ? null : ref.getDisplayName());
    }
}

/** One entry of the dropdown: another user's id and name, nothing more. */
record UserOption(long id, String displayName) {
    static UserOption from(User u) {
        return new UserOption(u.getId(), u.getDisplayName());
    }
}

/** The JSON endpoints. Each method returns the response body. */
class UserController {
    private final UserRepository users;

    UserController(UserRepository users) {
        this.users = users;
    }

    /** GET /users/me: the signed-in user's own profile page. */
    String me(long userId) {
        return Json.write(ProfileResponse.from(users.find(userId)));
    }

    /** GET /users/search?prefix=..: feeds the "assign to" dropdown. */
    String search(String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<Object> found = new ArrayList<>();
        for (User u : users.findAll()) {
            if (u.getDisplayName().toLowerCase(Locale.ROOT).startsWith(p)) {
                found.add(UserOption.from(u));
            }
        }
        return Json.write(found);
    }
}
