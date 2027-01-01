# 3. Use RabbitMQ between the services

## Problem

`order-service` must answer quickly, and `integration-service` works with slow systems. We need something between them that keeps the events safe until they are handled.

## Decision

RabbitMQ, with these rules:

- `order-service` sends to the topic exchange `swift.events`. The routing key is the type of the event, for example `order.received`. It does not know who reads the event.
- Each reader creates its own queue. `integration-service` has `integration.order-received`.
- The queue is a quorum queue. RabbitMQ writes each message to disk before it says "ok".
- A message with broken content goes to `integration.order-received.dead`. So it cannot block the others, and it is not lost.
- The reader decides which message is broken. After every other error, the message goes back to the queue and comes again. RabbitMQ counts these tries, and after 20 of them it moves the message to the dead letter queue.
- So a reader never gives a message back while its own database is down. It keeps the message and waits until the database answers. Then a long failure costs one try, and no good order is stopped.
- An operator sees the messages of all dead letter queues and can send them again (see [decision 12](0012-dead-letters.md)).

## Other options

- **Kafka:** good for a long history of events and many readers. We need a work queue with retries and a place for broken messages, and RabbitMQ has both. It also needs less memory.
- **A direct REST call:** `order-service` would have to wait, and an order would fail when `integration-service` is down.

## Result

- Each service can stop and start alone.
- The settings of an existing queue cannot be changed. That is why the dead letter queue exists from the start.
- When `integration-service` has never run, its queue does not exist. The events then wait in the outbox of `order-service`.
