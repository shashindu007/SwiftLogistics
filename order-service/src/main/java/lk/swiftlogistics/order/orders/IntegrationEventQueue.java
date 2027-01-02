package lk.swiftlogistics.order.orders;

import lk.swiftlogistics.order.events.EventQueues;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The queue for the events of integration-service about one order. */
@Configuration
public class IntegrationEventQueue {

    static final String NAME = "orders.integration-events";
    public static final String DEAD_NAME = "orders.integration-events.dead";

    @Bean
    Declarables integrationEventQueues(TopicExchange eventsExchange) {
        return EventQueues.create(NAME, DEAD_NAME, eventsExchange,
                IntegrationEvent.STEP_CHANGED, IntegrationEvent.ORDER_CONFIRMED,
                IntegrationEvent.ORDER_REJECTED, IntegrationEvent.PACKAGE_CHANGED);
    }
}
