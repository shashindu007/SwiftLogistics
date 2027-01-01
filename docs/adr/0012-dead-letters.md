# 12. An operator sees every dead letter

## Problem

A message that a service cannot handle goes to a dead letter queue, so it does not block the others. But nobody looks into these queues, and two kinds of messages can be inside:

- **Broken messages**, for example without a required field.
- **Good messages that failed too often**, for example because the database could not save anything. The client has an answer `202`, but the order does not continue.

## Decision

`order-service` reads all dead letter queues and saves each message in the table `dead_letter`. An operator sees the list and sends a message again, or closes it.

- **The reader never gives a message back.** RabbitMQ counts this, and there is no second dead letter queue behind this one, so it would delete the message in the end. The reader keeps the message and tries again until it is saved.
- **The content is saved as bytes.** A broken message can have anything inside, also bytes that are not text.
- **The reason is saved too.** RabbitMQ writes it into the message: `rejected` is a broken message, and `delivery_limit` is one that failed too often.
- **The same message gives only one row.** When it fails again, the row is open again, and a counter shows how often it came.
- **"Send again" waits for RabbitMQ.** When RabbitMQ does not take the message, the row stays open.
- **The operator cannot change the content.** Otherwise nobody knows later what the client really sent.

## Other options

- **Look into the queues with the web page of RabbitMQ:** it has no list for an operator and does not save who did what. It also takes a message and puts it back, only to show it.
- **Send dead letters again automatically:** a broken message would go around forever, and nobody would see it.
- **A table in each service:** the operator would need two lists.

## Result

- A good message continues after the repair, without a programmer.
- Sending a message twice is safe. Each reader knows the events that it already handled.
- A new dead letter queue must be added to the list in `DeadLetterQueues`. Otherwise nobody sees its messages.
- Closing a message does not repair the order behind it. The order stays as it is.
