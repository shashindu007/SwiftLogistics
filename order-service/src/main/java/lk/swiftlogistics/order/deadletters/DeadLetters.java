package lk.swiftlogistics.order.deadletters;

import java.util.UUID;
import lk.swiftlogistics.order.common.DeadLettersChanged;
import lk.swiftlogistics.order.outbox.EventSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Messages that a service could not handle. An operator decides what happens with them. */
@Service
class DeadLetters {

    private static final Logger log = LoggerFactory.getLogger(DeadLetters.class);

    private final DeadLetterRepository letters;
    private final EventSender sender;
    private final ApplicationEventPublisher changes;

    DeadLetters(DeadLetterRepository letters, EventSender sender, ApplicationEventPublisher changes) {
        this.letters = letters;
        this.sender = sender;
        this.changes = changes;
    }

    void save(String queue, String reason, byte[] content) {
        letters.save(queue, reason, content);
        changes.publishEvent(new DeadLettersChanged());
        log.warn("A message of the queue {} could not be handled: {}", queue, reason);
    }

    /** The first page has the number 0. */
    DeadLetterPage listOpen(int page, int size) {
        // long, because a very high page number times the size does not fit into an int.
        long offset = (long) page * size;
        return new DeadLetterPage(letters.listOpen(size, offset), page, size, letters.countOpen());
    }

    /**
     * The transaction ends only after RabbitMQ has the message. When the sending fails, the message stays open.
     * It can fail again faster than this transaction ends. Then the listener must change the same row,
     * so PostgreSQL lets it wait for us, and after that it opens the message again.
     */
    @Transactional
    void sendAgain(UUID id, UUID operatorId) {
        DeadLetterRepository.Content letter = closeOpen(id, operatorId, true);
        if (!sender.sendToQueue(letter.queue(), letter.content())) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "RabbitMQ did not take the message. Please try again later");
        }
        log.info("Operator {} sent the dead letter {} again", operatorId, id);
    }

    @Transactional
    void close(UUID id, UUID operatorId) {
        closeOpen(id, operatorId, false);
        log.info("Operator {} closed the dead letter {}", operatorId, id);
    }

    private DeadLetterRepository.Content closeOpen(UUID id, UUID operatorId, boolean sentAgain) {
        DeadLetterRepository.Content letter = letters.close(id, operatorId, sentAgain).orElseThrow(() -> letters.exists(id)
                ? new ResponseStatusException(HttpStatus.CONFLICT, "This message was already sent again or closed")
                : new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such message"));
        changes.publishEvent(new DeadLettersChanged());
        return letter;
    }
}
