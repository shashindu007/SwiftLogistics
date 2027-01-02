# 5. Retries are saved in the database

## Problem

The CMS, the WMS or the ROS can be down for a second or for hours. We must try again, but not too often: when a system comes back, thousands of requests at the same moment could stop it again. And a restart of our own service must not forget which orders are still waiting.

## Decision

The table `saga` has the time of the next attempt, and `saga_step` has the number of attempts and the last error. A timer looks for sagas whose time has come.

- **The delay grows:** 2, 4, 8, 16, 32 and then always 45 seconds.
- **Each delay is up to 20 % longer, by chance.** So orders that failed together do not come back together.
- **There is no last attempt.** A system that is down says nothing about the order, so we never cancel an order because of it.
- **Each step reserves its saga again for 30 seconds.** So a saga with many slow steps does not lose its reservation in the middle.

## Other options

- **A loop with `sleep` in the code:** a restart forgets all waiting orders, and each of them blocks a thread.
- **A retry library such as Resilience4j:** good for short problems, but it also keeps its state in memory.
- **Delays in RabbitMQ:** it needs one queue for each delay, and nobody can see with SQL which order waits for what.

## Result

- `SELECT * FROM saga_step WHERE status = 'RUNNING'` shows every waiting order, the number of attempts and the reason.
- After a long failure, every order continues within 1 minute after the system works again. The longest delay is 54 seconds, and the new connection to the WMS needs about 2 seconds.
