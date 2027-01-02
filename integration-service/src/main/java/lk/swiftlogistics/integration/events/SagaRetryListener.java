package lk.swiftlogistics.integration.events;

import lk.swiftlogistics.integration.saga.Sagas;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Reads the event saga.retry.requested: an operator wants to continue an order. */
@Component
class SagaRetryListener {

    private final EventReader events;
    private final Sagas sagas;

    SagaRetryListener(EventReader events, Sagas sagas) {
        this.events = events;
        this.sagas = sagas;
    }

    @RabbitListener(queues = QueueConfig.SAGA_RETRY_QUEUE)
    void receive(Message message) throws InterruptedException {
        events.handle(message, SagaRetryRequested.class,
                event -> sagas.restart(event.orderId(), event.data().orderNumber(), event.sequence()));
    }
}
