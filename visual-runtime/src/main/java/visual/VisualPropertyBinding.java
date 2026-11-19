package visual;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A <em>teaching model</em> of how a Spring API turns request data into Java
 * objects and Java objects back into a response, and of the two property-level
 * holes OWASP API3 ("Broken Object Property Level Authorization") is made of:
 * <ul>
 *   <li><b>mass assignment</b> — the request sets fields the client should not
 *       control, because the body or the form is bound onto an object that has
 *       them;</li>
 *   <li><b>excessive data exposure</b> — the response carries fields the client
 *       should not see, because the entity itself is serialized.</li>
 * </ul>
 *
 * <p>There is one user, {@code alice}, stored as a {@code Customer} entity. Two
 * request channels are modelled the way Spring handles them:
 * <ul>
 *   <li>{@link #patchJson} — {@code @RequestBody}: Jackson reads JSON keys onto
 *       top-level properties of the target class. It does not walk dotted
 *       paths; {@code FAIL_ON_UNKNOWN_PROPERTIES} decides what happens to a key
 *       the class does not have;</li>
 *   <li>{@link #postForm} — {@code @ModelAttribute}: {@code WebDataBinder}
 *       walks property <em>paths</em> ({@code a.b.c}) through getters, honours
 *       {@code setAllowedFields}/{@code setDisallowedFields}, and ignores unknown
 *       fields. Walking {@code class.module.classLoader...} on Spring before
 *       5.3.18, on JDK 9+ under Tomcat, is Spring4Shell (CVE-2022-22965).</li>
 * </ul>
 *
 * <p>Every request is answered with the current {@link View} of the customer,
 * so the same run shows what goes in and what comes out. Every step emits a
 * bilingual {@link Trace} event; the class is intentionally dependency-free and
 * nothing in it executes anything.
 */
public class VisualPropertyBinding {

    /** The type of the controller parameter the request is bound onto. */
    public enum Target {
        /** The JPA entity itself: {@code @RequestBody Customer} / {@code @ModelAttribute Customer}. */
        ENTITY("entity", "the Customer entity", "сущность Customer"),
        /** A request DTO holding only what a client may set: displayName and email. */
        DTO("dto", "the request DTO (displayName, email)", "DTO запроса (displayName, email)");

        private final String key;
        private final String en;
        private final String ru;

        Target(String key, String en, String ru) {
            this.key = key;
            this.en = en;
            this.ru = ru;
        }
    }

    /** What the controller returns. */
    public enum View {
        /** The entity, serialized by Jackson field by field. */
        ENTITY("entity", "the entity", "сущность"),
        /** The entity with {@code @JsonIgnore} on the secret fields known when it was written. */
        JSON_IGNORE("jsonIgnore", "the entity with @JsonIgnore on passwordHash and riskScore",
                "сущность с @JsonIgnore на passwordHash и riskScore"),
        /** A response DTO listing the fields the client may see. */
        DTO("dto", "a response DTO", "DTO ответа");

        private final String key;
        private final String en;
        private final String ru;

        View(String key, String en, String ru) {
            this.key = key;
            this.en = en;
            this.ru = ru;
        }
    }

    /** Fields of the request DTO. */
    private static final Set<String> REQUEST_DTO = Set.of("displayName", "email");
    /** Fields of the response DTO, in output order. */
    private static final List<String> RESPONSE_DTO =
            List.of("id", "displayName", "email", "emailVerified", "creditLimit");
    /** Tomcat's AccessLogValve as reached from the web application's ClassLoader. */
    private static final String VALVE_PATH = "class.module.classLoader.resources.context.parent.pipeline.first.";
    private static final Set<String> VALVE_PROPS = Set.of("pattern", "suffix", "directory", "prefix", "fileDateFormat");

    private static final class Field {
        final String name;
        String value;
        /** client = the client may set it; server = the server decides it; secret = never leaves the server. */
        final String kind;
        /** Carries @JsonIgnore in the JSON_IGNORE view. */
        final boolean jsonIgnore;
        boolean changed;

        Field(String name, String value, String kind, boolean jsonIgnore) {
            this.name = name;
            this.value = value;
            this.kind = kind;
            this.jsonIgnore = jsonIgnore;
        }
    }

    // ------------------------------------------------------------------ config

    private Target target;
    private boolean failOnUnknown;
    private final List<String> allowedFields = new ArrayList<>();
    private final List<String> disallowedFields = new ArrayList<>();
    private String springVersion;
    private int jdk;
    private View view;

    // ------------------------------------------------------------------- state

    private final Map<String, Field> entity = new LinkedHashMap<>();
    private Map<String, Object> request;
    private final List<Map<String, Object>> requestFields = new ArrayList<>();
    private Map<String, Object> response;
    private final Map<String, String> valve = new LinkedHashMap<>();
    private boolean webshell;

    private int requests;
    private int rejected;
    private int massAssigned;
    private int exposed;
    private int stopped;
    private int classLoaderWrites;
    private int webshells;

    private VisualPropertyBinding(boolean secure) {
        target = secure ? Target.DTO : Target.ENTITY;
        failOnUnknown = secure;
        if (secure) {
            allowedFields.addAll(List.of("displayName", "email"));
        }
        springVersion = secure ? "5.3.18" : "5.3.17";
        jdk = 11;
        view = secure ? View.DTO : View.ENTITY;
        put("id", "7", "server", false);
        put("displayName", "alice", "client", false);
        put("email", "alice@example.com", "client", false);
        put("emailVerified", "false", "server", false);
        put("creditLimit", "500", "server", false);
        put("passwordHash", "$2a$10$Xk9...", "secret", true);
        put("riskScore", "82", "secret", true);
        // Added to the entity a year after the @JsonIgnore annotations were written.
        put("mfaSecret", "JBSWY3DPEHPK3PXP", "secret", false);
        for (String p : List.of("directory", "prefix", "suffix", "pattern")) {
            valve.put(p, "");
        }
    }

    private void put(String name, String value, String kind, boolean jsonIgnore) {
        entity.put(name, new Field(name, value, kind, jsonIgnore));
    }

    /**
     * Spring Boot defaults on Spring 5.3.17, JDK 11, Tomcat: controllers take
     * and return the entity, no binder rules, and Boot's ObjectMapper with
     * {@code FAIL_ON_UNKNOWN_PROPERTIES = false}.
     */
    public static VisualPropertyBinding naive() {
        VisualPropertyBinding api = new VisualPropertyBinding(false);
        api.emit("API_SETUP",
                "A customer API on Spring 5.3.17, JDK 11, Tomcat. Controllers bind requests onto the Customer entity and return it; Boot's ObjectMapper ignores unknown JSON keys.",
                "API клиентов на Spring 5.3.17, JDK 11, Tomcat. Контроллеры привязывают запросы к сущности Customer и возвращают её; ObjectMapper из Boot игнорирует неизвестные ключи JSON.",
                List.of());
        return api;
    }

    /**
     * Request and response DTOs, {@code FAIL_ON_UNKNOWN_PROPERTIES = true},
     * {@code setAllowedFields("displayName", "email")} and Spring 5.3.18.
     */
    public static VisualPropertyBinding secure() {
        VisualPropertyBinding api = new VisualPropertyBinding(true);
        api.emit("API_SETUP",
                "A customer API on Spring 5.3.18 with request and response DTOs, FAIL_ON_UNKNOWN_PROPERTIES on and setAllowedFields(\"displayName\", \"email\") in an @InitBinder.",
                "API клиентов на Spring 5.3.18 с DTO запроса и ответа, включённым FAIL_ON_UNKNOWN_PROPERTIES и setAllowedFields(\"displayName\", \"email\") в @InitBinder.",
                List.of());
        return api;
    }

    // ------------------------------------------------------------ configuration

    /** Changes the type of the controller parameter. */
    public VisualPropertyBinding bindTo(Target t) {
        target = t;
        configured("target", "Requests are now bound onto " + t.en + ".",
                "Теперь запросы привязываются к: " + t.ru + ".");
        return this;
    }

    /** Sets Jackson's {@code DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES}. */
    public VisualPropertyBinding failOnUnknownProperties(boolean on) {
        failOnUnknown = on;
        configured("failOnUnknown",
                "spring.jackson.deserialization.fail-on-unknown-properties=" + on
                        + (on ? ": a JSON key the target class does not have fails the request with 400."
                        : ": a JSON key the target class does not have is silently dropped."),
                "spring.jackson.deserialization.fail-on-unknown-properties=" + on
                        + (on ? ": ключ JSON, которого нет в целевом классе, завершает запрос ошибкой 400."
                        : ": ключ JSON, которого нет в целевом классе, молча отбрасывается."));
        return this;
    }

    /** {@code binder.setAllowedFields(...)} in an {@code @InitBinder}: an allowlist of property paths. */
    public VisualPropertyBinding allowedFields(String... patterns) {
        allowedFields.clear();
        allowedFields.addAll(List.of(patterns));
        configured("allowedFields",
                "@InitBinder: binder.setAllowedFields(" + quoted(patterns) + "). Every other form or query parameter is dropped.",
                "@InitBinder: binder.setAllowedFields(" + quoted(patterns) + "). Все остальные параметры формы и запроса отбрасываются.");
        return this;
    }

    /** {@code binder.setDisallowedFields(...)}: a denylist of property paths. */
    public VisualPropertyBinding disallowedFields(String... patterns) {
        disallowedFields.clear();
        disallowedFields.addAll(List.of(patterns));
        configured("disallowedFields",
                "@InitBinder: binder.setDisallowedFields(" + quoted(patterns) + "). Only these patterns are dropped; everything else still binds.",
                "@InitBinder: binder.setDisallowedFields(" + quoted(patterns) + "). Отбрасываются только эти шаблоны; всё остальное по-прежнему привязывается.");
        return this;
    }

    /** Changes the Spring Framework version, e.g. {@code "5.3.18"}. */
    public VisualPropertyBinding springVersion(String version) {
        springVersion = version;
        configured("springVersion",
                "Spring Framework " + version + (patched() ? " — includes the CVE-2022-22965 fix." : " — still vulnerable to CVE-2022-22965."),
                "Spring Framework " + version + (patched() ? " — с исправлением CVE-2022-22965." : " — всё ещё уязвим к CVE-2022-22965."));
        return this;
    }

    /** Changes the Java version the application runs on. */
    public VisualPropertyBinding jdk(int version) {
        jdk = version;
        configured("jdk",
                "The application now runs on JDK " + version + (version >= 9 ? ", which has Class.getModule()." : ", which has no Class.getModule()."),
                "Приложение теперь работает на JDK " + version + (version >= 9 ? ", где есть Class.getModule()." : ", где нет Class.getModule()."));
        return this;
    }

    /** Changes what the controllers return. */
    public VisualPropertyBinding responseView(View v) {
        view = v;
        configured("view", "Controllers now return " + v.en + ".", "Теперь контроллеры возвращают: " + v.ru + ".");
        return this;
    }

    // ---------------------------------------------------------------- requests

    /**
     * {@code PATCH /customers/me} with a JSON body, e.g.
     * {@code patchJson("displayName", "Al", "creditLimit", "1000000")}.
     */
    public void patchJson(String... keyValuePairs) {
        Map<String, String> body = pairs(keyValuePairs);
        begin("PATCH", "/customers/me", "json", body);
        List<String> unknown = new ArrayList<>();
        for (String key : body.keySet()) {
            if (!knownToTarget(key)) {
                unknown.add(key);
            }
        }
        if (failOnUnknown && !unknown.isEmpty()) {
            for (String key : body.keySet()) {
                setVerdict(key, unknown.contains(key) ? "rejected" : "skipped");
            }
            rejected++;
            response = new LinkedHashMap<>();
            response.put("status", 400);
            response.put("fields", List.of());
            print("400 (unknown: " + String.join(", ", unknown) + ")");
            emit("UNKNOWN_FIELD_REJECTED",
                    "Jackson meets " + join(unknown) + ", which " + targetName() + " does not have, and FAIL_ON_UNKNOWN_PROPERTIES"
                            + " is on: UnrecognizedPropertyException, 400. Nothing is bound — not even the legitimate fields — and the probe is visible in the logs.",
                    "Jackson встречает " + join(unknown) + ", которого нет в " + targetName() + ", а FAIL_ON_UNKNOWN_PROPERTIES"
                            + " включён: UnrecognizedPropertyException, 400. Ничего не привязано — даже законные поля, — а попытка видна в логах.",
                    highlights("field:", unknown));
            return;
        }
        List<String> bound = new ArrayList<>();
        List<String> mass = new ArrayList<>();
        for (Map.Entry<String, String> e : body.entrySet()) {
            String key = e.getKey();
            if (unknown.contains(key)) {
                setVerdict(key, "ignored");
            } else {
                assign(key, e.getValue(), bound, mass);
            }
        }
        if (!unknown.isEmpty()) {
            boolean dotted = false;
            for (String k : unknown) {
                dotted |= k.contains(".");
            }
            emit("UNKNOWN_FIELD_IGNORED",
                    targetName() + " has no property " + join(unknown) + ", and FAIL_ON_UNKNOWN_PROPERTIES is off (the Boot default): Jackson drops "
                            + (unknown.size() == 1 ? "it" : "them") + " silently."
                            + (dotted ? " Jackson reads top-level keys and never walks a dotted path, so this is not how Spring4Shell gets in." : ""),
                    "В " + targetName() + " нет свойства " + join(unknown) + ", а FAIL_ON_UNKNOWN_PROPERTIES выключен (по умолчанию в Boot): Jackson молча"
                            + " отбрасывает " + (unknown.size() == 1 ? "его" : "их") + "."
                            + (dotted ? " Jackson читает ключи верхнего уровня и не ходит по путям через точку, поэтому Spring4Shell так не проходит." : ""),
                    highlights("field:", unknown));
        }
        boundAndMass(bound, mass, "Jackson");
        respond();
    }

    /**
     * {@code POST /customers/me} with form or query parameters bound by
     * {@code WebDataBinder}, e.g. {@code postForm("displayName", "Al")}.
     */
    public void postForm(String... nameValuePairs) {
        Map<String, String> params = pairs(nameValuePairs);
        begin("POST", "/customers/me", "form", params);
        List<String> bound = new ArrayList<>();
        List<String> mass = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        List<String> disallowed = new ArrayList<>();
        List<String> blocked = new ArrayList<>();
        List<String> reached = new ArrayList<>();
        String blockReasonEn = "";
        String blockReasonRu = "";
        for (Map.Entry<String, String> e : params.entrySet()) {
            String name = e.getKey();
            if (!allowedFields.isEmpty() && !matchesAny(name, allowedFields)) {
                setVerdict(name, "disallowed");
                disallowed.add(name);
                continue;
            }
            if (matchesAny(name, disallowedFields)) {
                setVerdict(name, "disallowed");
                disallowed.add(name);
                continue;
            }
            int dot = name.indexOf('.');
            String head = dot < 0 ? name : name.substring(0, dot);
            if (head.equalsIgnoreCase("class") && dot > 0) {
                String rest = name.substring(dot + 1);
                if (rest.startsWith("classLoader")) {
                    blocked.add(name);
                    setVerdict(name, "blocked");
                    blockReasonEn = "Spring has refused class.classLoader since CVE-2010-1622 (2010).";
                    blockReasonRu = "Spring запрещает class.classLoader ещё со времён CVE-2010-1622 (2010).";
                } else if (rest.startsWith("module.") && jdk < 9) {
                    blocked.add(name);
                    setVerdict(name, "blocked");
                    blockReasonEn = "JDK " + jdk + " has no Class.getModule(), so the path ends at class.module.";
                    blockReasonRu = "В JDK " + jdk + " нет Class.getModule(), поэтому путь обрывается на class.module.";
                } else if (patched()) {
                    blocked.add(name);
                    setVerdict(name, "blocked");
                    blockReasonEn = "Spring " + springVersion + " lets the binder see only the name of a Class, never its module or ClassLoader.";
                    blockReasonRu = "Spring " + springVersion + " показывает binder'у у объекта Class только имя — ни модуля, ни ClassLoader.";
                } else if (rest.startsWith("module.classLoader")) {
                    setVerdict(name, "classLoader");
                    reached.add(name);
                    classLoaderWrites++;
                    String normalized = "class." + rest;
                    if (normalized.startsWith(VALVE_PATH)) {
                        String prop = normalized.substring(VALVE_PATH.length());
                        if (VALVE_PROPS.contains(prop)) {
                            valve.put(prop, e.getValue());
                        }
                    }
                } else {
                    blocked.add(name);
                    setVerdict(name, "blocked");
                    blockReasonEn = "Class has no writable property there.";
                    blockReasonRu = "У Class там нет записываемого свойства.";
                }
                continue;
            }
            if (dot > 0 || !knownToTarget(name)) {
                setVerdict(name, "ignored");
                ignored.add(name);
                continue;
            }
            assign(name, e.getValue(), bound, mass);
        }
        if (!disallowed.isEmpty()) {
            stopped += disallowed.size();
            String how = allowedFields.isEmpty()
                    ? "they match setDisallowedFields(" + quoted(disallowedFields.toArray(new String[0])) + ")"
                    : "they are not on setAllowedFields(" + quoted(allowedFields.toArray(new String[0])) + ")";
            String howRu = allowedFields.isEmpty()
                    ? "они подходят под setDisallowedFields(" + quoted(disallowedFields.toArray(new String[0])) + ")"
                    : "их нет в setAllowedFields(" + quoted(allowedFields.toArray(new String[0])) + ")";
            emit("FIELD_DISALLOWED",
                    "WebDataBinder drops " + join(disallowed) + " before touching any object: " + how
                            + ". They land in BindingResult.getSuppressedFields(), not in an error.",
                    "WebDataBinder отбрасывает " + join(disallowed) + ", не трогая ни одного объекта: " + howRu
                            + ". Они попадают в BindingResult.getSuppressedFields(), а не в ошибку.",
                    highlights("field:", disallowed));
        }
        if (!blocked.isEmpty()) {
            stopped += blocked.size();
            emit("PROPERTY_PATH_BLOCKED",
                    "The binder cannot walk " + join(blocked) + ": " + blockReasonEn + " The parameter is ignored.",
                    "Binder не может пройти по " + join(blocked) + ": " + blockReasonRu + " Параметр игнорируется.",
                    highlights("field:", blocked));
        }
        if (!ignored.isEmpty()) {
            emit("UNKNOWN_FIELD_IGNORED",
                    targetName() + " has no property " + join(ignored) + ": WebDataBinder ignores unknown fields by default. FAIL_ON_UNKNOWN_PROPERTIES is a Jackson setting and plays no part in form binding.",
                    "В " + targetName() + " нет свойства " + join(ignored) + ": WebDataBinder по умолчанию игнорирует неизвестные поля. FAIL_ON_UNKNOWN_PROPERTIES — настройка Jackson, к привязке формы она отношения не имеет.",
                    highlights("field:", ignored));
        }
        if (!reached.isEmpty()) {
            List<String> hl = highlights("field:", reached);
            hl.add("valve");
            emit("CLASSLOADER_REACHED",
                    "Spring " + springVersion + " on JDK " + jdk + ": every object has getClass(), and since Java 9 a Class has getModule(), whose getClassLoader() the 2010 fix never blocked. "
                            + "The binder walks " + targetName() + " → Class → Module → Tomcat's ClassLoader → AccessLogValve and sets "
                            + reached.size() + " of its properties. Spring4Shell, CVE-2022-22965 — and binding onto a DTO does not help.",
                    "Spring " + springVersion + " на JDK " + jdk + ": у любого объекта есть getClass(), а начиная с Java 9 у Class есть getModule(), чей getClassLoader() исправление 2010 года не закрывало. "
                            + "Binder проходит " + targetName() + " → Class → Module → ClassLoader Tomcat → AccessLogValve и выставляет "
                            + reached.size() + " его свойств(а). Это Spring4Shell, CVE-2022-22965, — и привязка к DTO не помогает.",
                    hl);
        }
        boundAndMass(bound, mass, "WebDataBinder");
        if (!webshell && valve.get("suffix").equals(".jsp") && valve.get("pattern").contains("<%")
                && !valve.get("directory").isEmpty()) {
            webshell = true;
            webshells++;
            String file = valve.get("directory") + "/" + valve.get("prefix") + valve.get("suffix");
            emit("WEBSHELL_WRITTEN",
                    "The access log valve now writes its next line as JSP into " + file
                            + ", inside the served web root. Requesting that file runs it: remote code execution from one form submission.",
                    "Valve журнала доступа теперь пишет следующую строку как JSP в " + file
                            + ", внутри раздаваемого веб-корня. Запрос этого файла выполняет его: удалённое выполнение кода из одной отправки формы.",
                    List.of("valve"));
        }
        respond();
    }

    /** {@code GET /customers/me}. */
    public void getProfile() {
        begin("GET", "/customers/me", "none", new LinkedHashMap<>());
        respond();
    }

    /** Prints and emits the totals of the run. */
    public void report() {
        String line = "audit: requests " + requests + ", rejected " + rejected
                + ", mass-assigned fields " + massAssigned + ", secret fields exposed " + exposed
                + ", parameters stopped by the binder " + stopped
                + ", ClassLoader writes " + classLoaderWrites + ", webshells " + webshells;
        System.out.println(line);
        request = null;
        requestFields.clear();
        response = null;
        emit("BINDING_AUDIT",
                "Audit: " + requests + " request(s), " + massAssigned + " field(s) mass-assigned, " + exposed
                        + " secret field(s) sent to the client, " + stopped + " parameter(s) stopped by the binder, "
                        + webshells + " webshell(s).",
                "Итог: запросов " + requests + ", полей через mass assignment " + massAssigned
                        + ", секретных полей отдано клиенту " + exposed + ", параметров остановлено binder'ом " + stopped
                        + ", веб-шеллов " + webshells + ".",
                List.of());
    }

    // ----------------------------------------------------------------- binding

    private boolean knownToTarget(String name) {
        return target == Target.ENTITY ? entity.containsKey(name) : REQUEST_DTO.contains(name);
    }

    private void assign(String name, String value, List<String> bound, List<String> mass) {
        Field f = entity.get(name);
        if (f.kind.equals("client")) {
            setVerdict(name, "bound");
            bound.add(name);
        } else {
            setVerdict(name, "massAssigned");
            mass.add(name);
            massAssigned++;
        }
        if (!f.value.equals(value)) {
            f.value = value;
            f.changed = true;
        }
    }

    private void boundAndMass(List<String> bound, List<String> mass, String binder) {
        if (!mass.isEmpty()) {
            List<String> hl = highlights("field:", mass);
            hl.addAll(highlights("entity:", mass));
            String unknownNote = failOnUnknown && binder.equals("Jackson")
                    ? " FAIL_ON_UNKNOWN_PROPERTIES is on and did nothing: these keys are not unknown, the entity has them."
                    : "";
            String unknownNoteRu = failOnUnknown && binder.equals("Jackson")
                    ? " FAIL_ON_UNKNOWN_PROPERTIES включён и ничего не сделал: эти ключи не неизвестные, они есть в сущности."
                    : "";
            emit("MASS_ASSIGNMENT",
                    binder + " binds onto the entity, so the client just set " + join(mass)
                            + ", which only the server may decide." + unknownNote,
                    binder + " привязывает к сущности, и клиент только что выставил " + join(mass)
                            + ", которые решает только сервер." + unknownNoteRu,
                    hl);
        }
        if (!bound.isEmpty()) {
            List<String> hl = highlights("field:", bound);
            hl.addAll(highlights("entity:", bound));
            emit("FIELDS_BOUND",
                    binder + " sets " + join(bound) + " — fields the client is meant to edit.",
                    binder + " выставляет " + join(bound) + " — поля, которые клиенту и положено менять.",
                    hl);
        }
    }

    // ---------------------------------------------------------------- response

    private void respond() {
        List<Map<String, Object>> fields = new ArrayList<>();
        List<String> leaked = new ArrayList<>();
        for (Field f : entity.values()) {
            boolean included = switch (view) {
                case ENTITY -> true;
                case JSON_IGNORE -> !f.jsonIgnore;
                case DTO -> RESPONSE_DTO.contains(f.name);
            };
            if (!included) {
                continue;
            }
            boolean leak = f.kind.equals("secret");
            if (leak) {
                leaked.add(f.name);
            }
            Map<String, Object> rf = new LinkedHashMap<>();
            rf.put("field", f.name);
            rf.put("value", f.value);
            rf.put("leaked", leak);
            fields.add(rf);
        }
        response = new LinkedHashMap<>();
        response.put("status", 200);
        response.put("fields", fields);
        exposed += leaked.size();
        print("200" + (leaked.isEmpty() ? "" : ", response leaks: " + String.join(", ", leaked)));
        if (!leaked.isEmpty()) {
            String why = view == View.JSON_IGNORE
                    ? " @JsonIgnore hid the fields someone remembered to annotate; " + join(leaked)
                    + " was added later and leaks by default — a denylist fails open."
                    : " The frontend may never display them, but they are in the HTTP response for anyone with DevTools.";
            String whyRu = view == View.JSON_IGNORE
                    ? " @JsonIgnore спрятал поля, которые не забыли пометить; " + join(leaked)
                    + " добавили позже, и оно утекает по умолчанию — denylist открыт по умолчанию."
                    : " Фронтенд может их и не показывать, но они лежат в HTTP-ответе для любого, у кого есть DevTools.";
            emit("DATA_EXPOSED",
                    "200 with " + view.en + ": Jackson serializes " + fields.size() + " field(s), including " + join(leaked) + "." + why,
                    "200 с ответом «" + view.ru + "»: Jackson сериализует полей: " + fields.size() + ", включая " + join(leaked) + "." + whyRu,
                    highlights("response:", leaked));
        } else {
            emit("RESPONSE_CLEAN",
                    "200 with " + view.en + ": " + fields.size() + " field(s), nothing the client should not see. A new entity field stays private until someone adds it here.",
                    "200 с ответом «" + view.ru + "»: полей " + fields.size() + ", ничего лишнего. Новое поле сущности остаётся закрытым, пока его сюда явно не добавят.",
                    List.of("response"));
        }
    }

    // --------------------------------------------------------------- lifecycle

    private void begin(String method, String path, String channel, Map<String, String> body) {
        requests++;
        for (Field f : entity.values()) {
            f.changed = false;
        }
        response = null;
        requestFields.clear();
        for (Map.Entry<String, String> e : body.entrySet()) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("name", e.getKey());
            f.put("value", e.getValue());
            f.put("verdict", "pending");
            requestFields.add(f);
        }
        request = new LinkedHashMap<>();
        request.put("method", method);
        request.put("path", path);
        request.put("channel", channel);
        String how = switch (channel) {
            case "json" -> " The JSON body goes to Jackson (@RequestBody).";
            case "form" -> " The parameters go to WebDataBinder (@ModelAttribute).";
            default -> "";
        };
        String howRu = switch (channel) {
            case "json" -> " JSON-тело уходит в Jackson (@RequestBody).";
            case "form" -> " Параметры уходят в WebDataBinder (@ModelAttribute).";
            default -> "";
        };
        emit("REQUEST_RECEIVED",
                "alice sends " + method + " " + path + (body.isEmpty() ? "" : " with " + body.size() + " field(s)") + "." + how,
                "alice отправляет " + method + " " + path + (body.isEmpty() ? "" : ", полей: " + body.size()) + "." + howRu,
                List.of("request"));
    }

    private void print(String result) {
        StringBuilder sb = new StringBuilder();
        sb.append(request.get("method")).append(' ').append(request.get("path")).append(" -> ").append(result);
        List<String> mass = new ArrayList<>();
        List<String> loader = new ArrayList<>();
        for (Map<String, Object> f : requestFields) {
            if ("massAssigned".equals(f.get("verdict"))) {
                mass.add((String) f.get("name"));
            }
            if ("classLoader".equals(f.get("verdict"))) {
                loader.add((String) f.get("name"));
            }
        }
        if (!mass.isEmpty()) {
            sb.append("; mass-assigned: ").append(String.join(", ", mass));
        }
        if (!loader.isEmpty()) {
            sb.append("; ClassLoader writes: ").append(loader.size());
        }
        if (webshell) {
            sb.append("; webshell on disk");
        }
        System.out.println(sb);
    }

    private void setVerdict(String name, String verdict) {
        for (Map<String, Object> f : requestFields) {
            if (f.get("name").equals(name)) {
                f.put("verdict", verdict);
            }
        }
    }

    private void configured(String key, String en, String ru) {
        emit("CONFIG_CHANGED", en, ru, List.of("config:" + key));
    }

    // ----------------------------------------------------------------- helpers

    private boolean patched() {
        String[] p = springVersion.split("\\.");
        int major = Integer.parseInt(p[0]);
        int minor = p.length > 1 ? Integer.parseInt(p[1]) : 0;
        int patch = p.length > 2 ? Integer.parseInt(p[2]) : 0;
        if (major != 5) {
            return major > 5;
        }
        if (minor == 3) {
            return patch >= 18;
        }
        if (minor == 2) {
            return patch >= 20;
        }
        return minor > 3;
    }

    private String targetName() {
        return target == Target.ENTITY ? "Customer" : "UpdateProfileRequest";
    }

    /** Spring's PatternMatchUtils.simpleMatch: {@code *} matches any run of characters. */
    static boolean simpleMatch(String pattern, String text) {
        if (!pattern.contains("*")) {
            return pattern.equals(text);
        }
        String[] parts = pattern.split("\\*", -1);
        int pos = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (i == 0) {
                if (!text.startsWith(part)) {
                    return false;
                }
                pos = part.length();
            } else if (i == parts.length - 1) {
                return text.length() - part.length() >= pos && text.endsWith(part);
            } else {
                int at = text.indexOf(part, pos);
                if (at < 0) {
                    return false;
                }
                pos = at + part.length();
            }
        }
        return true;
    }

    private static boolean matchesAny(String name, List<String> patterns) {
        for (String p : patterns) {
            if (simpleMatch(p, name)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, String> pairs(String... kv) {
        if (kv.length % 2 != 0) {
            throw new IllegalArgumentException("Pass name/value pairs, e.g. \"displayName\", \"Al\"");
        }
        Map<String, String> body = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            body.put(kv[i], kv[i + 1]);
        }
        return body;
    }

    private static List<String> highlights(String prefix, List<String> names) {
        List<String> out = new ArrayList<>();
        for (String n : names) {
            out.add(prefix + n);
        }
        return out;
    }

    private static String join(List<String> names) {
        return String.join(", ", names);
    }

    private static String quoted(String... patterns) {
        List<String> out = new ArrayList<>();
        for (String p : patterns) {
            out.add("\"" + p + "\"");
        }
        return String.join(", ", out);
    }

    private void emit(String event, String en, String ru, List<String> highlight) {
        Trace.event(event, en, ru, highlight, snapshot());
    }

    private Map<String, Object> snapshot() {
        Map<String, Object> s = new LinkedHashMap<>();
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("target", target.key);
        c.put("failOnUnknown", failOnUnknown);
        c.put("allowedFields", new ArrayList<>(allowedFields));
        c.put("disallowedFields", new ArrayList<>(disallowedFields));
        c.put("springVersion", springVersion);
        c.put("patched", patched());
        c.put("jdk", jdk);
        c.put("view", view.key);
        s.put("config", c);
        List<Map<String, Object>> fields = new ArrayList<>();
        for (Field f : entity.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", f.name);
            m.put("value", f.value);
            m.put("kind", f.kind);
            m.put("jsonIgnore", f.jsonIgnore);
            m.put("changed", f.changed);
            fields.add(m);
        }
        s.put("entity", fields);
        if (request != null) {
            Map<String, Object> r = new LinkedHashMap<>(request);
            List<Map<String, Object>> rf = new ArrayList<>();
            for (Map<String, Object> f : requestFields) {
                rf.add(new LinkedHashMap<>(f));
            }
            r.put("fields", rf);
            s.put("request", r);
        }
        if (response != null) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("status", response.get("status"));
            List<Map<String, Object>> rf = new ArrayList<>();
            for (Object o : (List<?>) response.get("fields")) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                rf.add(new LinkedHashMap<>(m));
            }
            r.put("fields", rf);
            s.put("response", r);
        }
        Map<String, Object> v = new LinkedHashMap<>(valve);
        v.put("touched", classLoaderWrites > 0);
        v.put("webshell", webshell);
        s.put("valve", v);
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("requests", requests);
        st.put("rejected", rejected);
        st.put("massAssigned", massAssigned);
        st.put("exposed", exposed);
        st.put("stopped", stopped);
        st.put("classLoaderWrites", classLoaderWrites);
        st.put("webshells", webshells);
        s.put("stats", st);
        return s;
    }
}
