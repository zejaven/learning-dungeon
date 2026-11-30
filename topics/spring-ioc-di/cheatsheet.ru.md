<!-- cheatsheet-source: aee473c96c1f -->

## Определения

- **Spring** — Java framework и ecosystem для сборки приложений из управляемых объектов.
- **IoC container** — центр Spring, обычно `ApplicationContext`: создаёт объекты, связывает зависимости, применяет lifecycle callbacks и proxies.
- **Inversion of Control (IoC)** — приложение отдаёт часть управления framework.
- **Dependency Injection (DI)** — collaborator передают снаружи, а не создают внутри класса; главный способ реализации IoC в Spring.
- **Bean** — объект, зарегистрированный и управляемый container.
- **Scope** — определяет, как живут экземпляры bean; большинство сервисов по умолчанию **singleton**.

## Как работает

- **Сборка:** configuration metadata → bean definitions → `ApplicationContext` создаёт beans, внедряет зависимости, применяет lifecycle и proxies.
- **Регистрация:** component scanning (`@Component`, `@Service`, `@Repository`, `@Controller`) или factory methods с `@Bean`.
- **Constructor injection:** production-default; обязательные зависимости видны, поля `final`, объект валиден сразу после создания.
- **Выбор зависимости:** в основном по типу; один кандидат внедряется, при нескольких нужны `@Qualifier`, `@Primary`, имена beans, profiles или явная configuration.
- **Spring Boot:** добавляет auto-configuration (условия classpath и properties) и starters; это тот же container wiring.
- **Выгода:** создание отделено от поведения; тесты используют fakes без запуска всего приложения.

## Ловушки и вопросы

- **IoC и DI одно и то же?** — нет: IoC шире, DI — один из способов реализации.
- **Spring — только DI или просто factory?** — нет: ещё scopes, lifecycle, configuration, proxies, web, data access, transactions и другое.
- **Любой Java object — bean?** — нет: созданный вами через `new` остаётся обычным объектом, пока не передан Spring.
- **Чем плох field injection?** — скрывает обязательные зависимости, усложняет тесты, возможна полуинициализация.
- **Когда setter injection?** — для optional или заменяемых зависимостей, не для обязательных.
- **Singleton значит thread-safe?** — нет: это scope; общее mutable поле может быть unsafe.
- **Boot отменяет знание IoC?** — нет: container concepts те же.
