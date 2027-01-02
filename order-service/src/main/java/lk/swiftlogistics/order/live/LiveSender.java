package lk.swiftlogistics.order.live;

import jakarta.annotation.PreDestroy;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import lk.swiftlogistics.order.common.DeadLettersChanged;
import lk.swiftlogistics.order.common.OrderChanged;
import lk.swiftlogistics.order.common.RouteChanged;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tells all copies of this service that something has changed.
 *
 * These messages do not use the outbox, because they are only hints. When one is lost, the order is still safe
 * in the database, and the page shows it a bit later.
 */
@Component
class LiveSender {

    private static final Logger log = LoggerFactory.getLogger(LiveSender.class);
    private static final int MAX_WAITING = 1000;

    private final JdbcClient jdbc;
    private final RabbitTemplate rabbit;
    private final JsonMapper json;
    private volatile boolean problemReported;

    /**
     * An own thread, so a client never waits for RabbitMQ when they submit an order.
     * When the list is full, DiscardPolicy drops new messages.
     */
    private final ThreadPoolExecutor ownThread = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAX_WAITING),
            Thread.ofPlatform().name("live-sender").daemon().factory(),
            new ThreadPoolExecutor.DiscardPolicy());

    LiveSender(JdbcClient jdbc, RabbitTemplate rabbit, JsonMapper json) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.json = json;
    }

    /**
     * Runs only after the commit. Before it, the browser would still load the old data.
     * Without fallbackExecution, Spring silently ignores a change that is not in a transaction.
     */
    @TransactionalEventListener(fallbackExecution = true)
    void orderChanged(OrderChanged change) {
        UUID orderId = change.orderId();
        ownThread.execute(() -> send(() -> new LiveMessage(LiveMessage.ORDER_CHANGED, orderId, usersOf(orderId))));
    }

    @TransactionalEventListener(fallbackExecution = true)
    void deadLettersChanged(DeadLettersChanged change) {
        ownThread.execute(() -> send(() -> LiveMessage.DEAD_LETTERS_CHANGED));
    }

    @TransactionalEventListener(fallbackExecution = true)
    void routeChanged(RouteChanged change) {
        Set<UUID> driver = change.driverId() == null ? Set.of() : Set.of(change.driverId());
        ownThread.execute(() -> send(() -> new LiveMessage(LiveMessage.ROUTE_CHANGED, null, driver)));
    }

    /** A Supplier, because the question for the users can fail too. */
    private void send(Supplier<LiveMessage> message) {
        try {
            rabbit.convertAndSend(LiveQueue.EXCHANGE, "", json.writeValueAsBytes(message.get()));
            report(null);
        } catch (RuntimeException exception) {
            report(exception);
        }
    }

    /** The client who sent the order, and the driver who has it on the route. */
    private Set<UUID> usersOf(UUID orderId) {
        return jdbc.sql("""
                        SELECT owner_id FROM client_order WHERE id = :id
                        UNION
                        SELECT driver_id FROM route JOIN route_stop ON route_stop.route_id = route.id
                        WHERE order_id = :id
                        """)
                .param("id", orderId)
                .query(UUID.class)
                .set();
    }

    /** Writes one line when a problem starts and one line when it ends. */
    private void report(RuntimeException problem) {
        if (problem != null && !problemReported) {
            log.warn("Live updates do not work, so the pages show changes later: {}", problem.getMessage());
        }
        if (problem == null && problemReported) {
            log.info("Live updates work again.");
        }
        problemReported = problem != null;
    }

    @PreDestroy
    void stop() {
        ownThread.shutdownNow();
    }
}
