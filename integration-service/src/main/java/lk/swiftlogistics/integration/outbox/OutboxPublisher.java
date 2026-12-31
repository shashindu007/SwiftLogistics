package lk.swiftlogistics.integration.outbox;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Sends the waiting events again and again, until every event has arrived. */
@Component
class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int BATCH_SIZE = 100;

    private final OutboxRepository outbox;
    private final EventSender sender;
    private volatile boolean problemReported;

    OutboxPublisher(OutboxRepository outbox, EventSender sender) {
        this.outbox = outbox;
        this.sender = sender;
    }

    /**
     * An event is marked only after it has arrived. After a crash between these two steps it is sent again
     * with the same eventId, so a reader can ignore the second one. An event can come twice, but is never lost.
     */
    @Scheduled(fixedDelay = 500)
    @Transactional
    public void publish() {
        List<OutboxRepository.WaitingEvent> events = outbox.lockUnsent(BATCH_SIZE);
        if (events.isEmpty()) {
            return;
        }
        try {
            List<UUID> arrived = sender.send(events);
            outbox.markSent(arrived);
            report(arrived.size() == events.size(), "not every event reached a queue");
        } catch (AmqpException exception) {
            report(false, exception.getMessage());
        }
    }

    /** Writes one line when a problem starts and one line when it ends, not two lines per second. */
    private void report(boolean allArrived, String reason) {
        if (!allArrived && !problemReported) {
            log.warn("Events wait in the outbox and are sent later: {}", reason);
        }
        if (allArrived && problemReported) {
            log.info("Events reach RabbitMQ again.");
        }
        problemReported = !allArrived;
    }
}
