package lk.swiftlogistics.order.orders;

import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the events of integration-service. RabbitMQ deletes an event only after this method ends without an error.
 *
 * There are two kinds of errors:
 * - The content is broken: it will never work, so the event goes to the dead letter queue.
 * - Everything else, for example our database is down: we wait until the database answers. Then the event goes back
 *   to the queue and comes again.
 */
@Component
class IntegrationEventListener {

    private static final Logger log = LoggerFactory.getLogger(IntegrationEventListener.class);

    private final OrderProgress progress;
    private final JsonMapper json;
    private final Validator validator;
    private final OwnDatabase database;

    IntegrationEventListener(OrderProgress progress, JsonMapper json, Validator validator, OwnDatabase database) {
        this.progress = progress;
        this.json = json;
        this.validator = validator;
        this.database = database;
    }

    @RabbitListener(queues = IntegrationEventQueue.NAME)
    void receive(Message message) throws InterruptedException {
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        IntegrationEvent event = read(payload);
        try {
            progress.apply(event, payload);
        } catch (DataIntegrityViolationException exception) {
            throw broken("The database refuses the content", exception);
        } catch (RuntimeException exception) {
            log.warn("{} for order {} is tried again: {}", event.type(), event.orderId(), exception.getMessage());
            // RabbitMQ counts how often an event comes back. After 20 times, it goes to the dead letter queue.
            // So we keep the event here as long as our database is down.
            database.waitUntilItAnswers();
            throw exception;
        }
    }

    private IntegrationEvent read(String payload) {
        try {
            IntegrationEvent event = json.readValue(payload, IntegrationEvent.class);
            if (event == null || !validator.validate(event).isEmpty()) {
                throw new IllegalArgumentException("A field is missing");
            }
            event.check();
            return event;
        } catch (JacksonException | IllegalArgumentException exception) {
            throw broken("This is not an event that we know", exception);
        }
    }

    /** With this exception, Spring tells RabbitMQ to move the message to the dead letter queue. */
    private AmqpRejectAndDontRequeueException broken(String reason, Exception cause) {
        return new AmqpRejectAndDontRequeueException(reason, cause);
    }
}
