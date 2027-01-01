package lk.swiftlogistics.integration.events;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads, checks and handles an event. Every listener of this service uses it, so all of them treat errors the same way.
 * RabbitMQ deletes an event only after the listener ends without an error.
 *
 * There are two kinds of errors:
 * - The content is broken: it will never work, so the event goes to the dead letter queue.
 * - Everything else, for example our database is down: we wait until the database answers. Then the event goes back
 *   to the queue and comes again.
 */
@Component
class EventReader {

    private static final Logger log = LoggerFactory.getLogger(EventReader.class);

    private final JsonMapper json;
    private final Validator validator;
    private final OwnDatabase database;

    EventReader(JsonMapper json, Validator validator, OwnDatabase database) {
        this.json = json;
        this.validator = validator;
        this.database = database;
    }

    <T extends OrderEvent> void handle(Message message, Class<T> type, Consumer<T> work) throws InterruptedException {
        T event = read(message, type);
        try {
            work.accept(event);
        } catch (DataIntegrityViolationException exception) {
            throw broken("The database refuses the content", exception);
        } catch (RuntimeException exception) {
            log.warn("{} is tried again: {}", event.orderNumber(), exception.getMessage());
            // RabbitMQ counts how often an event comes back. After 20 times, it goes to the dead letter queue.
            // So we keep the event here as long as our database is down.
            database.waitUntilItAnswers();
            throw exception;
        }
    }

    private <T> T read(Message message, Class<T> type) {
        T event;
        try {
            event = json.readValue(message.getBody(), type);
        } catch (JacksonException exception) {
            throw broken("This is not the event " + type.getSimpleName(), exception);
        }
        if (event == null) {
            throw broken("The event is empty", null);
        }
        Set<ConstraintViolation<T>> mistakes = validator.validate(event);
        if (!mistakes.isEmpty()) {
            ConstraintViolation<T> first = mistakes.iterator().next();
            throw broken(first.getPropertyPath() + " " + first.getMessage(), null);
        }
        return event;
    }

    /** With this exception, Spring tells RabbitMQ to move the message to the dead letter queue. */
    private AmqpRejectAndDontRequeueException broken(String reason, Exception cause) {
        return new AmqpRejectAndDontRequeueException(reason, cause);
    }
}
