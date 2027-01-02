package lk.swiftlogistics.order.routes;

import lk.swiftlogistics.order.events.EventQueues;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The queue for the answers to route plans. The queue for orders cannot take them, because they have no order id. */
@Configuration
public class RouteEventQueue {

    static final String NAME = "orders.route-events";
    public static final String DEAD_NAME = "orders.route-events.dead";

    @Bean
    Declarables routeEventQueues(TopicExchange eventsExchange) {
        return EventQueues.create(NAME, DEAD_NAME, eventsExchange, RouteEvent.PLANNED, RouteEvent.FAILED);
    }
}
