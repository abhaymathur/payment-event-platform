# ADR 001: Transactional outbox for event publication

## Context

A payment state change must be stored in PostgreSQL and announced on Kafka.
Writing to both systems directly is a dual write: if the process crashes between
the two, either the payment changed but no event exists (downstream systems never
learn about it) or an event exists for a change that rolled back. Kafka and
PostgreSQL cannot share one atomic transaction without XA, which neither side
supports well.

## Decision

Write the event into an `outbox_events` table in the same local transaction as the
payment change. A background publisher polls unpublished rows in creation order,
sends each to Kafka with the payment id as the message key, and marks the row
published after Kafka acknowledges.

## Consequences

- An event exists if and only if the state change committed. No lost events.
- Delivery is at-least-once: a crash after Kafka ack but before marking the row
  published causes redelivery, so consumers must deduplicate on the event id.
- Publication latency is bounded by the poll interval (default 1s).
- The outbox table needs monitoring (unpublished row count/age) and periodic
  cleanup of old published rows.
- If latency or throughput requirements outgrow polling, replace the publisher
  with Debezium CDC reading the same table; producers and consumers do not change.
