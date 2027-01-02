package lk.swiftlogistics.order.orders;

import lk.swiftlogistics.order.events.EventReader;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Reads the events of integration-service about one order. */
@Component
class IntegrationEventListener {

    private final EventReader events;
    private final OrderProgress progress;

    IntegrationEventListener(EventReader events, OrderProgress progress) {
        this.events = events;
        this.progress = progress;
    }

    @RabbitListener(queues = IntegrationEventQueue.NAME)
    void receive(Message message) throws InterruptedException {
        events.handle(message, IntegrationEvent.class, progress::apply);
    }
}
