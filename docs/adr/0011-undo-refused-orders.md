# 11. A refused order is undone in every system

## Problem

The CMS and the WMS have accepted an order, and then the ROS says no, for example because the address is outside the delivery area. No transaction covers all three systems, so nothing is rolled back by itself. Without more work, the warehouse packs a package that nobody will deliver.

## Decision

Only a clear "no" from a system rejects an order. Every other error is temporary (see [decision 5](0005-retries-in-the-database.md)). After a "no", the saga goes back:

- **The steps are undone in reverse order**, for example ROS, WMS, CMS.
- **The step that was refused is undone too.** An earlier attempt can be saved in the other system, although its answer was lost.
- **An undo asks with the order number, not with the reference.** After a lost answer, we have no reference.
- **An undo can be repeated.** "I do not know this order" and "it is already cancelled" are both good answers.
- **An undo that fails is tried again**, with the same growing delay. After 10 attempts, about 5 minutes, the saga becomes `NEEDS_ATTENTION`, and we stop. Now a system has an order that nobody wants, and a person should know this.
- **An operator can start it again.** `order-service` saves the name of the operator and sends the event `saga.retry.requested`. It has the number of the problem that the operator saw, so a double click or an old request changes nothing.
- **The client sees `REJECTED` and the reason only when everything is undone.** Before that, the order keeps its old status, for example `PROCESSING`.

## Other options

- **Check everything first, then send the order:** a system can still say no later, so we need the undo anyway.
- **Undo all steps at the same time:** faster, but when something goes wrong, it is harder to see where the order still exists.
- **Keep the order and let a person correct it:** good for a wrong address, but it needs a screen and a new order number in some systems.

## Result

- A rejected order is active in no system.
- For a short time, some systems have an order that will be cancelled. The warehouse can already have packed it.
- A very slow system can save an order after we undid it. The comparison of all systems finds such orders (see [decision 14](0014-comparison.md)).
- An operator sees every order that waits or needs attention. The data comes with events, so the list also works while `integration-service` is down. The client only sees that the order is still `PROCESSING`.
