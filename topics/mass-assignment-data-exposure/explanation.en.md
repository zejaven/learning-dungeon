# Mass Assignment, Excessive Data Exposure and Spring4Shell

## The intuition

[Broken access control](topic:broken-access-control) asks three questions on the
server: may this caller use this endpoint, touch this record, and set these
fields. This topic is about the third one, which works at the level of
individual **properties**, and about its mirror image: may this caller **see**
these fields.

OWASP's API Security Top 10 (2023) puts both under **API3: Broken Object
Property Level Authorization (BOPLA)**. It merges two items from the 2019 list:

| 2019 name | Direction | What goes wrong |
|---|---|---|
| API6 **Mass Assignment** | request → object | the client sets fields it should not control |
| API3 **Excessive Data Exposure** | object → response | the client receives fields it should not see |

In Spring, neither of these is a bug in a single line of code. Both come from
the same convenience: the framework copies data between HTTP and your objects
**by property name**, and nothing in that copy knows which properties are
public. Whatever class you bind onto, or return, defines the set of fields.

```mermaid
flowchart LR
  Req["HTTP request"] -->|"@RequestBody: Jackson"| Obj
  Req -->|"@ModelAttribute: WebDataBinder"| Obj
  Obj["controller parameter: entity or DTO?"] --> Svc["service"] --> DB[("Customer entity")]
  DB --> Ret["return value: entity or DTO?"] -->|"Jackson"| Resp["HTTP response"]
```

The two "entity or DTO?" boxes are where every defence in this topic lives.

## Two binders, two sets of rules

Spring MVC has two separate mechanisms that turn a request into an object, and
most confusion about this topic comes from mixing them up:

| | `@RequestBody` | `@ModelAttribute` (or a POJO parameter with no annotation) |
|---|---|---|
| Source | the JSON body | query string and form fields |
| Done by | Jackson `ObjectMapper` | `WebDataBinder` (`BeanWrapper`) |
| Property names | top-level JSON keys, nested JSON objects | **dotted property paths**: `address.city`, `a.b.c` |
| Unknown field | `FAIL_ON_UNKNOWN_PROPERTIES` decides | ignored (`ignoreUnknownFields = true`) |
| Allow/deny lists | none built in | `setAllowedFields` / `setDisallowedFields` in `@InitBinder` |

So `FAIL_ON_UNKNOWN_PROPERTIES` does nothing for form binding, and
`setAllowedFields` does nothing for a JSON body.

## Mass assignment through `@RequestBody`

The profile form shows a display name and an email address. The controller is
written the short way:

```java
@PatchMapping("/customers/me")
Customer update(@RequestBody Customer body, @AuthenticationPrincipal AppUser me) {
    body.setId(me.id());
    return customers.save(body);
}
```

Jackson fills every property of `Customer` that the JSON names:

```json
{ "displayName": "Al", "emailVerified": true, "creditLimit": 1000000 }
```

The client has just verified an address it never received mail at and given
itself a credit limit. The best-known version of this, `"role":"ADMIN"` turning
a user into an administrator, is covered in
[Broken access control](topic:broken-access-control); the mechanism is the same
for every field the server owns: `emailVerified`, `creditLimit`, `status`,
`price`, `ownerId`, `createdAt`, `tenantId`.

The fix is an **allowlist written as a type**: a request DTO with only what a
client may edit, copied onto the entity by hand.

```java
record UpdateProfileRequest(@Size(max = 50) String displayName, @Email String email) {}

@PatchMapping("/customers/me")
CustomerResponse update(@Valid @RequestBody UpdateProfileRequest req,
                        @AuthenticationPrincipal AppUser me) {
    Customer c = customers.findById(me.id()).orElseThrow();
    c.setDisplayName(req.displayName());
    c.changeEmail(req.email());          // resets emailVerified on purpose
    return CustomerResponse.from(c);
}
```

`creditLimit` is not even expressible in this request. Two things quietly undo
it, though:

