# 4. One coordinator runs the saga

## Problem

One order must reach three systems: the CMS, the WMS and the ROS. No transaction covers all three. Each of them can be slow or down, and our own service can crash in the middle.

## Decision

`integration-service` saves a saga for each order, and one class, `SagaRunner`, runs its steps in a fixed order: CMS, WMS, ROS.

- **Each step is saved.** After a crash, the work continues with the first step that is not done.
- **Each request has a key**, for example `ORD-1042-WMS`. The same key always gives the same reference. So a request can be sent again when its answer was lost.
- **A saga is reserved for 30 seconds, and again for each step.** Two copies of the service never work on the same saga. When one copy crashes, another copy takes its sagas after this time.
- **No database transaction is open while another system works.** A slow system would otherwise block our database.
- **Every step is a class with the same interface**, `SagaStep`. The runner does not know which system is behind it.

## Other options

- **No coordinator, each system reacts to events of the one before:** no central class, but nobody can see where an order is, and undoing the steps is hard to follow.
- **A saga framework:** it has many more functions than we need, and it must be learned and operated.
- **All three calls inside the first request:** the client would wait for the slowest system, and the order would fail when one system is down.

## Result

- The tables `saga` and `saga_step` show the state of every order, with the number of attempts and the last error.
- `integration-service` can run in more than one copy.
- An order is confirmed only after all three systems have it. Before that, some systems already know the order and others do not.
- The warehouse can pack a package before the order is confirmed. `integration-service` saves this, but tells `order-service` only after the confirmation. So a client never sees `READY` and later `REJECTED`.
- The steps of one order run one after the other. This is slower than all at once, but easier to undo.
