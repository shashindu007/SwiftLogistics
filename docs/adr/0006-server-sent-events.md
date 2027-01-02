# 6. Live updates with Server-Sent Events

## Problem

A client wants to see a new status within 2 seconds, without a refresh. Asking the server again and again is slow for the client and much work for the server: 1,000 open pages with a question every 5 seconds are 200 requests per second, and most answers say "nothing new".

## Decision

The browser opens one long answer, `GET /stream`. The server writes a short message into it when something has changed, and the page loads the data again.

- **A message has only a name and an id.** The data comes from the normal address with its normal owner check. So a mistake in the live part cannot show the order of another client.
- **Every copy of `order-service` gets every message.** Each copy has its own temporary queue at the exchange `swift.live`, because the client can be connected to any copy.
- **A live message is only a hint.** It does not use the outbox, and it can be lost. So the page loads everything again after each new connection, and also every 60 seconds.
- **Messages go out after the commit, in their own thread.** So the page never loads the old status, and a client never waits for RabbitMQ when they submit an order.
- **Each connection has its own virtual thread and a short list.** So a browser with a slow network does not stop the messages of the others.
- **The server sends a sign of life every 15 seconds.** When the page hears nothing for 40 seconds, it opens a new connection. A phone that lost its network, or a proxy in the middle, does not always tell the browser that a connection is broken.
- **The connection ends together with the login**, and a user can have at most 5. A browser without HTTP/2 opens only 6 connections to one server, and the normal requests also need one.

## Other options

- **WebSocket:** it sends in both directions, but we need only one. Server-Sent Events are normal HTTP, so the login cookie and the proxy work without extra code, and the browser connects again by itself.
- **Ask every 5 seconds:** the simplest way, and good enough for a small system. It is too slow for the 2 seconds.
- **Send the data in the message:** saves one request. But then the live part needs its own owner check, and a lost message would leave wrong data on the page.
- **LISTEN and NOTIFY of PostgreSQL:** needs no RabbitMQ, but it needs one more open database connection in each copy, and RabbitMQ is already here.

## Result

- A new status is on the screen much faster than 2 seconds.
- While RabbitMQ is down, live updates stop. The pages still work, only slower.
- Each open page is an open connection. When the service stops, it must close them by itself, or the stop takes 30 seconds.
- A user with 6 open pages has no live updates in the sixth one. It still asks every 60 seconds.
