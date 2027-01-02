# 7. One open door, and Docker names inside

## Problem

The full system has six containers. They must find each other, but a visitor must not reach all of them. The databases, RabbitMQ and the health pages of the services are only for us. The login cookie also needs HTTPS outside of `localhost`.

## Decision

Docker Compose starts everything on one computer. **Only Caddy has an open port.**

- **Caddy has three jobs:** HTTPS with a certificate that it gets by itself, the files of the website, and the way to `order-service` for every address that starts with `/api/`. Everything else shows the website. So `/actuator` cannot be reached from outside.
- **The containers find each other by name.** Docker has its own name server: `order-service` always leads to the right container, also after a restart with a new IP address. The names are settings (`RABBITMQ_HOST`, `CMS_URL`), so the same program also runs without Docker.
- **The website and the API have the same address.** So the strict login cookie works, and we need no rules for other addresses (CORS).
- **Each container has a memory limit.** One program with a mistake cannot take the memory of the others. Java uses half of its limit for objects. When this is not enough, the program ends, and Docker starts it again.
- **`order-service` waits only for the database, and not for RabbitMQ.** It can take orders without RabbitMQ.
- **An image has only what is in a short list** (`.dockerignore` starts with "nothing"). Passwords come from the environment when a container starts.

Caddy tells `order-service` the address of the visitor in the header `X-Forwarded-For`, and it throws away what the visitor wrote there. `order-service` believes this header only when it comes from our own network.

## Other options

- **A service registry, for example Eureka or Consul:** useful when copies of a service come and go on many servers. Here it would be one more system that can be down.
- **An open port for each service:** simple for tests, but six doors to protect, and the browser would need CORS rules.
- **Nginx:** works as well, but the certificates need an extra program.
- **Kubernetes:** can do all of this on many servers. For one computer, it is much more to run and to explain.

## Result

- One command starts the full system, and the development without these containers works as before.
- All six containers together have a limit of 1,920 MB. In the failure demo with 100 orders, they used at most 882 MB.
- On `localhost`, no official office can confirm the certificate, so the browser shows a warning. With a real domain name in `SITE_ADDRESS`, Caddy gets a normal certificate.
- The simulator and `integration-service` have a port that only this computer can reach. The demo scripts need it.
- Everything runs on one computer. When this computer stops, everything stops.