- **A mapper that copies every same-named property** (`BeanUtils.copyProperties`,
  a MapStruct method mapping a DTO onto the entity "in full", ModelMapper)
  turns the DTO back into a pass-through as soon as someone adds a field to it.
  Map explicitly, or make the mapper fail on unmapped target properties.
- **One DTO for every role.** A user may edit `note`; a support agent may also
  edit `status`. Give them separate request types rather than one with
  "optional" fields and `if`s.

Annotations on the entity — `@JsonIgnore`, `@JsonProperty(access = READ_ONLY)`
on the dangerous fields — also work, but they are a **denylist**: the next field
someone adds to the entity is writable by default. Partial updates make binding
trickier still; see [PUT vs PATCH](topic:put-vs-patch).

## What `FAIL_ON_UNKNOWN_PROPERTIES` really does

`DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES` tells Jackson what to do with
a JSON key that has **no matching property in the target class**. Plain Jackson
defaults to `true`; **Spring Boot's auto-configured `ObjectMapper` sets it to
`false`**, so out of the box unknown keys are dropped silently.

The trap is to treat it as protection against mass assignment:

- Bound onto the **entity**, `creditLimit` is not unknown — `Customer` has it.
  The setting never fires, and the field is assigned. It protects nothing.
- Bound onto a **DTO**, `creditLimit` is unknown, and the setting picks the
  behaviour:
  - `false` (Boot default): dropped silently. Safe, but invisible.
  - `true`: `UnrecognizedPropertyException`, a 400 for the whole request.
    A strict contract: a probe for hidden fields shows up in the logs, and a
    client bug (a typo, a renamed field) fails loudly instead of being ignored.

```properties
spring.jackson.deserialization.fail-on-unknown-properties=true
```

or per class with `@JsonIgnoreProperties(ignoreUnknown = false)`. The price of
`true` is forward compatibility: an older server rejects clients that already
send a newer field. Public APIs often stay lenient; internal ones often go
strict. Either way, **the DTO is the defence**; the flag only decides how loudly
the leftovers are refused.

## `@ModelAttribute` and `WebDataBinder`

Form and query parameters do not go through Jackson. `WebDataBinder` walks
property paths with getters and setters, so `address.city=Oslo` calls
`getAddress().setCity("Oslo")`. With an entity as the target, the same mass
assignment happens:

```java
@PostMapping("/customers/me")
String update(@ModelAttribute Customer form) { ... }   // ?emailVerified=true
```

The binder has its own allowlist, configured per controller or globally:

```java
@ControllerAdvice
class BinderRules {
    @InitBinder
    void allowOnly(WebDataBinder binder) {
        binder.setAllowedFields("displayName", "email");
    }
}
```

Everything else is dropped before any object is touched and recorded in
`BindingResult.getSuppressedFields()`. `setDisallowedFields` is the denylist
variant, with the usual weakness. (Spring 6.1 also offers
`setDeclarativeBinding(true)`, which binds only through a constructor, so only
the parameters the constructor declares.)

Path walking is also what made the next section possible.

## Spring4Shell (CVE-2022-22965)

In March 2022 a remote code execution in Spring MVC and WebFlux was published,
rated CVSS 9.8. It was not a bug in anyone's controller; it was data binding
doing exactly what it was designed to do, one property too far.

**The chain.** Every Java object has `getClass()`. `WebDataBinder` treats it as
a property called `class`, so a parameter named `class.something` walks into the
`Class` object. In 2010, CVE-2010-1622 used `class.classLoader` the same way, and
Spring blocked that one path. Java 9 then added `Class.getModule()`, and
`Module` has `getClassLoader()` — a new road to the same place that the old block
did not cover:

```
class.module.classLoader.resources.context.parent.pipeline.first.pattern=...
```

On **Tomcat**, the web application's `ClassLoader` leads through
`resources.context.parent.pipeline.first` to the `AccessLogValve`, the component
that writes the access log. Its properties are plain setters. The public exploit
set them so that the log file is written:

- `directory` = `webapps/ROOT` — inside the served web root;
- `prefix` + `suffix` = `shell` + `.jsp` — as a JSP page;
- `pattern` = a JSP fragment — what each log line contains.

