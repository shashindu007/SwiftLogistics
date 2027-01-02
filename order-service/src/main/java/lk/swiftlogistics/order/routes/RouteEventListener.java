package lk.swiftlogistics.order.routes;

import lk.swiftlogistics.order.events.EventReader;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Reads the answers to route plans. */
@Component
class RouteEventListener {

    private final EventReader events;
    private final RoutePlans plans;

    RouteEventListener(EventReader events, RoutePlans plans) {
        this.events = events;
        this.plans = plans;
    }

    @RabbitListener(queues = RouteEventQueue.NAME)
    void receive(Message message) throws InterruptedException {
        events.handle(message, RouteEvent.class, (event, payload) -> plans.finish(event));
    }
}
