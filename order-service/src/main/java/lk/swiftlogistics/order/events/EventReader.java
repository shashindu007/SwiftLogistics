package lk.swiftlogistics.order.events;

import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads, checks and handles an event of integration-service. Every listener for events uses it, so all of them treat
 * errors the same way. RabbitMQ deletes an event only after the listener ends without an error.
 *
 * There are two kinds of errors:
 * - The content is broken: it will never work, so the event goes to the dead letter queue.
 * - Everything else, for example our database is down: we wait until the database answers. Then the event goes back
 *   to the queue and comes again.
 */
@Component
public class EventReader {

    private static final Logger log = LoggerFactory.getLogger(EventReader.class);

    private final JsonMapper json;
    private final Validator validator;
    private final OwnDatabase database;

    EventReader(JsonMapper json, Validator validator, OwnDatabase database) {
        this.json = json;
        this.validator = validator;
        this.database = database;
    }

    /** The work gets the event, and also the original text of it. */
    public <T extends IncomingEvent> void handle(Message message, Class<T> type, BiConsumer<T, String> work)
            throws InterruptedException {
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        T event = read(payload, type);
        try {
            work.accept(event, payload);
        } catch (DataIntegrityViolationException exception) {
            throw broken("The database refuses the content", exception);
        } catch (RuntimeException exception) {
            log.warn("{} is tried again: {}", event.name(), exception.getMessage());
            // RabbitMQ counts how often an event comes back. After 20 times, it goes to the dead letter queue.
            // So we keep the event here as long as our database is down.
            database.waitUntilItAnswers();
            throw exception;
        }
    }

    private <T extends IncomingEvent> T read(String payload, Class<T> type) {
        try {
            T event = json.readValue(payload, type);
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