The next request writes a log line, i.e. a JSP page, and requesting
`/shell.jsp` executes it. Remote code execution from one form submission.

```mermaid
sequenceDiagram
  participant A as Attacker
  participant B as WebDataBinder
  participant O as DTO or any POJO
  participant V as AccessLogValve
  participant T as Tomcat web root
  A->>B: POST class.module.classLoader...pattern=JSP
  B->>O: getClass().getModule().getClassLoader()
  B->>V: resources.context.parent.pipeline.first
  B->>V: setPattern, setSuffix .jsp, setDirectory
  V->>T: next log line is written as shell.jsp
  A->>T: GET /shell.jsp runs the code
```

**Conditions** (all at once): JDK 9+; Spring Framework 5.3.0–5.3.17,
5.2.0–5.2.19 or older; `spring-webmvc` or `spring-webflux`; a handler binding a
POJO from request parameters; and, for the published exploit, deployment as a
**WAR on Tomcat**. An executable Spring Boot jar with embedded Tomcat was not
reachable through this particular valve, but Spring stated the underlying flaw
was more general.

**Why a DTO did not help.** The vulnerable path starts at `getClass()`, which
every object has — entity, DTO, an empty form class. Mass-assignment hygiene was
irrelevant; this was a path-walking problem in the framework.

**What fixed it:**

1. **Upgrade**: Spring Framework 5.3.18 / 5.2.20 (Spring Boot 2.6.6 / 2.5.12).
   The binder now sees only the name properties of a `Class`, never its module,
   class loader or protection domain. Tomcat 10.0.20 / 9.0.62 / 8.5.78 hardened
   the other end too.
2. **Same-day workaround** without an upgrade: a global `@InitBinder`. The
   official one was a denylist,
   `setDisallowedFields("class.*", "Class.*", "*.class.*", "*.Class.*")` — four
   patterns, because the binder also resolves a capitalized `Class` and nested
   objects have `getClass()` as well. A version with only `"class.*"` is bypassed
   by one capital letter.
3. **The robust variant**: `setAllowedFields(...)` per form. An allowlist does
   not care about spellings or about the next gadget path nobody has found yet.
4. **Know what you run**: dependency scanning (OWASP Dependency-Check, Dependabot,
   Snyk) and an SBOM, so "are we affected?" takes minutes, not days.

Do not confuse it with **Log4Shell** (CVE-2021-44228, JNDI lookups in Log4j 2)
or with **CVE-2022-22963**, a SpEL injection in Spring Cloud Function published
the same week. Untrusted data reaching powerful machinery is the common thread
with [injection attacks](topic:injection-attacks).

## Excessive data exposure

The outbound half. A controller that returns the entity:

```java
@GetMapping("/customers/me")
Customer me(@AuthenticationPrincipal AppUser me) {
    return customers.findById(me.id()).orElseThrow();
}
```

Jackson serializes every getter: `passwordHash`, an internal fraud `riskScore`,
the TOTP `mfaSecret`. The UI shows only the name and the email — which is
irrelevant, because the response is visible to anyone with DevTools, a proxy or
`curl`. API3 is precisely the habit of "send everything, let the client
filter". It gets worse with relations: a lazily loaded `orders` collection or
`createdBy` user drags other people's data into the response, and serializing
Hibernate proxies can trigger extra queries
([N+1](topic:hibernate-n-plus-one)) or fail outright.

Fixes, from weakest to strongest:

- **`@JsonIgnore` on secret fields.** A denylist on the entity. It works until
  someone adds `mfaSecret` next year and forgets the annotation.
- **`@JsonView`.** Several views of one class; better, but still opt-out per
  field and easy to get wrong across nested objects.
- **A response DTO**: `record CustomerResponse(long id, String displayName,
  String email, boolean emailVerified, long creditLimit)`. An allowlist: a new
  entity field stays private until someone adds it here on purpose. Different
  audiences get different DTOs (public profile vs own profile vs admin).

