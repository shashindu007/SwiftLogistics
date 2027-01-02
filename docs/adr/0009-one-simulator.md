# 9. One simulator for three systems

## Problem

The CMS, the WMS and the ROS belong to other companies, and we do not have them. But we must show that the platform works with them, and also when one of them is broken. In the real world, they are three separate systems.

## Decision

One program, `legacy-simulator`, plays all three systems.

- **Each system keeps its own protocol:** SOAP for the CMS, TCP messages for the WMS, and REST for the ROS. `integration-service` talks to them as if they were real, and the contracts are in the folder `contracts`.
- **Each system can be broken alone.** A switch makes it stop, answer slowly, refuse orders, or do the work and lose the answer. While the WMS is down, the CMS and the ROS still work.
- **The three parts do not use each other's data.** They only share the switches.
- **It keeps everything in memory.** After a restart it is empty, and the numbers of packages and stops start at a new value. So an old order never gets the package of a new one.
- **The demo scripts can look into its memory.** They see what each system really has, without our own adapters.

## Other options

- **Three programs:** closer to the real world, but each Java program needs about 200 MB, and the whole platform must fit into 2 GB.
- **Ready tools for false answers, for example WireMock:** good for REST and SOAP, but not for our own TCP protocol, and they do not remember orders. Without a memory, we could not count lost or doubled orders.
- **False adapters inside `integration-service`:** the simplest way, but then nobody tests the protocols, the time limits and the broken connections. Most mistakes are there.

## Result

- One container less to start and to understand for each system.
- A crash of this program stops all three systems together. To break only one, we use the switches.
- A real system can behave in a way that we did not think of. The simulator shows only the failures that we know.
