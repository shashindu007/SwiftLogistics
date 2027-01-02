package lk.swiftlogistics.order.deadletters;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Saves every message of the dead letter queues, so an operator can see it.
 *
 * This listener must never give a message back. RabbitMQ counts how often a message comes back, and there is no
 * second dead letter queue behind this one: after 20 times, RabbitMQ would delete the message.
 * So we keep the message and try again until it is saved.
 */
@Component
class DeadLetterListener {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterListener.class);
    private static final Duration PAUSE = Duration.ofSeconds(2);
    /** RabbitMQ writes the reason into this header when it moves a message to a dead letter queue. */
    private static final String REASON = "x-first-death-reason";

    private final DeadLetters letters;

    DeadLetterListener(DeadLetters letters) {
        this.letters = letters;
    }

    @RabbitListener(queues = {
            DeadLetterQueues.INTEGRATION_EVENTS, DeadLetterQueues.ROUTE_EVENTS,
            DeadLetterQueues.ORDER_RECEIVED, DeadLetterQueues.SAGA_RETRY, DeadLetterQueues.ROUTE_PLAN})
    void receive(Message message) throws InterruptedException {
        boolean firstTry = true;
        while (!isSaved(message, firstTry)) {
            firstTry = false;
            Thread.sleep(PAUSE);
        }
    }

    private boolean isSaved(Message message, boolean firstTry) {
        String queue = DeadLetterQueues.workQueueOf(message.getMessageProperties().getConsumerQueue());
        Object reason = message.getMessageProperties().getHeader(REASON);
        try {
            letters.save(queue, reason == null ? null : reason.toString(), message.getBody());
            return true;
        } catch (RuntimeException exception) {
            if (firstTry) {
                log.error("A dead letter of {} waits until we can save it: {}", queue, exception.getMessage());
            }
            return false;
        }
    }
}
