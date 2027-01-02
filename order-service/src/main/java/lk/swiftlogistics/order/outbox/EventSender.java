package lk.swiftlogistics.order.outbox;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/** Sends messages to RabbitMQ and finds out which of them really arrived in a queue. */
@Component
public class EventSender {

    private static final Logger log = LoggerFactory.getLogger(EventSender.class);
    /** This exchange always exists. Its routing key is the name of a queue. */
    private static final String DIRECTLY_TO_A_QUEUE = "";

    private static final int CONFIRM_SECONDS = 5;
    private static final CorrelationData.Confirm NO_ANSWER = new CorrelationData.Confirm(false, "no answer");

    private final RabbitTemplate rabbit;

    EventSender(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
        // We read the returned event from its answer. Without this line, Spring logs a warning for each one.
        rabbit.setReturnsCallback(returned -> { });
    }

    /** Sends all events first and then waits once. This is much faster than waiting after each event. */
    List<UUID> send(List<OutboxRepository.WaitingEvent> events) {
        Map<UUID, CorrelationData> answers = new LinkedHashMap<>();
        for (OutboxRepository.WaitingEvent event : events) {
            answers.put(event.eventId(), send(event));
        }
        waitForAll(answers.values());
        return answers.keySet().stream().filter(eventId -> arrived(answers.get(eventId))).toList();
    }

    /** Only for one queue, so no other reader gets the message. Returns false when it did not arrive there. */
    public boolean sendToQueue(String queue, byte[] content) {
        CorrelationData answer = new CorrelationData();
        try {
            rabbit.send(DIRECTLY_TO_A_QUEUE, queue, MessageBuilder.withBody(content).build(), answer);
        } catch (AmqpException exception) {
            log.warn("A message did not reach the queue {}: {}", queue, exception.getMessage());
            return false;
        }
        waitForAll(List.of(answer));
        return arrived(answer);
    }

    private CorrelationData send(OutboxRepository.WaitingEvent event) {
        Message message = MessageBuilder.withBody(event.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setMessageId(event.eventId().toString())
                .build();
        CorrelationData answer = new CorrelationData(event.eventId().toString());
        rabbit.send(OutboxConfig.EXCHANGE, event.type(), message, answer);
        return answer;
    }

    private void waitForAll(Collection<CorrelationData> answers) {
        CompletableFuture<?>[] futures = answers.stream()
                .map(CorrelationData::getFuture)
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(futures).completeOnTimeout(null, CONFIRM_SECONDS, TimeUnit.SECONDS).join();
    }

    /** RabbitMQ also says "ok" when no queue wants the event. Then it returns the event, and the event has not arrived. */
    private boolean arrived(CorrelationData answer) {
        return answer.getFuture().getNow(NO_ANSWER).ack() && answer.getReturned() == null;
    }
}
