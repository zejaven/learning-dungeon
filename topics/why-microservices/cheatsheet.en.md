<!-- cheatsheet-source: 1ee279b84e99 -->

## Definitions

- **Microservices** — one product split into small services, each owning a clear business capability and deployed independently.
- **Fault isolation** — failure stays local instead of taking down the rest.
- **Eventual consistency** — services may become consistent later, through controlled messages and retries.
- **Modular monolith** — one deployable application with strong module boundaries.
- **Distributed monolith** — often recreated by shared writes through one database.

## How it works

- **Independent deployment:** release one service without redeploying the whole system; less release coordination between parallel teams.
- **Ownership:** a team owns its service's code, APIs, data, metrics, alerts and incidents.
- **Selective scaling:** only the hot service gets more instances; helps when load is uneven.
- **Isolation tools:** timeouts, retries, circuit breakers, queues, fallbacks.
- **Data boundaries:** other services must not update a service's tables directly.
- **Consistency:** instead of one local ACID transaction, usually messages, sagas, compensation, eventual consistency; **Outbox/Inbox** make delivery reliable.

## Traps and interview questions

- **Why not one monolith?** — when one deployable unit slows teams, and scaling or reliability needs differ.
- **New costs?** — network calls (timeouts, partial failures, duplicates, reordering), harder data consistency, discovery, configuration, monitoring, tracing, log correlation, deployment automation, API versioning.
- **Are unit tests enough?** — no; bugs hide at boundaries: JSON shape, timeouts, versions, duplicate messages.
- **When to avoid?** — small team, young product, moving boundaries, no deployment automation, observability or distributed-systems experience.
- **Always faster?** — no; often slower per request, though they may scale better.
- **A service per table?** — no; split by business capability.
- **Does coupling disappear?** — no; it moves into APIs, events, schemas, deployment order, data contracts.
