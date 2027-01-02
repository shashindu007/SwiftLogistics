# 13. Routes are planned in the background

## Problem

Packed orders wait in the warehouse, and an operator wants one route for each driver. Only the ROS can plan routes. It can be slow or down, and it can refuse the request. Two operators can plan at the same moment, and then an order must not be on two routes.

## Decision

Planning works like an order: save first, then talk to the other system in the background.

- **`POST /routes/plan` answers `202` at once.** One transaction saves the plan, one empty route for each driver, the reserved orders and the event `route.plan.requested`.
- **`integration-service` asks the ROS** and sends the event `route.planned` or `route.plan.failed`. Then `order-service` saves the stops.
- **An order belongs to one plan.** The plan takes its orders with `SKIP LOCKED`, so a second plan at the same moment gets other orders. The primary key of `route_stop` is the order, so the database refuses a second route.
- **After the answer, each order is on one route, or it waits again.** An order waits again when it fits in no vehicle, and when the ROS refuses the plan.
- **Only an open plan can be finished.** So an answer that comes twice changes nothing.
- **While the ROS is down, `integration-service` keeps the event and tries again**, with the same growing delay as for orders. The event has its own queue, so new orders do not wait behind it.
- **`integration-service` saves nothing about a plan.** Planning only calculates and changes nothing in the ROS. After a crash, RabbitMQ still has the event, and the plan is made again.
- **An order that the ROS does not know does not stop the others.** The ROS refuses the whole request, but it names all unknown stops. We ask again without them. These orders get a mark for the operator and are not planned again.

An urgent order can still join a route that is already planned, in the same way:

- **Only this one route is planned again**, with its open stops and the new order. It starts at the last finished stop, or at the warehouse. Finished stops never move, also when the driver finishes one while the ROS is planning.
- **All or nothing.** When the vehicle cannot take the order, or the ROS refuses, the route stays as it was. So no driver loses an order because of an urgent one.
- **A route has one open plan at most.** A second urgent order at the same moment gets `409`, and the operator tries again a moment later.

## Other options

- **Wait for the ROS in the request of the operator:** less code, but the page hangs when the ROS is slow, and the plan is lost when it is down.
- **Calculate the routes in `order-service`:** no other system is needed, but the company already pays for the ROS.
- **A table for vehicles:** a vehicle is only "this driver, with so much weight, on this day". The route already has this, so its id is also the id of the vehicle for the ROS.

## Result

- An operator can plan while the ROS is down. The routes come later.
- One plan has at most 1,000 orders and 100 drivers, the limits of the ROS. Urgent orders come first, then the oldest. The other orders wait for the next plan.
- While one plan waits for the ROS, the next plans wait too. They need the same system.
- The ROS measures on straight lines, and its method is good but not perfect. The best route needs far too much time with many stops.
- After an urgent order, the distance of a route is only the part that is still open.
- The way back to the warehouse is not planned.
- The events of a plan have no order id, because a plan belongs to many orders.
