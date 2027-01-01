package lk.swiftlogistics.integration.events;

import lk.swiftlogistics.integration.saga.Sagas;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Reads the event order.received and starts a saga for the new order. {@link EventReader} handles the errors. */
@Component
class OrderReceivedListener {

    private final EventReader events;
    private final Sagas sagas;

    OrderReceivedListener(EventReader events, Sagas sagas) {
        this.events = events;
        this.sagas = sagas;
    }

    @RabbitListener(queues = QueueConfig.ORDER_RECEIVED_QUEUE)
    void receive(Message message) throws InterruptedException {
        events.handle(message, OrderReceived.class, event -> sagas.start(event.toOrder()));
    }
}
