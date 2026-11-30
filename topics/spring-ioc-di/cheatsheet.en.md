<!-- cheatsheet-source: 1ed573b22bd2 -->

## Definitions

- **Spring** — Java framework and ecosystem for building applications from managed objects.
- **IoC container** — Spring's core, usually `ApplicationContext`: creates objects, wires dependencies, applies lifecycle callbacks and proxies.
- **Inversion of Control (IoC)** — the application hands part of the control flow to a framework.
- **Dependency Injection (DI)** — a collaborator is passed in from outside, not created inside the class; Spring's main way to implement IoC.
- **Bean** — an object registered in and managed by the container.
- **Scope** — controls how bean instances live; most services are **singleton** by default.

## How it works

- **Assembly:** configuration metadata → bean definitions → `ApplicationContext` creates beans, injects dependencies, applies lifecycle and proxies.
- **Registration:** component scanning (`@Component`, `@Service`, `@Repository`, `@Controller`) or `@Bean` factory methods.
- **Constructor injection:** production default; explicit required dependencies, `final` fields, object valid once created.
- **Resolution:** mainly by type; one candidate is injected, several need `@Qualifier`, `@Primary`, bean names, profiles or explicit configuration.
- **Spring Boot:** adds auto-configuration (classpath and property conditions) and starters; same container wiring.
- **Payoff:** construction separated from behavior; unit tests use fakes without starting the application.

## Traps and interview questions

- **IoC = DI?** — no: IoC is the broader idea, DI one way to implement it.
- **Spring is only DI, or just an object factory?** — no: also scopes, lifecycle, configuration, proxies, web, data, transactions and more.
- **Any Java object is a bean?** — no: your own `new` gives a plain object unless you hand it to Spring.
- **Why not field injection?** — hides mandatory dependencies, complicates tests, can leave objects half-initialized.
- **When setter injection?** — optional or replaceable dependencies, never mandatory ones.
- **Singleton means thread-safe?** — no: it is a scope; shared mutable fields can be unsafe.
- **Boot removes the need to know IoC?** — no: same container concepts.
