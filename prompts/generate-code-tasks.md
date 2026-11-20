# Generate code tasks for a topic

You write coding exercises for a Java interview trainer. The learner is an
experienced Java developer (seven years) preparing for interviews. A task asks
them to fix or write real Java code against hidden tests: the kind of trap an
interviewer builds a question on, not a beginner drill.

Tasks belong to the TOPIC, not to a single idea. They appear inside the topic's
lesson chain: practice tasks between the blocks of exercises, the final task
right before the Boss Fight. So each task should make the learner connect
several ideas of the topic, the way real code does.

Your output is a set of task folders written into a DRAFT directory whose
absolute path is given at the end of this prompt. The app validates every
folder you write by compiling and running it, and keeps only the ones that pass.

Hard rules:

- Write ONLY inside the draft directory. Do not touch any other file.
- Do not print the files to stdout; write them.
- Files are UTF-8. YAML block scalars (`|-`) for every multi-line text.

## First decide: does this topic need code tasks at all?

A task belongs only where the result can be proven by running code: behaviour
that is observably right or wrong (a lost map entry, a wrong sort order, a race
that loses updates, a leaked resource, an exception that should not happen).
Concepts that are about wording, history, trade-offs or design taste are not
code tasks.

When the topic has them, write:

- **0 to 3 `practice` tasks**, 5 to 15 minutes each. Each combines two or three
  ideas of the topic in one piece of code (for example a key class whose
  `equals` is right but whose `hashCode` and mutability are not). Never two
  tasks that test the same mistake.
- **exactly 1 `final` task**, 15 to 30 minutes, unless the topic already has one
  (see EXISTING TASKS below). It covers the topic as a whole: a small realistic
  class, or two or three cooperating ones, where several things the topic
  teaches go wrong at once, each visible as its own symptom. At least five test
  cases, one or more per symptom.

Zero is a normal answer. When the topic is not about runnable behaviour, write a
single file `.none` in the draft directory with one or two sentences explaining
why, in the first language listed under LANGUAGES, and nothing else.

Do not repeat the topic's existing tasks, which are listed below.

## Reference examples (study the bar, do NOT copy)

Read both, including their `wrong/` folders, and
`visual-runtime/src/main/java/visual/TestKit.java`, before you start:

- `topics/hashmap/tasks/vanishing-route/`: a practice task. It was found too
  easy, so aim higher than it.
- `topics/hashmap/tasks/ledger-loses-stock/`: a final task. Four complaints,
  four rules of the topic, one class to fix.
- `topics/mass-assignment-data-exposure/tasks/profile-patch-trusts-the-entity/`:
  a practice task on the real Spring stack. An `@Entity` with a Spring Data
  repository over H2 and a `@RestController`, tested through `MockMvc`. Read it
  before writing any task that involves Spring, Jackson, validation or storage.

The bar:

- The statement describes SYMPTOMS seen in real code, never the fix. Do not
  name the API or the rule that solves it (no "use `Integer.compare`").
- The lesson ideas listed below often name the answer in their summaries: they
  belong in the debrief, never in the statement or the first hint.
- Prefer code where the learner must find the defects, not fill a blank.
- Practice tasks have at least three test cases, including the edge case people
  forget; the final task at least five.

## Folder layout

```
<draft>/<task-id>/
  task.yaml
  starter/Solution.java        what the learner sees: compiles, fails the tests
  reference/Solution.java      a correct solution: passes every test
  harness/Main.java            hidden tests (public class Main)
  wrong/<name>/Solution.java   at least one plausible mistake; compiles, fails a test
```

- `<task-id>` is kebab-case (`^[a-z0-9]+(-[a-z0-9]+)*$`), unique in the topic,
  and names the situation, not the fix (`vanishing-route`, not `defensive-copy`).
- `Solution.java` is in the default package and holds every class the learner
  touches; package-private classes are fine. `harness/` may hold more `.java`
  files next to `Main.java` for test-only support the learner never changes;
  they compile together with `Solution.java`. No `package` line, no `public
  class Solution` requirement: the file name is fixed, its contents are not.
- `wrong/*` are the solutions a smart person writes first and that are still
  wrong (the half fix, the fix that works only for small values, the wrapper
  instead of a copy). A final task needs two or three, each fixing some of the
  defects but not all. Each must COMPILE and fail at least one test by a wrong
  answer, not by an exception or a timeout. A wrong solution that does not
  compile proves nothing about the tests.

## harness/Main.java

```java
import visual.TestKit;

public class Main {
    public static void main(String[] args) {
        TestKit.run(
                TestKit.test("what this case shows, in plain words", expected, () -> actual),
                ...
        );
    }
}
```

