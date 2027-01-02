# WMS protocol

The Warehouse Management System (WMS) has its own protocol over TCP. Our side opens the connection and keeps it open. Both sides can send at any time.

## One message

```text
[4 bytes: length of the text in bytes, big-endian][text in UTF-8]
```

TCP is a stream of bytes. It can split one message into pieces or join two messages. The length shows where a message ends.

The length is between 1 and 65,536. With any other length, the reader closes the connection, because it cannot find the next message any more.

## The text

```text
TYPE|name=value|name=value
```

Five characters have a meaning in the protocol, so they are written differently inside a value:

| Character | Written as |
|---|---|
| `%` | `%25` |
| `\|` | `%7C` |
| `=` | `%3D` |
| Line feed | `%0A` |
| Carriage return | `%0D` |

## Messages to the WMS

Every question has an `id`. The answer has the same `id`, so many questions can wait for an answer at the same time.

| Message | Fields | Purpose |
|---|---|---|
| `HELLO` | `id`, `after` | Always the first message. The WMS sends all events with a `seq` higher than `after`, and then every new event |
| `REGISTER` | `id`, `key`, `order`, `weightGrams` | Register a package. The same `key` always gives the same package |
| `CANCEL` | `id`, `package` | Cancel a package. Twice is allowed |
| `QUERY` | `id`, `order` | Ask for the package of an order |
| `PING` | `id` | Check that the connection is alive |

The WMS closes a connection when it hears nothing for 60 seconds. So send a `PING` more often than that.

## Messages from the WMS

| Message | Fields | Meaning |
|---|---|---|
| `OK` | `id`, for `REGISTER` and `QUERY` also `package`, for `QUERY` also `status` | It worked |
| `PONG` | `id` | Answer to `PING` |
| `REFUSED` | `id`, `code`, `reason` | The question is wrong and will never work |
| `ERROR` | `id`, `reason` | The WMS has a problem. The same question can work later |
| `EVENT` | `seq`, `package`, `order`, `status` | A package changed. `seq` always grows |

Codes of `REFUSED`: `INVALID_MESSAGE`, `KEY_USED_FOR_ANOTHER_PACKAGE`, `ORDER_ALREADY_REGISTERED`, `UNKNOWN_PACKAGE`, `NOT_ACCEPTED` (the warehouse does not want this package).

Status of a package: `REGISTERED`, `READY` (packed), `LOADED` (on the vehicle), `CANCELLED`. Only `READY` and `LOADED` are sent as events.

A reader must ignore fields that it does not know.

[examples.json](examples.json) has example messages. The tests of both sides read and write them.