Lists deserve the same care: a page of 50 users is 50 times the leak, and
search or autocomplete endpoints often return full objects for a dropdown that
needs a name.

## How to test for it

- **Send fields that must be ignored**: `emailVerified`, `creditLimit`, `id`,
  `ownerId`, and assert they did not change (or that the request got a 400 under
  a strict contract) — for JSON bodies and for form/query parameters.
- **Pin the response shape**: assert the exact set of JSON keys of each response
  (`jsonPath`, a JSON schema, or a snapshot), so a new entity field cannot appear
  in an API by accident.
- **Probe the binder** with `class.module.classLoader` style parameters in a
  security test suite, and keep a dependency scanner in CI.

## 60-second interview answer

> OWASP API3, Broken Object Property Level Authorization, is access control on
> fields, in both directions. Inbound it is mass assignment: Spring copies
> request data onto whatever object the controller takes — Jackson for
> `@RequestBody`, `WebDataBinder` for `@ModelAttribute` — so binding onto the
> entity lets a client set `emailVerified` or `creditLimit`. The fix is a request
> DTO containing only editable fields, mapped explicitly onto the entity.
> `FAIL_ON_UNKNOWN_PROPERTIES` is not that fix: on an entity those fields are
> known; with a DTO it just chooses between Boot's default of silently dropping
> extra keys and a 400. Form binding walks property paths and has its own
> allowlist, `setAllowedFields` in an `@InitBinder`. That path walking is what
> Spring4Shell abused: on JDK 9+, `class.module.classLoader` reached Tomcat's
> `AccessLogValve`, which was reconfigured to write a JSP webshell — a DTO did
> not help because every object has `getClass()`. The fix was Spring 5.3.18, with
> a global `@InitBinder` as the stop-gap, ideally an allowlist rather than
> `class.*`. Outbound it is excessive data exposure: returning the entity sends
> `passwordHash` and internal fields; `@JsonIgnore` is a denylist that misses the
> next field, so I return response DTOs.

## Production relevance

- Mass assignment is one of the cheapest bugs to find for an attacker: read the
  API's own responses, then send those field names back in an update. Excessive
  exposure is what tells them the names in the first place, so the two bugs feed
  each other.
- Request and response DTOs also decouple the API contract from the schema:
  renaming a column no longer breaks clients, and lazy-loading surprises stay
  out of the web layer.
- Spring4Shell showed that "we are on a popular framework" is not a patching
  strategy. Being able to list the versions you run and roll out an upgrade
  within a day is part of security.
- A global `@ControllerAdvice` with `@InitBinder` is the place for binder
  policy; per-controller rules get forgotten in the next controller.
- Exposure also happens outside controllers: error bodies with entity dumps,
  logs of whole request objects, events published with the full entity.

## Common misconceptions

- **"`FAIL_ON_UNKNOWN_PROPERTIES = true` prevents mass assignment."** Only for
  fields the target class does not have. Bound onto the entity, the dangerous
  fields are known and get assigned.
- **"Spring Boot rejects unknown JSON fields."** Boot's `ObjectMapper` sets the
  feature to `false`; unknown keys are dropped silently unless you turn it on.
- **"We use DTOs, so Spring4Shell did not affect us."** The path started at
  `getClass()`, which a DTO has too. Only the upgrade, JDK 8, a non-Tomcat
  deployment for that exploit, or binder rules stopped it.
- **"`setDisallowedFields("class.*")` is enough."** `Class.*` and nested
  `*.class.*` paths bypass it; prefer `setAllowedFields`.
- **"Spring4Shell is Log4Shell in Spring."** Different library, different
  mechanism: data binding reaching a class loader, not a JNDI lookup in a log
  message.
- **"`@JsonIgnore` on `passwordHash` solves data exposure."** It solves it for
  `passwordHash`. The next secret field leaks by default; a response DTO is an
  allowlist.
- **"The frontend does not display it, so it is not exposed."** The HTTP response
  is the exposure; the UI is just one of its readers.
- **"`setAllowedFields` protects my `@RequestBody` endpoints."** It configures
  `WebDataBinder`; Jackson never consults it.