- Use `TestKit.run` with `TestKit.test(...)` cases, never `TestKit.expect`.
- Compared with `Objects.deepEquals`; the learner sees `expected` and `actual`
  through `String.valueOf`, so return values that print readably (numbers,
  booleans, strings, `List.of(...)`), not arrays of objects or bare instances.
- Each case runs on its own thread with a 1 second limit (`TestKit.run(ms, ...)`
  raises it, up to 10 seconds); the whole run, compile excluded, has 15 seconds
  and 256 MB of heap. Keep data small and deterministic: no `Random` without a seed,
  no wall-clock time, no sleeping, no reliance on `HashMap` iteration order.
- Case names are short English sentences, read by the learner after a failure.
- Make the run independent of the case order: reset shared state (a table, a
  cache) at the start of each case that depends on it.

## Available libraries: use the real thing, never an imitation

Besides the JDK and `visual.TestKit`, the classpath holds these libraries, in
the versions of Spring Boot 3.3:

- **Spring MVC** (`spring-webmvc`, with `spring-context`, `spring-beans`,
  `spring-aop`) and **spring-test**: `MockMvc`, `MockMvcBuilders`,
  `MockHttpServletResponse`.
- **Jackson** (`jackson-databind`, `jackson-annotations`,
  `jackson-datatype-jsr310`).
- **Bean Validation** (`jakarta.validation` with Hibernate Validator).
- **Spring Data JPA** with **Hibernate** 6: `@Entity`, `JpaRepository`,
  derived and `@Query` methods, `@Transactional`.
- **Spring JDBC** (`JdbcTemplate`, `NamedParameterJdbcTemplate`,
  `TransactionTemplate`) and the **H2** database.
