# 2. Save the event with the order, send it later

## Problem

After an order is saved, `integration-service` must hear about it through RabbitMQ. The database and RabbitMQ are two systems, and no transaction covers both:

- Save first, then send: after a crash between the two steps, the order exists, but nobody hears about it.
- Send first, then save: when the save fails, there is an event for an order that does not exist.

## Decision

The event is a row in the table `outbox`. It is saved in the same transaction as the order, so both exist or none of them.

A job in `order-service` runs every 500 ms:

1. It reads up to 100 waiting events with `FOR UPDATE SKIP LOCKED`. Two copies of the service never take the same rows.
2. It sends them and waits for the answers of RabbitMQ.
3. It marks only the events that arrived in a queue.

RabbitMQ also says "ok" to a message that no queue wants, and then deletes it. So we send with `mandatory`: RabbitMQ returns such a message, and the event stays in the table.

## Other options

- **Send directly after the save:** simple, but a crash or a RabbitMQ problem loses the event.
- **Read the change log of the database (for example with Debezium):** no job that asks again and again, but one more system to run.

## Result

- Orders are accepted while RabbitMQ is down. The events are sent when it is back.
- An event can arrive twice, for example after a crash between steps 2 and 3. It keeps its `eventId`, and every reader must ignore an event that it already knows.
- An event is up to half a second late.
- Sent rows stay in the table. The index has only the waiting rows, so the job stays fast, but old rows need a clean-up one day.
