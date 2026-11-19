import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

// ---------------------------------------------------------------------------
// Framework code: JsonBinder stands in for Jackson reading a @RequestBody,
// Beans.copyNonNull for BeanUtils.copyProperties, Json for Jackson writing
// the response. Use them, do not change them.
// ---------------------------------------------------------------------------

/** Leaves a getter out of the JSON, like Jackson's @JsonIgnore. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@interface JsonIgnore {
}

/** A body that cannot be read into the requested type; the controller answers 400. */
class BindException extends RuntimeException {
    BindException(String message) {
        super(message);
    }
}

/**
 * Reads a parsed JSON body into an object, like Jackson: a record through its
 * canonical constructor, a bean through its no-arg constructor and setters.
 * failOnUnknown plays the role of FAIL_ON_UNKNOWN_PROPERTIES: what to do with a
 * key the target type has no property for.
 */
final class JsonBinder {
    private final boolean failOnUnknown;

    JsonBinder(boolean failOnUnknown) {
        this.failOnUnknown = failOnUnknown;
    }

    <T> T read(Map<String, Object> body, Class<T> type) {
        try {
            if (type.isRecord()) {
                RecordComponent[] rcs = type.getRecordComponents();
                List<String> names = new ArrayList<>();
                Class<?>[] types = new Class<?>[rcs.length];
                for (int i = 0; i < rcs.length; i++) {
                    names.add(rcs[i].getName());
                    types[i] = rcs[i].getType();
                }
                for (String key : new TreeMap<>(body).keySet()) {
                    if (!names.contains(key)) {
                        unknown(key, type);
                    }
                }
                Object[] args = new Object[rcs.length];
                for (int i = 0; i < rcs.length; i++) {
                    args[i] = convert(body.get(names.get(i)), types[i]);
                }
                Constructor<T> c = type.getDeclaredConstructor(types);
                c.setAccessible(true);
                return c.newInstance(args);
            }
            Constructor<T> c = type.getDeclaredConstructor();
            c.setAccessible(true);
            T target = c.newInstance();
            for (Map.Entry<String, Object> e : new TreeMap<>(body).entrySet()) {
                Method setter = Beans.setter(type, e.getKey());
                if (setter == null) {
                    unknown(e.getKey(), type);
                } else {
                    setter.invoke(target, convert(e.getValue(), setter.getParameterTypes()[0]));
                }
            }
            return target;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void unknown(String key, Class<?> type) {
        if (failOnUnknown) {
            throw new BindException("Unrecognized field \"" + key + "\" for " + type.getSimpleName());
        }
    }

    private static Object convert(Object value, Class<?> type) {
        if (value == null) {
            if (type == boolean.class) return false;
            if (type == long.class) return 0L;
            if (type == int.class) return 0;
            return null;
        }
        if ((type == long.class || type == Long.class) && value instanceof Number n) return n.longValue();
        if ((type == int.class || type == Integer.class) && value instanceof Number n) return n.intValue();
        if ((type == boolean.class || type == Boolean.class) && value instanceof Boolean) return value;
        if (type == String.class && value instanceof String) return value;
        throw new BindException("Cannot read " + value + " as " + type.getSimpleName());
    }
}

/** Copies every non-null same-named property, like BeanUtils.copyProperties. */
final class Beans {
    private Beans() {
    }

    static void copyNonNull(Object source, Object target) {
        Map<String, Object> props = new TreeMap<>(Json.properties(source));
        try {
            for (Map.Entry<String, Object> e : props.entrySet()) {
                Method setter = setter(target.getClass(), e.getKey());
                if (setter != null && e.getValue() != null) {
                    setter.invoke(target, e.getValue());
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Method setter(Class<?> type, String property) {
        String name = "set" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1) {
                return m;
            }
        }
        return null;
    }
}

/** Writes JSON like Jackson's default: bean getters or record components, keys sorted. */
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
        List<String> parts = new ArrayList<>();
        new TreeMap<>(properties(value)).forEach((k, v) -> parts.add(write(k) + ":" + write(v)));
        return "{" + String.join(",", parts) + "}";
    }

    /** The visible properties of a bean (getX / isX without @JsonIgnore) or a record. */
    static Map<String, Object> properties(Object value) {
        Map<String, Object> props = new HashMap<>();
        try {
            if (value.getClass().isRecord()) {
                for (RecordComponent rc : value.getClass().getRecordComponents()) {
                    Method m = rc.getAccessor();
                    m.setAccessible(true);
                    props.put(rc.getName(), m.invoke(value));
                }
                return props;
            }
            for (Method m : value.getClass().getMethods()) {
                if (m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())
                        || m.getDeclaringClass() == Object.class || m.isAnnotationPresent(JsonIgnore.class)) {
                    continue;
                }
                String n = m.getName();
                String prop = null;
                if (n.startsWith("get") && n.length() > 3) {
                    prop = n.substring(3);
                } else if (n.startsWith("is") && n.length() > 2
                        && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
                    prop = n.substring(2);
                }
                if (prop != null) {
                    props.put(Character.toLowerCase(prop.charAt(0)) + prop.substring(1), m.invoke(value));
                }
            }
            return props;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}

/** An HTTP response: status code and body. */
record Response(int status, String body) {
}

// ---------------------------------------------------------------------------
// Application code.
// ---------------------------------------------------------------------------

/** The customer entity, mapped JPA-style: no-arg constructor, a getter and setter per column. */
class Customer {
    private Long id;
    private String displayName;
    private String email;
    private Boolean emailVerified;   // set by the mail confirmation link
    private Long creditLimit;        // set by the risk team
    private String status;           // ACTIVE or BLOCKED, set by support
    private String passwordHash;
    private String mfaSecret;        // TOTP seed, added with two-factor login

    public Customer() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Boolean isEmailVerified() {
        return emailVerified;
    }

    public void setEmailVerified(Boolean emailVerified) {
        this.emailVerified = emailVerified;
    }

    public Long getCreditLimit() {
        return creditLimit;
    }

    public void setCreditLimit(Long creditLimit) {
        this.creditLimit = creditLimit;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    @JsonIgnore
    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getMfaSecret() {
        return mfaSecret;
    }

    public void setMfaSecret(String mfaSecret) {
        this.mfaSecret = mfaSecret;
    }
}

/** In-memory stand-in for the customer table, keyed by id. */
class CustomerRepository {
    private final Map<Long, Customer> rows = new HashMap<>();

    void save(Customer c) {
        rows.put(c.getId(), c);
    }

    Customer find(long id) {
        return rows.get(id);
    }
}

/** What a customer may change about themselves: an allowlist written as a type. */
record UpdateProfileRequest(String displayName, String email) {
}

/** What a support agent may change: a different audience, a different type. */
record SupportUpdateRequest(String displayName, String status) {
}

/** What a profile response shows: a new entity field stays private until it is added here. */
record ProfileResponse(long id, String displayName, String email, boolean emailVerified,
                       long creditLimit, String status) {
    static ProfileResponse from(Customer c) {
        return new ProfileResponse(c.getId(), c.getDisplayName(), c.getEmail(),
                Boolean.TRUE.equals(c.isEmailVerified()), c.getCreditLimit(), c.getStatus());
    }
}

/** The profile endpoints. Absent JSON fields mean "leave unchanged" (PATCH). */
class ProfileController {
    private final CustomerRepository customers;
    // Strict contract: anything the client is not supposed to send is a 400.
    // It only means something because the target types below hold nothing else.
    private final JsonBinder json = new JsonBinder(false);

    ProfileController(CustomerRepository customers) {
        this.customers = customers;
    }

    /** GET /customers/me */
    Response me(long callerId) {
        return ok(customers.find(callerId));
    }

    /** PATCH /customers/me: the signed-in customer edits their own profile. */
    Response updateMe(long callerId, Map<String, Object> body) {
        try {
            UpdateProfileRequest req = json.read(body, UpdateProfileRequest.class);
            Customer c = customers.find(callerId);
            if (req.displayName() != null) {
                c.setDisplayName(req.displayName());
            }
            if (req.email() != null && !req.email().equals(c.getEmail())) {
                c.setEmail(req.email());
                c.setEmailVerified(false);   // a new address has not been confirmed yet
            }
            customers.save(c);
            return ok(c);
        } catch (BindException e) {
            return new Response(400, e.getMessage());
        }
    }

    /** PATCH /support/customers/{id}: a support agent edits a customer. */
    Response supportUpdate(long customerId, Map<String, Object> body) {
        try {
            SupportUpdateRequest req = json.read(body, SupportUpdateRequest.class);
            Customer c = customers.find(customerId);
            if (req.displayName() != null) {
                c.setDisplayName(req.displayName());
            }
            if (req.status() != null) {
                c.setStatus(req.status());
            }
            customers.save(c);
            return ok(c);
        } catch (BindException e) {
            return new Response(400, e.getMessage());
        }
    }

    private Response ok(Customer c) {
        return new Response(200, Json.write(ProfileResponse.from(c)));
    }
}