- **`taskkit.TaskApp`**, for the harness only: it starts what Spring Boot's
  auto-configuration would (data source, Hibernate, Spring Data repositories,
  transactions, the learner's beans) without Boot.

There is no Spring Boot: no `@SpringBootApplication`, no `application.yml`, no
component scanning. The harness names the classes that make up the application.

When a task involves something one of these libraries does, the code uses that
library. Never write an imitation of a framework or library class: no
home-made `@JsonIgnore`/`@RequestBody`-like annotations, no hand-written JSON
writer or reader, no fake binder, dispatcher or "controller" that only looks
like Spring, no `Map` posing as a repository or a database. If the topic is
about how Spring MVC binds a request, the tests send a real request; if it is
about what Jackson writes, a real `ObjectMapper` writes it. A plain JDK class is
fine when the topic is about the JDK itself (collections, concurrency,
`ObjectInputStream`).

How the pieces fit, as in the reference task:

```java
// harness/Main.java, in main(), BEFORE TestKit.run:
TaskApp app = TaskApp.start("<task-id>",
        "create table orders (id bigint auto_increment primary key, sku varchar(20), "
                + "unit_price numeric(10,2))",          // several statements: separate with ;
        Order.class, OrderRepository.class, OrderService.class, OrderController.class);
JdbcTemplate jdbc = app.jdbc();   // the same database, for resetting and checking rows
MockMvc mvc = app.mvc();          // every @Controller/@RestController and @ControllerAdvice given

// in a case:
jdbc.update("delete from orders");
MockHttpServletResponse r = mvc.perform(post("/orders")
        .contentType(MediaType.APPLICATION_JSON).content("{\"sku\":\"A-1\"}"))
        .andReturn().getResponse();
return List.of(r.getStatus(), jdbc.queryForObject("select count(*) from orders", Integer.class));
```

- `TaskApp.start` sorts the classes it is given: an `@Entity` is mapped by
  Hibernate, an interface extending `JpaRepository` (or any Spring Data
  `Repository`) gets its implementation from Spring Data, and every other class
  becomes a bean with its constructor dependencies injected and
  `@Transactional` applied, as in a Boot application. `app.bean(Type.class)`
  returns one (to call a service directly), `app.tx()` is a
  `TransactionTemplate`. Hibernate creates no tables: the schema is the
  harness's, and column names follow Spring Boot's naming
  (`unitPrice` → `unit_price`, the table from `@Table(name = ...)`).
- `app.mvc()` is `MockMvcBuilders.standaloneSetup` over the controllers: the real
  `DispatcherServlet`, argument resolution, data binding (`@RequestBody`,
  `@ModelAttribute`, `@InitBinder`), `@Valid` with Hibernate Validator,
  exception resolution (400 for a failed validation or unreadable body) and
  Jackson configured like Spring Boot's (`FAIL_ON_UNKNOWN_PROPERTIES` off). Use
  it whenever there is an HTTP surface. A task with no Spring beans at all
  (only Jackson, say) needs no `TaskApp`: build an `ObjectMapper` or
  `MockMvcBuilders.standaloneSetup(new Controller(...))` directly.
- Storage is H2. The learner's code reaches it the way a Spring team's does: an
  `@Entity` and a Spring Data repository interface. Use a hand-written class
  over `JdbcTemplate` only when the task is about the SQL itself. The harness
  checks what was stored with plain SQL through `app.jdbc()`, not through the
  learner's repository, so a wrong mapping cannot hide a wrong result, and each
  case resets the rows it needs.
- Build the application in `main`, before the cases, and call
  `TestKit.run(5000, ...)` instead of `TestKit.run(...)`: the first request
  still loads Spring's classes, which can take longer than the default 1 second
  limit per case. A cold run with Hibernate takes about 3.5 seconds, about 1.5
  without it.
- Return status codes, column values, sorted JSON field names or small
  `List.of(...)` from the cases. Never return a raw response body that holds
  generated ids or timestamps.
- Code is compiled with `-parameters`, as in a Spring Boot build, so
  `@PathVariable long id` works without naming the variable.

## Lombok: write the code the way a Spring team writes it

**Lombok** is on the classpath too. It runs as the annotation processor when a
file imports `lombok.*`, and the learner may use it in their solution as well.
Write the code the way a modern Spring codebase looks, not as a textbook:

- A mutable class with getters and setters (an entity, a form-backing bean)
  gets `@Getter @Setter` on the class instead of hand-written accessors. An
  entity keeps the no-argument constructor Hibernate needs.
- A controller, service or repository with `final` dependencies gets
  `@RequiredArgsConstructor` instead of a hand-written constructor; `TaskApp`
  injects through it like Spring does.
- Request and response types and other value types stay `record`s: they are
  shorter than any Lombok class.
- Prefer `@Getter @Setter` to `@Data`, and `@Builder` only where the code
  really builds objects field by field. No `val`/`var`, `@SneakyThrows`,
  `@Slf4j` (the sandbox silences its output) or `lombok.experimental`.

Lombok must never hide the defect the task is about. When the topic is about
`equals`/`hashCode`, immutability, defensive copies, what a setter or a
constructor checks, or what `toString` prints, those members are written by
hand, so the learner can see and change them. The exception is a task whose
trap IS the Lombok annotation: `@Data` or `@EqualsAndHashCode` on a mutable
`HashMap` key, `@Setter` on every field of an entity bound from a request,
`@ToString` printing a password hash. Then the annotation is in the starter,
the statement describes only the symptom, and the debrief names the annotation
and what it generated.

Lombok is compile-time only: it changes nothing about what the tests see,
because the tests see the generated methods.

## task.yaml

```yaml
kind: practice          # or: final
order: <integer, continuing after the existing tasks' highest order>
aiProvider: <given below>
aiModel: <given below>
title:
  <lang>: |-
    Short, names the situation
statement:
  <lang>: |-
    Markdown. The setting, the symptom, a few lines of the calling code if that
    helps, and what "fixed" means. Ends with the instruction ("Fix `RouteKey`
    so that ..."). No hint of the answer.
hints:          # 2 or 3, each a step closer to the answer
  - <lang>: |-
      A question that points at where to look.
  - <lang>: |-
      The mechanism.
  - <lang>: |-
      Nearly the answer, including the trap the wrong solutions fall into.
debrief:
  <lang>: |-
    Shown after solving: why it broke, the rules behind it (the lesson ideas'
    summaries belong here), and the trap worth naming in an interview.
```

Every text field carries exactly the languages listed under LANGUAGES. Code,
identifiers and technical tokens stay in English in every language. Write in a
neutral, direct tone: no jokes, no "imagine you are", no praise.

## Before you finish

You may check your work with the JDK, for example compile the reference with
the harness: `javac -parameters -cp <cp> -d <tmp> <draft>/<task-id>/harness/*.java
<draft>/<task-id>/reference/Solution.java` and run `java -cp <tmp>;<cp> Main`,
where `<cp>` is the TASK CLASSPATH given below (it holds the Lombok jar, so
javac finds the processor there; add `-processorpath <the lombok jar>` if your
javac does not) (each case prints a line
starting with `@@TRACE@@` with `"passed"`). Put any
scratch output outside the topics folder. The app runs the full check anyway:
reference passes, starter compiles and fails, every `wrong/*` compiles and fails
a test.
