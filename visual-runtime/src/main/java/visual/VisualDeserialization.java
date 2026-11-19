package visual;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InvalidClassException;
import java.io.InvalidObjectException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A <em>teaching model</em> of insecure deserialization: why turning bytes or JSON that
 * somebody else wrote back into objects runs code before your own code ever sees the
 * result.
 *
 * <p>The Java-serialization half is <b>real</b>: {@link #serialize} uses a real
 * {@link ObjectOutputStream}, {@link #readAs} uses a real {@link ObjectInputStream}, the
 * {@code readObject} methods and {@code hashCode} calls below are invoked by the JDK
 * itself, and {@link #useFilter} installs a real {@link ObjectInputFilter} built by
 * {@link ObjectInputFilter.Config#createFilter}. The model only <em>observes</em>: it
 * wraps the configured filter so every class the stream resolves is reported, and the
 * gadget classes report when the JDK calls into them.
 *
 * <p>The gadget classes ({@link LookupKey}, {@link ChainedTransformer},
 * {@link InvokerTransformer}, {@link InstantiateTransformer}, ...) mirror the shape of the
 * real Commons Collections chains, but their "sink" is simulated: reaching
 * {@code Runtime.exec} records the command and runs nothing.
 *
 * <p>The Jackson half is a <b>simulation</b>: Jackson is not on the sandbox classpath, so
 * {@link #readJson} implements the part of Jackson's polymorphic type handling that
 * matters for security (type-id inclusion, subtype check, {@code PolymorphicTypeValidator},
 * the built-in gadget denylist, setter calls in document order) over a small fixed
 * "classpath" of domain classes and two well-known gadgets.
 *
 * <p>Every step emits a bilingual {@link Trace} event; the class is dependency-free.
 */
public class VisualDeserialization {

    /** The lab currently inside {@link #readAs}; gadgets report to it. Null otherwise. */
    private static VisualDeserialization active;

    private static final Set<String> GADGET_CLASSES = Set.of(
            LookupKey.class.getName(),
            ChainedTransformer.class.getName(),
            ConstantTransformer.class.getName(),
            InvokerTransformer.class.getName(),
            InstantiateTransformer.class.getName(),
            Transformer.class.getName(),
            "com.sun.rowset.JdbcRowSetImpl",
            "com.zaxxer.hikari.HikariConfig");

    // ------------------------------------------------------------- configuration

    private String filterPattern;
    private ObjectInputFilter filter;

    private String mapper;
    private String declaredType;
    private String inclusion;
    private String typeProperty;
    private String validatorPrefix;
    private boolean namedSubtypes;

    // ---------------------------------------------------------- the current read

    private String channel = "none";
    private Map<String, Object> input;
    private final List<Map<String, Object>> classes = new ArrayList<>();
    private final List<Map<String, Object>> chain = new ArrayList<>();
    private final List<Map<String, Object>> effects = new ArrayList<>();
    private Map<String, Object> result;
    private String expectedType;
    private String rejection;
    private String rejectionRu;

    private int reads;
    private int executed;
    private int blocked;
    private int returned;

    private VisualDeserialization() {
    }

    /** A service that reads objects sent by clients, with no filter and no type rules yet. */
    public static VisualDeserialization lab() {
        VisualDeserialization lab = new VisualDeserialization();
        Trace.event("DESER_SETUP",
                "A service that accepts objects from clients: Java-serialized bytes on one "
                        + "endpoint, JSON on another. No filter, no type rules - the shortest "
                        + "code that works. Every class below sits on its classpath, including "
                        + "library classes nobody in the team ever meant to receive from outside",
                "Сервис, который принимает объекты от клиентов: байты Java-сериализации на "
                        + "одном эндпоинте, JSON на другом. Ни фильтра, ни правил типов - самый "
                        + "короткий работающий код. Все классы ниже лежат на его classpath, "
                        + "включая библиотечные, которые никто в команде не собирался получать "
                        + "снаружи",
                List.of("config"), lab.state());
        return lab;
    }

    // =================================================================== Java side

    /**
     * Installs a per-stream {@link ObjectInputFilter} from a JDK filter pattern, exactly as
     * {@code -Djdk.serialFilter=...} would: {@code "com.shop.Invoice;!*"} is an allowlist,
     * {@code "!com.evil.*"} a denylist, {@code "maxdepth=5;maxarray=1000"} resource limits.
     * Pass {@code null} to remove the filter.
     */
    public void useFilter(String pattern) {
        filterPattern = pattern;
        filter = pattern == null ? null : ObjectInputFilter.Config.createFilter(pattern);
        String style = filterStyle();
        Trace.event("FILTER_CONFIGURED",
                pattern == null
                        ? "Filter removed: every class on the classpath may be instantiated from the stream again"
                        : "ObjectInputFilter installed: '" + pattern + "' (" + styleEn(style) + "). It will be "
                        + "asked about every class BEFORE the stream instantiates it",
                pattern == null
                        ? "Фильтр снят: из потока снова можно создать любой класс с classpath"
                        : "Установлен ObjectInputFilter: '" + pattern + "' (" + styleRu(style) + "). Его "
                        + "спросят о каждом классе ДО того, как поток создаст объект",
                List.of("config"), state());
    }

    /** Serializes {@code value} with a real {@link ObjectOutputStream} - this is what goes over the wire. */
    public byte[] serialize(Object value) {
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(buffer)) {
                out.writeObject(value);
            }
            byte[] bytes = buffer.toByteArray();
            channel = "java";
            clearRead();
            input = bytesInput(bytes, describe(value));
            Trace.event("OBJECT_SERIALIZED",
                    bytes.length + " bytes of Java serialization for " + describe(value)
                            + ". They start with AC ED 00 05 (base64 'rO0AB') - the stream format "
                            + "names every class to instantiate, and the reader trusts those names",
                    bytes.length + " байт Java-сериализации для " + describe(value)
                            + ". Они начинаются с AC ED 00 05 (в base64 'rO0AB') - формат потока "
                            + "сам называет классы, которые нужно создать, а читатель верит этим именам",
                    List.of("input"), state());
            return bytes;
        } catch (IOException e) {
            throw new IllegalStateException("cannot serialize " + value, e);
        }
    }

    /**
     * Reads one object with a real {@link ObjectInputStream} and then checks it is an
     * {@code expected}. Returns the object, or {@code null} when the stream was rejected,
     * failed, or produced something else - every outcome is traced instead of thrown, so a
     * run always finishes.
     */
    public <T> T readAs(byte[] bytes, Class<T> expected) {
        channel = "java";
        clearRead();
        reads++;
        expectedType = displayName(expected);
        input = bytesInput(bytes, null);
        result = resultOf("pending", null, null);
        Trace.event("STREAM_OPENED",
                "readAs(bytes, " + expectedType + ".class) calls ois.readObject(). Note the order: "
                        + "the stream builds the WHOLE object graph first, and only the returned "
                        + "reference is checked against " + expectedType
                        + (filter == null ? ". No filter is installed" : ". The filter '" + filterPattern
                        + "' will vet each class as it is resolved"),
                "readAs(bytes, " + expectedType + ".class) вызывает ois.readObject(). Обратите внимание "
                        + "на порядок: поток строит ВЕСЬ граф объектов, и лишь возвращённую ссылку "
                        + "сверяют с " + expectedType
                        + (filter == null ? ". Фильтр не установлен" : ". Фильтр '" + filterPattern
                        + "' проверит каждый класс в момент его разрешения"),
                List.of("input"), state());

        Object value;
        active = this;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            in.setObjectInputFilter(this::observe);
            value = in.readObject();
        } catch (InvalidClassException e) {
            active = null;
            if (rejection != null) {
                blocked++;
                result = resultOf("rejected", null, "java.io.InvalidClassException: filter status: REJECTED");
                Trace.event("READ_REJECTED",
                        "readObject() threw InvalidClassException: the filter refused " + rejection
                                + " and the stream stopped before creating it, so none of its "
                                + "methods could run. "
                                + effectsSummaryEn(),
                        "readObject() бросил InvalidClassException: фильтр отклонил " + rejectionRu
                                + ", и поток остановился до создания объекта, поэтому ни один его "
                                + "метод не мог выполниться. "
                                + effectsSummaryRu(),
                        List.of("result"), state());
            } else {
                failed(e);
            }
            return null;
        } catch (IOException | ClassNotFoundException | RuntimeException e) {
            active = null;
            failed(e);
            return null;
        } finally {
            active = null;
        }

        String actual = value == null ? "null" : displayName(value.getClass());
        if (!expected.isInstance(value)) {
            result = resultOf("cast-failed", actual, "java.lang.ClassCastException: " + actual
                    + " cannot be cast to " + expectedType);
            Trace.event("CAST_FAILED",
                    "ClassCastException: the stream produced " + actual + ", not an instance of " + expectedType
                            + ". The service will answer 400 and log an error - but the check came "
                            + "AFTER readObject() had already built the graph. " + effectsSummaryEn(),
                    "ClassCastException: поток выдал " + actual + ", а не экземпляр " + expectedType
                            + ". Сервис ответит 400 и запишет ошибку в лог - но проверка случилась "
                            + "ПОСЛЕ того, как readObject() уже построил граф. " + effectsSummaryRu(),
                    List.of("result"), state());
            return null;
        }
        returned++;
        result = resultOf("returned", actual, String.valueOf(value));
        Trace.event("OBJECT_RETURNED",
                "readObject() returned " + actual + " and the caller finally holds it: " + value
                        + ". " + effectsSummaryEn(),
                "readObject() вернул " + actual + ", и вызывающий код наконец его получил: " + value
                        + ". " + effectsSummaryRu(),
                List.of("result"), state());
        return expected.cast(value);
    }

    /** The tracing wrapper around the configured filter, called by the JDK for every check. */
    private ObjectInputFilter.Status observe(ObjectInputFilter.FilterInfo info) {
        ObjectInputFilter.Status status = filter == null
                ? ObjectInputFilter.Status.UNDECIDED
                : filter.checkInput(info);
        Class<?> type = info.serialClass();
        String limit = brokenLimit(info);
        if (type == null) {
            if (status == ObjectInputFilter.Status.REJECTED) {
                reject("the next object (depth " + info.depth() + ")", "очередной объект (глубина " + info.depth() + ")",
                        limit == null ? "pattern" : limit, info.depth(), null);
            }
            return status;
        }
        String name = displayName(type);
        String verdict = filter == null ? "unchecked"
                : status == ObjectInputFilter.Status.ALLOWED ? "allowed"
                : status == ObjectInputFilter.Status.REJECTED ? "rejected" : "undecided";
        Map<String, Object> seen = find(name);
        if (status == ObjectInputFilter.Status.REJECTED) {
            if (seen == null) {
                seen = classEntry(name, info.depth(), verdict);
                classes.add(seen);
            } else {
                seen.put("verdict", "rejected");
            }
            String reason = limit != null ? limit : "pattern";
            seen.put("reason", reason);
            if (type.isArray() && info.arrayLength() >= 0) {
                seen.put("name", name + " (length " + info.arrayLength() + ")");
            }
            reject(name, name, reason, info.depth(), info);
            return status;
        }
        if (seen != null) {
            seen.put("count", ((Integer) seen.get("count")) + 1);
            return status;
        }
        classes.add(classEntry(name, info.depth(), verdict));
        String why = switch (verdict) {
            case "allowed" -> "a filter rule allows it";
            case "undecided" -> "no rule matched, and UNDECIDED means the stream lets it through";
            default -> "nothing checks it";
        };
        String whyRu = switch (verdict) {
            case "allowed" -> "правило фильтра его разрешает";
            case "undecided" -> "ни одно правило не совпало, а UNDECIDED значит, что поток его пропустит";
            default -> "его никто не проверяет";
        };
        Trace.event("CLASS_RESOLVED",
                "The stream names class " + name + " (depth " + info.depth() + ") and loads it: "
                        + why + ". The bytes chose this class, not your code",
                "Поток называет класс " + name + " (глубина " + info.depth() + ") и загружает его: "
                        + whyRu + ". Этот класс выбрали байты, а не ваш код",
                List.of("class:" + name), state());
        return status;
    }

    private void reject(String what, String whatRu, String reason, long depth, ObjectInputFilter.FilterInfo info) {
        if (rejection != null) {
            return;
        }
        rejection = what;
        rejectionRu = whatRu;
        String reasonEn = switch (reason) {
            case "maxdepth" -> "the graph is nested deeper (" + depth + ") than maxdepth allows";
            case "maxarray" -> "the array is longer (" + (info == null ? "?" : info.arrayLength())
                    + ") than maxarray allows - checked before the array is allocated";
            case "maxrefs" -> "the stream holds more references than maxrefs allows";
            case "maxbytes" -> "the stream is longer than maxbytes allows";
            default -> filterStyle().equals("allowlist")
                    ? "it is not on the allowlist, and the final '!*' rejects everything else"
                    : "a '!' rule names it";
        };
        String reasonRu = switch (reason) {
            case "maxdepth" -> "граф вложен глубже (" + depth + "), чем разрешает maxdepth";
            case "maxarray" -> "массив длиннее (" + (info == null ? "?" : info.arrayLength())
                    + "), чем разрешает maxarray - проверка до выделения памяти под массив";
            case "maxrefs" -> "в потоке больше ссылок, чем разрешает maxrefs";
            case "maxbytes" -> "поток длиннее, чем разрешает maxbytes";
            default -> filterStyle().equals("allowlist")
                    ? "его нет в белом списке, а завершающий '!*' отклоняет всё остальное"
                    : "его называет правило с '!'";
        };
        Trace.event("FILTER_REJECTED",
                "The filter returns REJECTED for " + what + ": " + reasonEn,
                "Фильтр возвращает REJECTED, отклонено: " + whatRu + " - " + reasonRu,
                List.of("class:" + what), state());
    }

    private void failed(Exception e) {
        result = resultOf("failed", null, e.getClass().getName() + ": " + e.getMessage());
        Trace.event("READ_FAILED",
                "readObject() failed with " + e.getClass().getSimpleName() + ": " + e.getMessage()
                        + ". " + effectsSummaryEn(),
                "readObject() упал с " + e.getClass().getSimpleName() + ": " + e.getMessage()
                        + ". " + effectsSummaryRu(),
                List.of("result"), state());
    }

    private String brokenLimit(ObjectInputFilter.FilterInfo info) {
        if (filterPattern == null) {
            return null;
        }
        for (String part : filterPattern.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = p.substring(0, eq).trim();
            long max;
            try {
                max = Long.parseLong(p.substring(eq + 1).trim());
            } catch (NumberFormatException e) {
                continue;
            }
            boolean broken = switch (key) {
                case "maxdepth" -> info.depth() > max;
                case "maxrefs" -> info.references() > max;
                case "maxbytes" -> info.streamBytes() > max;
                case "maxarray" -> info.serialClass() != null && info.serialClass().isArray()
                        && info.arrayLength() > max;
                default -> false;
            };
            if (broken) {
                return key;
            }
        }
        return null;
    }

    // ----------------------------------------------- hooks called from the gadgets

    private static void hook(String step, String role, String en, String ru) {
        hook(role.equals("own") ? "READOBJECT_INVOKED" : "GADGET_CALLED", step, role, en, ru);
    }

    private static void hook(String event, String step, String role, String en, String ru) {
        VisualDeserialization lab = active;
        if (lab == null) {
            return;
        }
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("step", step);
        link.put("role", role);
        lab.chain.add(link);
        Trace.event(event, en, ru, List.of("chain:" + step), lab.state());
    }

    private static boolean calledFromHashMapReadObject() {
        return StackWalker.getInstance().walk(frames -> frames.anyMatch(f ->
                f.getClassName().equals("java.util.HashMap") && f.getMethodName().equals("readObject")));
    }

    private static void sink(String kind, String text, String en, String ru) {
        VisualDeserialization lab = active;
        if (lab == null) {
            return;
        }
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("step", text);
        link.put("role", "sink");
        lab.chain.add(link);
        lab.effects.add(effect(kind, text));
        lab.executed++;
        Trace.event(kind.equals("jndi") ? "JNDI_LOOKUP" : "COMMAND_EXECUTED", en, ru,
                List.of("effect:" + text), lab.state());
    }

    private static void ownEffect(String text) {
        VisualDeserialization lab = active;
        if (lab != null) {
            lab.effects.add(effect("validation", text));
        }
    }

    // =================================================================== JSON side

    /**
     * {@code mapper.activateDefaultTyping(LaissezFaireSubTypeValidator.instance,
     * DefaultTyping.NON_FINAL)} - every non-final property, including {@code Object details},
     * carries a class name in a wrapper array: {@code ["com.shop.CardPayment", {...}]}.
     */
    public void jacksonDefaultTyping() {
        configureMapper("activateDefaultTyping(LaissezFaireSubTypeValidator.instance, NON_FINAL)",
                "java.lang.Object", "WRAPPER_ARRAY", null, null, false);
    }

    /**
     * Default typing with an allowlisting validator:
     * {@code BasicPolymorphicTypeValidator.builder().allowIfSubType(prefix).build()}.
     */
    public void jacksonDefaultTyping(String allowedPrefix) {
        configureMapper("activateDefaultTyping(BasicPolymorphicTypeValidator.builder()"
                        + ".allowIfSubType(\"" + allowedPrefix + "\").build(), NON_FINAL)",
                "java.lang.Object", "WRAPPER_ARRAY", null, allowedPrefix, false);
    }

    /**
     * {@code @JsonTypeInfo(use = JsonTypeInfo.Id.CLASS)} on the {@code details} property
     * declared as {@code declaredType} (e.g. {@code "java.lang.Object"} or
     * {@code "com.shop.Payment"}); the class name travels in an {@code "@class"} property.
     */
    public void jacksonTypeInfoClass(String declaredType) {
        configureMapper("@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS) " + simpleName(declaredType) + " details",
                declaredType, "PROPERTY", "@class", null, false);
    }

    /**
     * {@code @JsonTypeInfo(use = JsonTypeInfo.Id.NAME)} plus
     * {@code @JsonSubTypes({card = CardPayment, sbp = SbpPayment})} on a {@code Payment}
     * property: the JSON carries a logical name in {@code "@type"}, never a class name.
     */
    public void jacksonTypeInfoName() {
        configureMapper("@JsonTypeInfo(use = JsonTypeInfo.Id.NAME) @JsonSubTypes({card, sbp}) Payment details",
                "com.shop.Payment", "PROPERTY", "@type", null, true);
    }

    private void configureMapper(String label, String declared, String include, String property,
                                 String prefix, boolean named) {
        mapper = label;
        declaredType = declared;
        inclusion = include;
        typeProperty = property;
        validatorPrefix = prefix;
        namedSubtypes = named;
        channel = "json";
        clearRead();
        String how = named
                ? "the JSON may only pick one of the names listed in @JsonSubTypes"
                : prefix != null
                ? "the JSON names a class, and the validator accepts only names starting with " + prefix
                : "the JSON names any class it likes, and Jackson only checks it against "
                + simpleName(declared) + " and its built-in denylist";
        String howRu = named
                ? "JSON может выбрать только одно из имён, перечисленных в @JsonSubTypes"
                : prefix != null
                ? "JSON называет класс, а валидатор принимает только имена, начинающиеся с " + prefix
                : "JSON называет любой класс, а Jackson сверяет его только с "
                + simpleName(declared) + " и своим встроенным чёрным списком";
        Trace.event("MAPPER_CONFIGURED",
                "ObjectMapper for final class Order { String id; " + simpleName(declared)
                        + " details; } configured with " + label + ": " + how,
                "ObjectMapper для final class Order { String id; " + simpleName(declared)
                        + " details; } настроен так: " + label + ": " + howRu,
                List.of("config"), state());
    }

    /**
     * Binds {@code json} to {@code Order} the way the configured ObjectMapper would and
     * returns a description of the bound {@code details}, or {@code null} when binding
     * failed. Only the {@code details} property is polymorphic.
     */
    public String readJson(String json) {
        if (mapper == null) {
            jacksonDefaultTyping();
        }
        channel = "json";
        clearRead();
        reads++;
        expectedType = "Order";
        input = new LinkedHashMap<>();
        input.put("kind", "json");
        input.put("text", json);
        input.put("size", json.length());
        input.put("hex", null);
        input.put("described", null);
        result = resultOf("pending", null, null);
        Trace.event("JSON_RECEIVED",
                "mapper.readValue(json, Order.class): the body arrives. Before any setter runs, Jackson "
                        + "must decide WHICH class 'details' becomes - and the JSON itself carries the answer",
                "mapper.readValue(json, Order.class): пришло тело запроса. До вызова любого сеттера "
                        + "Jackson должен решить, ЧЕМ станет 'details', - и ответ несёт сам JSON",
                List.of("input"), state());

        Object root;
        try {
            root = new Json(json).parse();
        } catch (IllegalArgumentException e) {
            return jsonFailed("JsonParseException: " + e.getMessage(), "malformed JSON");
        }
        if (!(root instanceof Map<?, ?> order)) {
            return jsonFailed("MismatchedInputException: expected an object for Order", "not an object");
        }
        Object details = order.get("details");
        String typeId;
        Map<?, ?> body;
        if ("WRAPPER_ARRAY".equals(inclusion)) {
            if (!(details instanceof List<?> wrapper) || wrapper.size() != 2
                    || !(wrapper.get(0) instanceof String id) || !(wrapper.get(1) instanceof Map<?, ?> props)) {
                return jsonFailed("InvalidTypeIdException: expected [\"<class name>\", {...}] for 'details'",
                        "missing type id");
            }
            typeId = id;
            body = props;
        } else {
            if (!(details instanceof Map<?, ?> props) || !(props.get(typeProperty) instanceof String id)) {
                return jsonFailed("InvalidTypeIdException: missing type id property '" + typeProperty + "'",
                        "missing type id");
            }
            typeId = id;
            body = props;
        }
        Trace.event("TYPE_ID_READ",
                "Type id for 'details': \"" + typeId + "\" - "
                        + (namedSubtypes ? "a logical name, looked up in the @JsonSubTypes table"
                        : "a fully qualified class name, chosen by whoever wrote the JSON"),
                "Идентификатор типа для 'details': \"" + typeId + "\" - "
                        + (namedSubtypes ? "логическое имя, его ищут в таблице @JsonSubTypes"
                        : "полное имя класса, которое выбрал автор JSON"),
                List.of("input"), state());

        SimClass type = namedSubtypes ? NAMED_SUBTYPES.get(typeId) : CLASSPATH.get(typeId);
        String shown = type == null ? typeId : type.name;
        if (namedSubtypes && type == null) {
            return typeRejected(shown, "unknown-name",
                    "InvalidTypeIdException: Could not resolve type id '" + typeId + "' as a subtype of Payment: "
                            + "known type ids = [card, sbp]",
                    "'" + typeId + "' is not one of the names in @JsonSubTypes - a class name here is just "
                            + "an unknown word, Jackson never calls Class.forName on it",
                    "'" + typeId + "' нет среди имён в @JsonSubTypes - имя класса здесь просто незнакомое "
                            + "слово, Jackson никогда не вызывает для него Class.forName");
        }
        if (validatorPrefix != null && !typeId.startsWith(validatorPrefix)) {
            return typeRejected(shown, "validator",
                    "InvalidTypeIdException: Could not resolve type id '" + typeId + "': "
                            + "Configured PolymorphicTypeValidator denied resolution",
                    "the PolymorphicTypeValidator only allows subtypes under " + validatorPrefix
                            + " - checked on the NAME, before the class is even loaded",
                    "PolymorphicTypeValidator разрешает только подтипы из " + validatorPrefix
                            + " - проверка идёт по ИМЕНИ, ещё до загрузки класса");
        }
        if (type == null) {
            return typeRejected(shown, "unknown-class",
                    "InvalidTypeIdException: Could not resolve type id '" + typeId + "': no such class",
                    "there is no class " + typeId + " on the classpath",
                    "класса " + typeId + " нет на classpath");
        }
        if (!type.supertypes.contains(declaredType)) {
            return typeRejected(shown, "not-subtype",
                    "InvalidTypeIdException: Could not resolve type id '" + typeId + "': Not a subtype of "
                            + "[simple type, class " + declaredType + "]",
                    type.name + " is not a subtype of the declared " + simpleName(declaredType)
                            + " - a narrow declared type shrinks the set of classes the JSON can pick",
                    type.name + " не является подтипом объявленного " + simpleName(declaredType)
                            + " - узкий объявленный тип сужает множество классов, которые может выбрать JSON");
        }
        if (JACKSON_DENYLIST.contains(type.name)) {
            return typeRejected(shown, "denylist",
                    "InvalidDefinitionException: Illegal type (" + type.name + ") to deserialize: "
                            + "prevented for security reasons",
                    type.name + " is on jackson-databind's built-in denylist (SubTypeValidator) - "
                            + "a list of known gadgets that grows with every CVE",
                    type.name + " есть во встроенном чёрном списке jackson-databind (SubTypeValidator) - "
                            + "списке известных гаджетов, который растёт с каждой CVE");
        }

        classes.add(classEntry(type.name, 1, "allowed"));
        Trace.event("TYPE_RESOLVED",
                "Class.forName(\"" + type.name + "\"): Jackson loads the class the JSON asked for and "
                        + "creates it with its no-arg constructor. From here on, every JSON property "
                        + "becomes a setter call on it, in document order",
                "Class.forName(\"" + type.name + "\"): Jackson загружает класс, который попросил JSON, "
                        + "и создаёт его конструктором без аргументов. Дальше каждое свойство JSON "
                        + "становится вызовом сеттера, в порядке документа",
                List.of("class:" + type.name), state());

        active = this;
        Map<String, Object> props = new LinkedHashMap<>();
        try {
            for (Map.Entry<?, ?> e : body.entrySet()) {
                String key = String.valueOf(e.getKey());
                if (key.equals(typeProperty)) {
                    continue;
                }
                if (!type.properties.contains(key)) {
                    active = null;
                    return jsonFailed("UnrecognizedPropertyException: Unrecognized field \"" + key + "\" (class "
                            + type.name + ")", "unknown property");
                }
                String setter = "set" + Character.toUpperCase(key.charAt(0)) + key.substring(1);
                Object value = e.getValue();
                props.put(key, value);
                hook("SETTER_CALLED", simpleName(type.name) + "." + setter + "(" + Json.render(value) + ")",
                        type.gadget ? "gadget" : "own",
                        "Jackson calls " + simpleName(type.name) + "." + setter + "(" + Json.render(value)
                                + ") - a setter is ordinary code, and it runs with a value the client chose",
                        "Jackson вызывает " + simpleName(type.name) + "." + setter + "(" + Json.render(value)
                                + ") - сеттер это обычный код, и он выполняется со значением, выбранным клиентом");
                type.onSet(key, props);
            }
        } finally {
            active = null;
        }
        returned++;
        String bound = simpleName(type.name) + Json.render(props);
        result = resultOf("returned", "Order", "Order{details=" + bound + "}");
        Trace.event("JSON_BOUND",
                "readValue returned an Order whose details is a " + simpleName(type.name) + ". "
                        + effectsSummaryEn(),
                "readValue вернул Order, у которого details - это " + simpleName(type.name) + ". "
                        + effectsSummaryRu(),
                List.of("result"), state());
        return bound;
    }

    private String typeRejected(String name, String reason, String exception, String en, String ru) {
        Map<String, Object> entry = classEntry(name, 1, "rejected");
        entry.put("reason", reason);
        classes.add(entry);
        blocked++;
        result = resultOf("rejected", null, exception);
        Trace.event("TYPE_REJECTED",
                "Type id refused: " + en + ". No instance was created and no setter ran",
                "Идентификатор типа отклонён: " + ru + ". Экземпляр не создан, ни один сеттер не вызван",
                List.of("class:" + name), state());
        return null;
    }

    private String jsonFailed(String exception, String what) {
        result = resultOf("failed", null, exception);
        Trace.event("READ_FAILED",
                "readValue failed (" + what + "): " + exception + ". " + effectsSummaryEn(),
                "readValue упал (" + what + "): " + exception + ". " + effectsSummaryRu(),
                List.of("result"), state());
        return null;
    }

    // ------------------------------------------------------- the simulated classpath

    /** A class Jackson could be asked to instantiate: its supertypes and settable properties. */
    private static final class SimClass {
        final String name;
        final List<String> supertypes;
        final List<String> properties;
        final boolean gadget;

        SimClass(String name, List<String> supertypes, List<String> properties, boolean gadget) {
            this.name = name;
            this.supertypes = supertypes;
            this.properties = properties;
            this.gadget = gadget;
        }

        void onSet(String key, Map<String, Object> props) {
            if (name.equals("com.zaxxer.hikari.HikariConfig") && key.equals("metricRegistry")
                    && props.get(key) instanceof String url) {
                sink("jndi", "InitialContext.lookup(\"" + url + "\")",
                        "HikariConfig.setMetricRegistry(String) treats a string as a JNDI name and calls "
                                + "InitialContext.lookup(\"" + url + "\") - the server connects to the "
                                + "attacker, who answers with an object reference that leads to code execution "
                                + "(CVE-2019-14540; the same JNDI primitive as Log4Shell). Simulated: nothing "
                                + "was contacted",
                        "HikariConfig.setMetricRegistry(String) считает строку JNDI-именем и вызывает "
                                + "InitialContext.lookup(\"" + url + "\") - сервер сам подключается к "
                                + "атакующему, а тот отвечает ссылкой на объект, ведущей к выполнению кода "
                                + "(CVE-2019-14540; тот же JNDI-примитив, что в Log4Shell). Симуляция: "
                                + "никуда не подключались");
            }
            if (name.equals("com.sun.rowset.JdbcRowSetImpl") && key.equals("autoCommit")
                    && Boolean.TRUE.equals(props.get(key)) && props.get("dataSourceName") instanceof String url) {
                sink("jndi", "InitialContext.lookup(\"" + url + "\")",
                        "JdbcRowSetImpl.setAutoCommit(true) connects, and connecting means "
                                + "InitialContext.lookup(dataSourceName) - a JNDI lookup to the attacker. Simulated",
                        "JdbcRowSetImpl.setAutoCommit(true) открывает соединение, а это "
                                + "InitialContext.lookup(dataSourceName) - JNDI-запрос к атакующему. Симуляция");
            }
        }
    }

    private static final Map<String, SimClass> CLASSPATH = new LinkedHashMap<>();
    private static final Map<String, SimClass> NAMED_SUBTYPES = new LinkedHashMap<>();
    /** A few entries of jackson-databind's SubTypeValidator list, as of 2.9.9. */
    private static final Set<String> JACKSON_DENYLIST = Set.of(
            "com.sun.rowset.JdbcRowSetImpl",
            "org.springframework.context.support.ClassPathXmlApplicationContext",
            "com.sun.org.apache.xalan.internal.xsltc.trax.TemplatesImpl",
            "org.apache.commons.collections.functors.InvokerTransformer");

    static {
        List<String> payment = List.of("com.shop.Payment", "java.io.Serializable", "java.lang.Object");
        SimClass card = new SimClass("com.shop.CardPayment", payment, List.of("number", "holder"), false);
        SimClass sbp = new SimClass("com.shop.SbpPayment", payment, List.of("phone"), false);
        SimClass rowSet = new SimClass("com.sun.rowset.JdbcRowSetImpl",
                List.of("javax.sql.RowSet", "java.io.Serializable", "java.lang.Object"),
                List.of("dataSourceName", "autoCommit"), true);
        SimClass hikari = new SimClass("com.zaxxer.hikari.HikariConfig",
                List.of("com.zaxxer.hikari.HikariConfigMXBean", "java.lang.Object"),
                List.of("metricRegistry", "jdbcUrl", "poolName"), true);
        for (SimClass c : List.of(card, sbp, rowSet, hikari)) {
            CLASSPATH.put(c.name, c);
        }
        NAMED_SUBTYPES.put("card", card);
        NAMED_SUBTYPES.put("sbp", sbp);
    }

    // ===================================================================== report

    /** A closing summary of everything read in this run. */
    public void report() {
        Trace.event("DESER_AUDIT",
                "Reads: " + reads + ". Attacker code reached a sink " + executed + " time(s); the filter "
                        + "or type rules blocked " + blocked + "; objects handed to the caller: " + returned,
                "Чтений: " + reads + ". Код атакующего дошёл до опасного вызова " + executed + " раз(а); "
                        + "фильтр или правила типов заблокировали " + blocked + "; объектов отдано "
                        + "вызывающему коду: " + returned,
                List.of("stats"), state());
    }

    // ===================================================================== state

    private Map<String, Object> state() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("channel", channel);
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("filter", filterPattern);
        config.put("filterStyle", filterStyle());
        config.put("mapper", mapper);
        config.put("declaredType", declaredType);
        config.put("validator", validatorPrefix);
        s.put("config", config);
        s.put("expected", expectedType);
        s.put("input", input == null ? null : new LinkedHashMap<>(input));
        List<Map<String, Object>> classCopy = new ArrayList<>();
        for (Map<String, Object> c : classes) {
            classCopy.add(new LinkedHashMap<>(c));
        }
        s.put("classes", classCopy);
        List<Map<String, Object>> chainCopy = new ArrayList<>();
        for (Map<String, Object> c : chain) {
            chainCopy.add(new LinkedHashMap<>(c));
        }
        s.put("chain", chainCopy);
        List<Map<String, Object>> effectCopy = new ArrayList<>();
        for (Map<String, Object> e : effects) {
            effectCopy.add(new LinkedHashMap<>(e));
        }
        s.put("effects", effectCopy);
        s.put("result", result == null ? null : new LinkedHashMap<>(result));
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("reads", reads);
        stats.put("executed", executed);
        stats.put("blocked", blocked);
        stats.put("returned", returned);
        s.put("stats", stats);
        return s;
    }

    private void clearRead() {
        classes.clear();
        chain.clear();
        effects.clear();
        result = null;
        rejection = null;
        expectedType = null;
    }

    private String filterStyle() {
        if (filterPattern == null) {
            return "none";
        }
        boolean rejectsRest = false;
        boolean hasClassRules = false;
        for (String part : filterPattern.split(";")) {
            String p = part.trim();
            if (p.isEmpty() || p.contains("=")) {
                continue;
            }
            hasClassRules = true;
            if (p.equals("!*")) {
                rejectsRest = true;
            }
        }
        if (!hasClassRules) {
            return "limits";
        }
        return rejectsRest ? "allowlist" : "denylist";
    }

    private static String styleEn(String style) {
        return switch (style) {
            case "allowlist" -> "an allowlist: named classes pass, '!*' rejects the rest";
            case "denylist" -> "a denylist: named classes are rejected, everything else is UNDECIDED and passes";
            case "limits" -> "resource limits only";
            default -> "no filter";
        };
    }

    private static String styleRu(String style) {
        return switch (style) {
            case "allowlist" -> "белый список: названные классы проходят, '!*' отклоняет остальное";
            case "denylist" -> "чёрный список: названные классы отклоняются, всё прочее UNDECIDED и проходит";
            case "limits" -> "только ограничения ресурсов";
            default -> "без фильтра";
        };
    }

    private String effectsSummaryEn() {
        long sinks = effects.stream().filter(e -> !"validation".equals(e.get("kind"))).count();
        return sinks == 0 ? "No attacker-controlled sink was reached"
                : "Already happened during the read and cannot be undone: " + sinks + " dangerous call(s)";
    }

    private String effectsSummaryRu() {
        long sinks = effects.stream().filter(e -> !"validation".equals(e.get("kind"))).count();
        return sinks == 0 ? "Ни один опасный вызов не достигнут"
                : "Уже случилось во время чтения и не отменяется: опасных вызовов - " + sinks;
    }

    private Map<String, Object> find(String name) {
        for (Map<String, Object> c : classes) {
            if (name.equals(c.get("name"))) {
                return c;
            }
        }
        return null;
    }

    private Map<String, Object> classEntry(String name, long depth, String verdict) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", name);
        c.put("role", roleOf(name));
        c.put("depth", depth);
        c.put("count", 1);
        c.put("verdict", verdict);
        c.put("reason", null);
        return c;
    }

    private String roleOf(String name) {
        String plain = name.endsWith("[]") ? name.substring(0, name.length() - 2) : name;
        String simple = simpleName(plain);
        if (simple.equals(expectedType)) {
            return "expected";
        }
        for (String g : GADGET_CLASSES) {
            if (simpleName(g).equals(simple)) {
                return "gadget";
            }
        }
        if (plain.startsWith("java.") || plain.startsWith("javax.")) {
            return "jdk";
        }
        return "domain";
    }

    private static String displayName(Class<?> type) {
        if (type.isArray()) {
            return displayName(type.getComponentType()) + "[]";
        }
        String name = type.getName();
        return name.startsWith(VisualDeserialization.class.getName() + "$") ? simpleName(name) : name;
    }

    private static String simpleName(String name) {
        int cut = Math.max(name.lastIndexOf('.'), name.lastIndexOf('$'));
        return cut < 0 ? name : name.substring(cut + 1);
    }

    private static Map<String, Object> bytesInput(byte[] bytes, String described) {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("kind", "bytes");
        String b64 = Base64.getEncoder().encodeToString(bytes);
        in.put("text", b64.length() > 40 ? b64.substring(0, 40) + "..." : b64);
        in.put("size", bytes.length);
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < Math.min(12, bytes.length); i++) {
            if (i > 0) {
                hex.append(' ');
            }
            hex.append(String.format("%02X", bytes[i]));
        }
        in.put("hex", hex.toString());
        in.put("described", described);
        return in;
    }

    private static Map<String, Object> effect(String kind, String text) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("kind", kind);
        e.put("text", text);
        return e;
    }

    private static Map<String, Object> resultOf(String status, String type, String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", status);
        r.put("type", type);
        r.put("message", message);
        return r;
    }

    private static String describe(Object value) {
        if (value instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder(value.getClass().getSimpleName()).append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) {
                    sb.append(", ");
                }
                first = false;
                sb.append(describe(e.getKey())).append('=').append(describe(e.getValue()));
            }
            return sb.append('}').toString();
        }
        if (value instanceof List<?> list) {
            return value.getClass().getSimpleName() + "(size " + list.size() + ")";
        }
        if (value instanceof String s) {
            return "\"" + s + "\"";
        }
        if (value != null && value.getClass().isArray()) {
            return value.getClass().getComponentType().getSimpleName() + "[" + java.lang.reflect.Array.getLength(value) + "]";
        }
        return String.valueOf(value);
    }

    // ============================================================ domain classes

    /**
     * An ordinary DTO the service expects. Its constructor validates; its
     * {@code readObject} has to validate again, because deserialization never calls the
     * constructor - {@code readObject} is the constructor for objects that arrive as bytes.
     */
    public static final class Invoice implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private final String number;
        private final long amountCents;

        public Invoice(String number, long amountCents) {
            if (amountCents < 0) {
                throw new IllegalArgumentException("negative amount");
            }
            this.number = number;
            this.amountCents = amountCents;
        }

        @Serial
        private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
            in.defaultReadObject();
            hook("Invoice.readObject()", "own",
                    "Invoice.readObject() is running INSIDE ois.readObject(): fields are being restored "
                            + "and this method's code executes now - the caller has not received anything "
                            + "yet, and the constructor was never called",
                    "Invoice.readObject() выполняется ВНУТРИ ois.readObject(): поля восстанавливаются, и "
                            + "код этого метода работает прямо сейчас - вызывающий код ещё ничего не "
                            + "получил, а конструктор так и не был вызван");
            if (amountCents < 0) {
                throw new InvalidObjectException("negative amount");
            }
            ownEffect("Invoice.readObject() validated amountCents=" + amountCents);
        }

        public String number() {
            return number;
        }

        public long amountCents() {
            return amountCents;
        }

        @Override
        public String toString() {
            return "Invoice{" + number + ", " + amountCents + " cents}";
        }
    }

    // ================================================================== gadgets

    /** A serializable function object, like Commons Collections' {@code Transformer}. */
    public interface Transformer extends Serializable {
        Object transform(Object input);
    }

    /** The result of a simulated reflective call; never serialized. */
    private record Handle(String text) {
        @Override
        public String toString() {
            return text;
        }
    }

    /** Ignores its input and returns a fixed value - the first link of a chain. */
    public static final class ConstantTransformer implements Transformer {
        @Serial
        private static final long serialVersionUID = 1L;
        private final Object constant;

        public ConstantTransformer(Object constant) {
            this.constant = constant;
        }

        @Override
        public Object transform(Object input) {
            hook("ConstantTransformer -> " + constant, "gadget",
                    "ConstantTransformer.transform() ignores its input and returns " + constant,
                    "ConstantTransformer.transform() игнорирует вход и возвращает " + constant);
            return constant;
        }

        @Override
        public String toString() {
            return "ConstantTransformer(" + constant + ")";
        }
    }

    /**
     * Calls a method BY NAME on its input - the reflective step every chain needs. The
     * call is simulated: {@code getRuntime} returns a handle and {@code exec} records the
     * command instead of starting a process.
     */
    public static final class InvokerTransformer implements Transformer {
        @Serial
        private static final long serialVersionUID = 1L;
        private final String methodName;
        private final String[] args;

        public InvokerTransformer(String methodName, String... args) {
            this.methodName = methodName;
            this.args = args.clone();
        }

        @Override
        public Object transform(Object input) {
            String call = input + "." + methodName + "(" + String.join(", ", args) + ")";
            if (methodName.equals("exec")) {
                String command = args.length == 0 ? "" : args[0];
                sink("command", "Runtime.exec(\"" + command + "\")",
                        "InvokerTransformer reflectively calls Runtime.getRuntime().exec(\"" + command
                                + "\") - the attacker's command runs with the service's privileges, "
                                + "still inside readObject(). Simulated: no process was started",
                        "InvokerTransformer через рефлексию вызывает Runtime.getRuntime().exec(\"" + command
                                + "\") - команда атакующего выполняется с правами сервиса, всё ещё "
                                + "внутри readObject(). Симуляция: процесс не запускался");
                return new Handle("Process[" + command + "]");
            }
            hook("InvokerTransformer " + call, "gadget",
                    "InvokerTransformer calls " + call + " by reflection: the method name came from the bytes",
                    "InvokerTransformer через рефлексию вызывает " + call + ": имя метода пришло из байтов");
            if (methodName.equals("getRuntime")) {
                return new Handle("Runtime");
            }
            return new Handle(call);
        }

        @Override
        public String toString() {
            return "InvokerTransformer(" + methodName + (args.length == 0 ? "" : ", " + String.join(", ", args)) + ")";
        }
    }

    /**
     * Instantiates a class by name with one argument - a chain that never touches
     * {@link InvokerTransformer}. Instantiating the named class runs attacker bytecode
     * (as {@code TrAXFilter(TemplatesImpl)} does in the real CC3 chain); simulated.
     */
    public static final class InstantiateTransformer implements Transformer {
        @Serial
        private static final long serialVersionUID = 1L;
        private final String className;
        private final String command;

        public InstantiateTransformer(String className, String command) {
            this.className = className;
            this.command = command;
        }

        @Override
        public Object transform(Object input) {
            hook("InstantiateTransformer new " + className + "(...)", "gadget",
                    "InstantiateTransformer calls new " + className + "(...) by reflection - its "
                            + "constructor loads bytecode that came inside the payload",
                    "InstantiateTransformer через рефлексию вызывает new " + className + "(...) - его "
                            + "конструктор загружает байткод, пришедший внутри нагрузки");
            sink("command", "Runtime.exec(\"" + command + "\")",
                    "The static initializer of the smuggled class calls Runtime.exec(\"" + command
                            + "\"). No InvokerTransformer anywhere - the denylist entry never fired. Simulated",
                    "Статический инициализатор протащенного класса вызывает Runtime.exec(\"" + command
                            + "\"). InvokerTransformer нигде нет - правило чёрного списка так и не "
                            + "сработало. Симуляция");
            return new Handle(className);
        }

        @Override
        public String toString() {
            return "InstantiateTransformer(" + className + ")";
        }
    }

    /** Feeds the output of each transformer into the next one. */
    public static final class ChainedTransformer implements Transformer {
        @Serial
        private static final long serialVersionUID = 1L;
        private final Transformer[] chain;

        public ChainedTransformer(Transformer... chain) {
            this.chain = chain.clone();
        }

        @Override
        public Object transform(Object input) {
            hook("ChainedTransformer[" + chain.length + "]", "gadget",
                    "ChainedTransformer.transform() feeds the result of each of its " + chain.length
                            + " transformers into the next",
                    "ChainedTransformer.transform() передаёт результат каждого из " + chain.length
                            + " трансформеров следующему");
            Object value = input;
            for (Transformer t : chain) {
                value = t.transform(value);
            }
            return value;
        }

        @Override
        public String toString() {
            return "ChainedTransformer" + Arrays.toString(chain);
        }
    }

    /**
     * A harmless-looking cache key from "some library": its {@code hashCode()} computes a
     * value through a {@link Transformer}. That is the trampoline: {@code HashMap.readObject}
     * must re-hash every key it restores, so it calls this {@code hashCode()} for the attacker.
     */
    public static final class LookupKey implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
        private final Transformer factory;
        private final Object seed;

        public LookupKey(Transformer factory, Object seed) {
            this.factory = factory;
            this.seed = seed;
        }

        @Override
        public int hashCode() {
            if (calledFromHashMapReadObject()) {
                hook("HashMap.readObject() -> hash(key)", "jdk",
                        "HashMap.readObject() rebuilds its table, and to place each key it calls "
                                + "key.hashCode() - JDK code invoking a method of a class the bytes chose",
                        "HashMap.readObject() заново строит таблицу и, чтобы разместить ключ, вызывает "
                                + "key.hashCode() - код JDK вызывает метод класса, который выбрали байты");
            }
            hook("LookupKey.hashCode() -> factory.transform(seed)", "gadget",
                    "LookupKey.hashCode() calls factory.transform(\"" + seed + "\") - innocent in its "
                            + "library, a bridge from 'hashing' to 'calling arbitrary transformers' here",
                    "LookupKey.hashCode() вызывает factory.transform(\"" + seed + "\") - безобидно в своей "
                            + "библиотеке, а здесь это мост от «хеширования» к «вызову любых трансформеров»");
            factory.transform(seed);
            return Objects.hashCode(seed);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof LookupKey other && Objects.equals(seed, other.seed);
        }

        @Override
        public String toString() {
            return "LookupKey(" + factory + ")";
        }
    }

    // ===================================================================== JSON

    /** The smallest JSON reader that is enough for the lab: objects keep document order. */
    private static final class Json {
        private final String text;
        private int pos;

        Json(String text) {
            this.text = text;
        }

        Object parse() {
            Object value = value();
            skip();
            if (pos != text.length()) {
                throw new IllegalArgumentException("unexpected '" + text.charAt(pos) + "' at " + pos);
            }
            return value;
        }

        private Object value() {
            skip();
            if (pos >= text.length()) {
                throw new IllegalArgumentException("unexpected end of input");
            }
            char c = text.charAt(pos);
            if (c == '{') {
                pos++;
                Map<String, Object> map = new LinkedHashMap<>();
                skip();
                if (peek('}')) {
                    pos++;
                    return map;
                }
                while (true) {
                    skip();
                    String key = string();
                    skip();
                    expect(':');
                    map.put(key, value());
                    skip();
                    if (peek(',')) {
                        pos++;
                    } else {
                        expect('}');
                        return map;
                    }
                }
            }
            if (c == '[') {
                pos++;
                List<Object> list = new ArrayList<>();
                skip();
                if (peek(']')) {
                    pos++;
                    return list;
                }
                while (true) {
                    list.add(value());
                    skip();
                    if (peek(',')) {
                        pos++;
                    } else {
                        expect(']');
                        return list;
                    }
                }
            }
            if (c == '"') {
                return string();
            }
            if (text.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (text.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            if (text.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            int start = pos;
            while (pos < text.length() && "+-0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            if (start == pos) {
                throw new IllegalArgumentException("unexpected '" + c + "' at " + pos);
            }
            String number = text.substring(start, pos);
            return number.contains(".") || number.contains("e") || number.contains("E")
                    ? (Object) Double.parseDouble(number) : (Object) Long.parseLong(number);
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < text.length() && text.charAt(pos) != '"') {
                char c = text.charAt(pos++);
                if (c == '\\' && pos < text.length()) {
                    char e = text.charAt(pos++);
                    sb.append(switch (e) {
                        case 'n' -> '\n';
                        case 't' -> '\t';
                        default -> e;
                    });
                } else {
                    sb.append(c);
                }
            }
            expect('"');
            return sb.toString();
        }

        private void skip() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }
        }

        private boolean peek(char c) {
            return pos < text.length() && text.charAt(pos) == c;
        }

        private void expect(char c) {
            if (!peek(c)) {
                throw new IllegalArgumentException("expected '" + c + "' at " + pos);
            }
            pos++;
        }

        static String render(Object value) {
            if (value instanceof String s) {
                return "\"" + s + "\"";
            }
            if (value instanceof Map<?, ?> map) {
                StringBuilder sb = new StringBuilder("{");
                boolean first = true;
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    if (!first) {
                        sb.append(", ");
                    }
                    first = false;
                    sb.append(e.getKey()).append('=').append(render(e.getValue()));
                }
                return sb.append('}').toString();
            }
            return String.valueOf(value);
        }
    }
}
