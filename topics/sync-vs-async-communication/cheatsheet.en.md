<!-- cheatsheet-source: 45368c1ef2f7 -->

## Definitions

- **Synchronous communication** — direct request/response: the caller sends and waits, e.g. an HTTP call between services.
- **Asynchronous communication** — handoff via message, queue, event stream, callback or background job; the sender continues.
- **Time coupling** — both sides must be available at the same moment.
- **Eventual consistency** — work is accepted now, other services catch up later.

## How it works

- **Sync flow:** A calls B, waits, then returns its own result; the answer belongs to the same interaction.
- **Async flow:** A publishes, B receives later and acknowledges; completion shows via another event, status endpoint, notification or polling.
- **Broker** holds work while the consumer is busy or down: less time coupling.
- **Sync failures** surface immediately: timeout, error response, circuit-breaker event.
- **Async failures** go to retries, dead-letter queues, idempotent consumers, alerts.
- **Chains and spikes:** slow C in A→B→C can time out the request; a queue absorbs spikes, so watch **queue depth**.

## Traps and interview questions

- **When sync?** — caller can't proceed without the answer: inventory check before confirming an order, credential validation, immediate reads.
- **When async?** — work can happen after the response: email, reports, search indexing, notifying services of domain events; also spike buffering, availability decoupling.
- **Async tradeoffs?** — delayed result, eventual consistency, duplicates, ordering, retries, monitoring; needs message contracts, versioning, correlation ids, tracing.
- **Sync needs?** — timeouts, retry budgets, circuit breakers, bulkheads, fallbacks.
- **Async is faster?** — no: the caller may respond sooner, total work may finish later.
- **Is sync bad architecture?** — no: often cleanest for immediate reads and decisions.
- **Queue gives exactly-once?** — not automatically; many systems are at-least-once, so tolerate duplicates.
- **Reliable events?** — **Outbox** avoids losing an event after a DB change; **Inbox** deduplicates consumption.
- **Async removes coupling?** — only reduces time coupling; schema, business meaning, ordering expectations and operational contracts remain.
