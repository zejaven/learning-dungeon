import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** A customer's postal address. */
class Address {
    private String city;
    private String street;

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getStreet() {
        return street;
    }

    public void setStreet(String street) {
        this.street = street;
    }
}

/**
 * The customer entity. emailVerified and creditLimit are set by the server
 * (the mail confirmation and the risk team), never by the customer.
 */
class Customer {
    private String displayName;
    private String email;
    private boolean emailVerified;
    private long creditLimit;
    private final Address address = new Address();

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

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public void setEmailVerified(boolean emailVerified) {
        this.emailVerified = emailVerified;
    }

    public long getCreditLimit() {
        return creditLimit;
    }

    public void setCreditLimit(long creditLimit) {
        this.creditLimit = creditLimit;
    }

    public Address getAddress() {
        return address;
    }
}

/** What one bind call did: the parameters applied and the ones the field rules refused. */
record BindReport(List<String> bound, List<String> suppressed) {
}

/**
 * A small form binder that works like Spring's WebDataBinder: a parameter name
 * is a dotted property path, so "address.city=Oslo" calls
 * getAddress().setCity("Oslo"). Parameters are processed in name order.
 *
 * The path walking in bind() and apply() is framework code. The field rules
 * are the part this application configures.
 */
class FormBinder {
    // Field rules, configured like binder.setAllowedFields(...) in an @InitBinder:
    // exactly the fields the profile form offers, and nothing else. A path that
    // is not listed (a server-owned field, a field added to the entity later,
    // class.*, Class.*, address.class.*) is refused whatever its spelling.
    private final List<String> allowed = List.of("displayName", "email", "address.city");

    boolean isAllowed(String path) {
        for (String pattern : allowed) {
            if (matches(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    /** "*" stands for any text, as in Spring's patterns: "class.*", "*.city", "*.class.*". */
    static boolean matches(String pattern, String path) {
        String[] parts = pattern.split("\\*", -1);
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                regex.append(".*");
            }
            regex.append(Pattern.quote(parts[i]));
        }
        return path.matches(regex.toString());
    }

    BindReport bind(Object target, Map<String, String> params) {
        List<String> bound = new ArrayList<>();
        List<String> suppressed = new ArrayList<>();
        for (Map.Entry<String, String> e : new TreeMap<>(params).entrySet()) {
            if (!isAllowed(e.getKey())) {
                suppressed.add(e.getKey());
            } else if (apply(target, e.getKey(), e.getValue())) {
                bound.add(e.getKey());
            }
        }
        return new BindReport(bound, suppressed);
    }

    private static boolean apply(Object target, String path, String value) {
        String[] parts = path.split("\\.");
        Object current = target;
        try {
            for (int i = 0; i < parts.length - 1; i++) {
                Method getter = current.getClass().getMethod("get" + capitalize(parts[i]));
                current = getter.invoke(current);
                if (current == null) {
                    return false;
                }
            }
            String setter = "set" + capitalize(parts[parts.length - 1]);
            for (Method m : current.getClass().getMethods()) {
                if (m.getName().equals(setter) && m.getParameterCount() == 1) {
                    m.invoke(current, convert(value, m.getParameterTypes()[0]));
                    return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    private static Object convert(String value, Class<?> type) {
        if (type == boolean.class || type == Boolean.class) {
            return Boolean.parseBoolean(value);
        }
        if (type == long.class || type == Long.class) {
            return Long.parseLong(value);
        }
        if (type == int.class || type == Integer.class) {
            return Integer.parseInt(value);
        }
        return value;
    }

    private static String capitalize(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
