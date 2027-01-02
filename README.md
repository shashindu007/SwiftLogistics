# SwiftLogistics

A delivery platform that connects three different systems. A client sends one order, and the platform passes it to all of them, even if one system is down for a while.

**Status:** in development. The features below are being built.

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
| Testing | JUnit, Testcontainers |
| DevOps | Docker Compose, GitHub Actions, Caddy |

## How to run

Copy `.env.example` to `.env` and change every password. On Windows, use `.\mvnw.cmd` in place of `./mvnw`.

### The full system

You need Java and Docker. Docker needs 2 GB of memory.

```bash
./mvnw package -DskipTests
docker compose --profile app up -d --build --wait
```

Open `https://localhost`. The browser shows a warning, because on your own computer, Caddy makes the certificate itself. This is normal. To log in as the operator, use the email and the password from `.env`.

If another program already uses the ports 80 and 443, change `HTTP_PORT` and `HTTPS_PORT` in `.env`, for example to 8000 and 8443. Then open `https://localhost:8443`. To stop everything, use `docker compose --profile app stop`.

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

## About

This project is based on a case study from the Middleware Architecture course at the University of Colombo School of Computing. Swift Logistics is a fictional company.

**Author:** [Shashindu Kalshan](https://github.com/shashindu007)
