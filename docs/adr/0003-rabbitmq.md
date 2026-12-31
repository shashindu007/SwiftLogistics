# 3. Use RabbitMQ between the services

## Problem

`order-service` must answer quickly, and `integration-service` works with slow systems. We need something between them that keeps the events safe until they are handled.

## Decision

RabbitMQ, with these rules:

- `order-service` sends to the topic exchange `swift.events`. The routing key is the type of the event, for example `order.received`. It does not know who reads the event.
- Each reader creates its own queue. `integration-service` has `integration.order-received`.
- The queue is a quorum queue. RabbitMQ writes each message to disk before it says "ok".
- A message with broken content goes to `integration.order-received.dead`. So it cannot block the others, and it is not lost.
- `integration-service` decides which message is broken. For every other error, for example when its database is down, the message goes back to the queue and comes again, without a limit. RabbitMQ does not count these tries.

## Other options

- **Kafka:** good for a long history of events and many readers. We need a work queue with retries and a place for broken messages, and RabbitMQ has both. It also needs less memory.
- **A direct REST call:** `order-service` would have to wait, and an order would fail when `integration-service` is down.

## Result

- Each service can stop and start alone.
- The settings of an existing queue cannot be changed. That is why the dead letter queue exists from the start.
- When `integration-service` has never run, its queue does not exist. The events then wait in the outbox of `order-service`.
