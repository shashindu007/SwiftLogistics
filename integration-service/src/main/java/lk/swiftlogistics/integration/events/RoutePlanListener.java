package lk.swiftlogistics.integration.events;

import lk.swiftlogistics.integration.routes.RoutePlanning;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Reads the event route.plan.requested: an operator wants routes.
 * It has its own queue, so new orders continue while a plan waits for the ROS.
 */
@Component
class RoutePlanListener {

    private final EventReader events;
    private final RoutePlanning planning;

    RoutePlanListener(EventReader events, RoutePlanning planning) {
        this.events = events;
        this.planning = planning;
    }

    @RabbitListener(queues = QueueConfig.ROUTE_PLAN_QUEUE)
    void receive(Message message) throws InterruptedException {
        events.handle(message, RoutePlanRequested.class, event -> planning.plan(event.toRequest()));
    }
}
