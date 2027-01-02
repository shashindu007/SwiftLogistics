# Measured results

All numbers come from one laptop, and everything ran on it: the load test, the three programs, PostgreSQL, RabbitMQ and Caddy. So they say "on this laptop", and nothing about a real server.

**Computer:** 13th Gen Intel(R) Core(TM) i5-1335U, 8 GB of memory, Windows 11. Docker has 4 processors and 2 GB of memory.

## Load test

`load-tests/run.sh` sends 50 orders per second through Caddy with HTTPS, from 50 clients. Then it waits for the last order and compares all systems.

Measured on 2027-01-02:

| | Target | Full test | Short run right after the start |
|---|---|---|---|
| Length | 2 minutes | 2 minutes | 10 seconds |
| Orders accepted | All | 6,001 of 6,001 | 500 of 500 |
| 95% of the answers are faster than | 300 ms | 152 ms | **496 ms** |
| Half of the answers are faster than | | 28 ms | 111 ms |
| Slowest answer | | 918 ms | 692 ms |
| Lost or doubled orders | 0 | 0 | 0 |
| Last order confirmed after the end of the load | | 179 seconds | 34 seconds |
| Memory of all containers, with the load test itself | 2 GB | 1,001 MB | |

Before the full test, one short run warmed up the programs. Java becomes faster while it works. Right after the start, the answers are slower than the target.

### The weak points

The programs save the time of each step, so the database shows where an order waits. In the full test:

| Part | Result | Needed for 50 orders per second |
|---|---|---|
| Outbox of `integration-service` | 160 events per second. An event waited 58 seconds on average, and 131 seconds at most | 400 events, because each order makes 8 |
| Order workflow in `integration-service` | 36 orders per second | 50 orders |
| Outbox of `order-service` | An event waited 0.3 seconds on average | |

So the first limit is the outbox of `integration-service`: it sends at most 100 events and then pauses for half a second. This makes the status late, but not the answer to the client, because the answer needs only the database of `order-service`.

## Failure demo

`demo/failure-demo.sh` stops the warehouse system, sends 100 orders and starts it again. Measured on 2027-01-02.

| | Target | Result |
|---|---|---|
| Lost or doubled orders | 0 | 0 |
| Last order confirmed after a failure of 3 minutes | 1 minute | 56 seconds |
| Memory of all six containers | 2 GB | 882 MB |
