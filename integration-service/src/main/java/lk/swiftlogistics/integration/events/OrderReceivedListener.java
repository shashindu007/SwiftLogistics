package lk.swiftlogistics.integration.events;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Set;
import lk.swiftlogistics.integration.saga.Sagas;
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
 * Reads the event order.received. RabbitMQ deletes the event only after this method ends without an error.
 *
 * There are two kinds of errors:
 * - The content is broken: it will never work, so the event goes to the dead letter queue.
 * - Everything else, for example our database is down: we wait until the database answers. Then the event goes back
 *   to the queue and comes again.
 */
@Component
class OrderReceivedListener {

    private static final Logger log = LoggerFactory.getLogger(OrderReceivedListener.class);

    private final Sagas sagas;
    private final JsonMapper json;
    private final Validator validator;
    private final OwnDatabase database;

    OrderReceivedListener(Sagas sagas, JsonMapper json, Validator validator, OwnDatabase database) {
        this.sagas = sagas;
        this.json = json;
        this.validator = validator;
        this.database = database;
    }

    @RabbitListener(queues = QueueConfig.ORDER_RECEIVED_QUEUE)
    void receive(Message message) throws InterruptedException {
        OrderReceived event = read(message);
        try {
            sagas.start(event.toOrder());
        } catch (DataIntegrityViolationException exception) {
            throw broken("The database refuses the content", exception);
        } catch (RuntimeException exception) {
            log.warn("{} is tried again: {}", event.data().orderNumber(), exception.getMessage());
            // RabbitMQ counts how often an event comes back. After 20 times, it goes to the dead letter queue.
            // So we keep the event here as long as our database is down.
            database.waitUntilItAnswers();
            throw exception;
        }
    }

    private OrderReceived read(Message message) {
        OrderReceived event;
        try {
            event = json.readValue(message.getBody(), OrderReceived.class);
        } catch (JacksonException exception) {
            throw broken("This is not an order.received event", exception);
        }
        if (event == null) {
            throw broken("The event is empty", null);
        }
        Set<ConstraintViolation<OrderReceived>> mistakes = validator.validate(event);
        if (!mistakes.isEmpty()) {
            ConstraintViolation<OrderReceived> first = mistakes.iterator().next();
            throw broken(first.getPropertyPath() + " " + first.getMessage(), null);
        }
        return event;
    }

    /** With this exception, Spring tells RabbitMQ to move the message to the dead letter queue. */
    private AmqpRejectAndDontRequeueException broken(String reason, Exception cause) {
        return new AmqpRejectAndDontRequeueException(reason, cause);
    }
}
