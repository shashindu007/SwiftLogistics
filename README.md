# SwiftLogistics

A delivery platform that connects three different systems. A client sends one order, and the platform passes it to all of them, even if one system is down for a while.

![The operator plans the routes of the drivers](docs/images/operator.jpg)

**No order is lost, even when a system is down.** The [failure demo](#failure-demo) shows it:

1. The warehouse system stops, and 100 orders come in. All of them are accepted.
2. The warehouse system starts again, and the waiting orders continue by themselves.
3. The warehouse has exactly 100 packages. No order is lost, and no order is there twice.

## Overview

Swift Logistics delivers parcels for online shops in Sri Lanka. Its work depends on three systems that cannot talk to each other:

| System | Job | Protocol |
|---|---|---|
| Client Management System (CMS) | Contracts, billing and orders | SOAP / XML |
| Warehouse Management System (WMS) | Packages in the warehouse | Own protocol over TCP/IP |
| Route Optimisation System (ROS) | Best delivery routes | REST / JSON |

SwiftLogistics is the middleware between them. It translates between the three protocols, processes orders in the background and shows the progress live.

## Main features

**Client portal**
- Register, log in and submit orders
- Follow each order live, from the warehouse to the door
- See the proof of delivery

**Driver page**
- See today's deliveries in the best order
- Get live alerts for route changes and urgent deliveries
- Mark a package as delivered or failed, with a reason
- Add a photo or signature as proof of delivery

**Operator screen**
- Plan routes and assign drivers
- See every step of an order in all three systems
- Restart an order that is stuck

**Reliability**
- An order waits and continues later when a system is down
- Finished steps are undone when a system refuses an order
- The same request sent twice creates only one order

## Screenshots

| Client: the order and its history | Driver: the next stop, on a phone |
|---|---|
| <img src="docs/images/client.png" alt="An order with its history and the signature of the recipient" width="520"> | <img src="docs/images/driver.png" alt="The next stop of a driver" width="260"> |

All names and addresses in the pictures are invented.

## Architecture

```mermaid
flowchart TB
  client([Client]) --> caddy
  driver([Driver]) --> caddy
  operator([Operator]) --> caddy
  caddy["Caddy<br/>HTTPS and React website"]
  orders["order-service<br/>accounts, orders, deliveries,<br/>live updates"]
  mq{{"RabbitMQ<br/>events"}}
  integ["integration-service<br/>order workflow and<br/>three adapters"]
  db1[("orders<br/>database")]
  db2[("integration<br/>database")]
  cms["CMS<br/>SOAP / XML"]
  wms["WMS<br/>TCP/IP"]
  ros["ROS<br/>REST / JSON"]

  caddy --> orders
  orders --> db1
  orders <--> mq
  mq <--> integ
  integ --> db2
  integ --> cms
  integ <--> wms
  integ --> ros

  classDef external stroke-dasharray: 5 5
  class cms,wms,ros external
```

The dashed boxes are external systems. They are simulated in this project.

### How an order works

1. The client submits an order. `order-service` saves it and answers at once.
2. An event goes to `integration-service` through RabbitMQ.
3. `integration-service` creates the order in the CMS, registers the package in the WMS and adds the stop to the ROS.
4. Each step is saved, so the work can continue after a failure.
5. The client, driver and operator see the changes live.

### Main patterns

- **Saga:** one order changes three systems, and each step can be undone
- **Transactional outbox:** an order and its event are saved together
- **Idempotent consumer:** a repeated message has no second effect
- **Adapter:** one adapter for each protocol

## Tech stack

| Area | Technology |
|---|---|
| Backend | Java, Spring Boot |
| Messaging | RabbitMQ |
| Database | PostgreSQL |
| Frontend | React, TypeScript, Tailwind CSS |
| Integration | SOAP, REST, TCP sockets |
| Testing | JUnit, Testcontainers, Vitest, k6 |
| DevOps | Docker Compose, GitHub Actions, Caddy |

## How to run

Copy `.env.example` to `.env` and change every password. On Windows, use `.\mvnw.cmd` in place of `./mvnw`.

### The full system

You need Docker with 2 GB of memory, and Java. The version of Java is in [pom.xml](pom.xml).

```bash
./mvnw package -DskipTests
docker compose --profile app up -d --build --wait
```

Open `https://localhost`. The browser shows a warning, because on your own computer, Caddy makes the certificate itself. This is normal. To log in as the operator, use the email and the password from `.env`.

If another program already uses the ports 80 and 443, change `HTTP_PORT` and `HTTPS_PORT` in `.env`, for example to 8000 and 8443. Then open `https://localhost:8443`. To stop everything, use `docker compose --profile app stop`.

### Try it

Each browser keeps only one login. So use a private window or another browser for the second person.

1. Write `DEMO_ENABLED=true` into `.env` before you start the system. Then the operator gets a page that can break the three systems, and a button that plays the loading of a vehicle.
2. Create a client account and send an order. After some seconds, it is ready.
3. Log in as the operator. On the page "Routes", create a driver, plan the routes, and load the vehicle.
4. Log in as the driver, take a photo or a signature, and deliver the package.
5. The client sees the delivery at once, without a refresh.

### For development

You need Java, Docker and Node.js.

1. Start PostgreSQL and RabbitMQ:

   ```bash
   docker compose up -d --wait
   ```

2. Start each program in its own terminal. `legacy-simulator` plays the CMS, the WMS and the ROS:

   ```bash
   ./mvnw -pl legacy-simulator spring-boot:run
   ./mvnw -pl integration-service spring-boot:run
   ./mvnw -pl order-service spring-boot:run
   ```

3. Check that it works: `http://localhost:8080/actuator/health/readiness` shows `UP`.
4. Start the website and open `http://localhost:5173`:

   ```bash
   cd web
   npm install
   npm run dev
   ```

The API is described in [contracts/openapi.yaml](contracts/openapi.yaml). Run the tests with `./mvnw verify`.

## Failure demo

The full system must run. On Windows, use Git Bash.

```bash
ORDER_SERVICE=https://localhost demo/failure-demo.sh
```

The result, a little shortened:

```text
The WMS is down.
100 orders sent: 100 accepted, 0 refused.
Packages: 0.
The WMS works again after 14 seconds.
The last order was confirmed 12 seconds after the WMS came back.
Packages: 100.
No order is lost, and no order is there twice.
```

At the end, the script compares the orders of the clients with the orders in all three systems. More failures are tested automatically, for example a crash in the middle of an order, a stopped RabbitMQ and a stopped database: [FailureCasesTest.java](failure-tests/src/test/java/lk/swiftlogistics/failures/FailureCasesTest.java).

## Results

Measured on one laptop, with 50 orders per second for 2 minutes:

| | Target | Result |
|---|---|---|
| Lost or doubled orders | 0 | 0 of 6,001 |
| 95% of the answers are faster than | 300 ms | 152 ms |
| Memory of the whole system | 2 GB | 1,001 MB |

More numbers, also the weak points: [docs/results.md](docs/results.md).

## Decisions

Each document has the problem, the decision, the other options and the result.

| Topic | Decisions |
|---|---|
| Orders | [Accept first, process later](docs/adr/0001-answer-202.md), [outbox](docs/adr/0002-outbox.md), [RabbitMQ](docs/adr/0003-rabbitmq.md) |
| Workflow and failures | [One coordinator for the saga](docs/adr/0004-saga-coordinator.md), [retries in the database](docs/adr/0005-retries-in-the-database.md), [undo refused orders](docs/adr/0011-undo-refused-orders.md), [dead letters](docs/adr/0012-dead-letters.md), [comparison of all systems](docs/adr/0014-comparison.md) |
| Website | [Live updates](docs/adr/0006-server-sent-events.md), [photos in PostgreSQL](docs/adr/0008-photos-in-postgresql.md), [login cookie](docs/adr/0010-login-cookie.md), [route planning](docs/adr/0013-route-planning.md) |
| Setup | [One open door and Docker names](docs/adr/0007-docker-names.md), [one simulator](docs/adr/0009-one-simulator.md) |

## About

This project is based on a case study from the Middleware Architecture course at the University of Colombo School of Computing. Swift Logistics is a fictional company.

**Author:** [Shashindu Kalshan](https://github.com/shashindu007)
