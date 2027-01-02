# 14. Compare the orders of all systems

## Problem

We promise that no order is lost. The saga is only our own view, so a mistake in it hides itself. Three problems are invisible:

- A confirmed order is missing in another system.
- A rejected order is still active, for example because a very slow system saved it after we undid it.
- Nobody works on an order, for example after an operator closed its dead letter.

## Decision

Two comparisons, and the second one does not trust the first one:

- **`GET /actuator/comparison?since=` in `integration-service`** asks the CMS, the WMS and the ROS about each finished order, through the same adapters as the saga. It also works with the real systems.
- **`demo/compare.sh`** compares what the clients see in the database of `order-service` with the memory of the simulator. It does not use our adapters. It also finds orders without a saga, and orders in another system that we do not know.

The rules:

- **The comparison only shows, it does not repair.** An automatic repair could cancel good orders when the comparison itself has a mistake.
- **"No difference" and "we do not know" are different answers.** When a system does not answer, or an order is not finished, the result is `UNKNOWN`.
- **We compare order numbers, not counts.** One lost order and one extra order have the right count together.
- **An order that still waits in the outbox or in RabbitMQ is not lost.** It is only not finished.

## Other options

- **Trust the saga:** it is simple, but a mistake in our own code stays invisible.
- **Compare only the counts:** faster, but two mistakes can hide each other, and nobody knows which order is wrong.
- **Each system sends us a list of its orders:** fewer requests, but the CMS, the WMS and the ROS do not offer this.

## Result

- One command shows if an order is lost, doubled or still active after a refusal. Its exit code can be used in tests.
- One question for each order and each system takes time. So a comparison needs a start time.
- Somebody must start the comparison. Nothing starts it regularly yet.
- The address has no login, so its answer has only order numbers. Port 8081 must not be public.
