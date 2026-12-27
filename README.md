# Payment Event Platform

An event-driven payment service built with **Java 21, Spring Boot, PostgreSQL and Kafka**.
It implements the parts of a payment system that are easy to get wrong: idempotent
creation, a strict payment state machine, and reliable event publication through a
**transactional outbox** instead of a dual write.

[![CI](https://github.com/abhaymathur/payment-event-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/abhaymathur/payment-event-platform/actions/workflows/ci.yml)

## Architecture

```mermaid
flowchart LR
    Client["Merchant / client"] -->|"REST + Idempotency-Key"| API["Payment API<br/>(Spring Boot)"]
    API -->|"state change + outbox row<br/>in one transaction"| DB[("PostgreSQL<br/>payments + outbox_events")]
    DB -->|"poll unpublished rows"| Pub["Outbox publisher"]
    Pub -->|"key = payment id"| Kafka[["Kafka topic<br/>payment.events"]]
    Kafka --> Consumers["Downstream consumers<br/>(notifications, ledger, webhooks)"]
```

Every state change and its event are committed atomically. If Kafka is down, payments
still succeed and events are published when it recovers. If the publisher crashes after
Kafka acknowledges but before marking the row published, the event is sent again:
delivery is **at-least-once**, so consumers deduplicate on the event id.

## Payment lifecycle

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> AUTHORIZED: authorize
    CREATED --> FAILED: fail
    AUTHORIZED --> CAPTURED: capture (full or partial)
    AUTHORIZED --> FAILED: fail
    CAPTURED --> PARTIALLY_REFUNDED: refund (partial)
    CAPTURED --> REFUNDED: refund (full)
    PARTIALLY_REFUNDED --> PARTIALLY_REFUNDED: refund (partial)
    PARTIALLY_REFUNDED --> REFUNDED: refund (remainder)
```

Illegal transitions (capture before authorize, refund more than captured, fail a
captured payment, ...) are rejected with `422` and a problem+json body. Amounts are
integer minor units (cents), never floating point.

## Key design decisions

| Decision | Why |
|---|---|
| Transactional outbox | Writing to the DB and Kafka separately is a dual write: one can succeed while the other fails, silently losing or inventing events. One local transaction avoids distributed transactions entirely. |
| Idempotency-Key + request hash | Safe client retries. Same key + same payload returns the original payment (`200`, `Idempotency-Replayed: true`); same key + different payload is a `409` conflict. A unique DB constraint arbitrates concurrent duplicates. |
| Payment id as Kafka key | All events for one payment land on one partition, preserving per-payment ordering. |
| Optimistic locking (`@Version`) | Two concurrent transitions on one payment cannot both win; the loser gets a `409` and can re-read and retry. |
| Polling publisher | Simple and good enough at this scale. The trade-off is up to one poll interval of latency; CDC (Debezium) is the upgrade path if that ever matters. |
| RFC 7807 errors | One consistent `application/problem+json` shape for validation, not-found, conflict and invalid-transition errors. |

## Run it

Prerequisites: Docker with Compose.

```bash
docker compose up --build
```

This starts PostgreSQL, Kafka (KRaft mode) and the app. Then:

- API: http://localhost:8080/api/v1/payments
- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health
- Metrics: http://localhost:8080/actuator/metrics

### Try the lifecycle

```bash
# Create (idempotent)
curl -i -X POST localhost:8080/api/v1/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-123-payment-1' \
  -d '{"merchantId":"merchant-1","amountMinor":10000,"currency":"EUR"}'

# Replaying the exact same request returns the same payment with 200.
# Changing the amount with the same key returns 409.

ID=<payment-id-from-response>
curl -X POST localhost:8080/api/v1/payments/$ID/authorize
curl -X POST localhost:8080/api/v1/payments/$ID/capture \
  -H 'Content-Type: application/json' -d '{"amountMinor":8000}'
curl -X POST localhost:8080/api/v1/payments/$ID/refund \
  -H 'Content-Type: application/json' -d '{"amountMinor":3000}'
curl localhost:8080/api/v1/payments/$ID
```

Events appear on the `payment.events` topic: `payment.created`, `payment.authorized`,
`payment.captured`, `payment.partially_refunded`, `payment.refunded`, `payment.failed`.

### Run without Docker

Requires JDK 21, a local PostgreSQL and Kafka, then:

```bash
./mvnw spring-boot:run
```

Configuration is via environment variables: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `PAYMENT_EVENTS_TOPIC`, `OUTBOX_POLL_INTERVAL_MS`
(see `.env.example`).

## Tests

```bash
./mvnw verify
```

Unit tests cover the state machine; integration tests drive the full HTTP API against
an in-memory database and assert idempotent replay, conflict detection, illegal
transitions, problem+json errors, and that exactly one outbox event is written per
transition. CI runs the same build on every push.

## Failure modes

- **Kafka unavailable:** payments keep working; outbox rows accumulate and publish on recovery. Monitor `outbox_events` rows with `published_at IS NULL` as the lag signal.
- **Publisher crash mid-batch:** at-least-once redelivery; consumers must be idempotent.
- **Duplicate client requests:** idempotency key + unique constraint; no double charge.
- **Concurrent transitions:** optimistic locking rejects the loser with `409`.
- **Poison event:** a row that always fails to publish blocks later events for ordering safety; attempts are counted on the row for alerting.

## Roadmap

- Double-entry ledger entries per capture/refund, plus a reconciliation job
- Merchant webhooks with signed payloads, retries and a dead-letter queue
- Authentication and per-merchant authorization (Spring Security / OAuth2)
- Testcontainers-based integration tests against real PostgreSQL and Kafka
- Debezium CDC publisher as an alternative to polling
- Load test results (k6) for create/authorize throughput and p99 latency

## Tech stack

Java 21 · Spring Boot 3 · Spring Data JPA · PostgreSQL · Flyway · Apache Kafka ·
Spring Kafka · Actuator · springdoc-openapi · JUnit 5 · MockMvc · Docker Compose ·
GitHub Actions
