package lk.swiftlogistics.order.deadletters;

import lk.swiftlogistics.order.orders.IntegrationEventQueue;
import lk.swiftlogistics.order.routes.RouteEventQueue;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** All dead letter queues of the platform. A new one must be added here. Otherwise nobody sees its messages. */
@Configuration
class DeadLetterQueues {

    static final String INTEGRATION_EVENTS = IntegrationEventQueue.DEAD_NAME;
    static final String ROUTE_EVENTS = RouteEventQueue.DEAD_NAME;
    static final String ORDER_RECEIVED = "integration.order-received.dead";
    static final String SAGA_RETRY = "integration.saga-retry-requested.dead";
    static final String ROUTE_PLAN = "integration.route-plan-requested.dead";

    private static final String ENDING = ".dead";

    /**
     * The three queues of integration-service, with the same settings as there. Both services create them,
     * because we do not know which one starts first.
     */
    @Bean
    Declarables deadLetterQueuesOfIntegrationService() {
        return new Declarables(
                QueueBuilder.durable(ORDER_RECEIVED).quorum().build(),
                QueueBuilder.durable(SAGA_RETRY).quorum().build(),
                QueueBuilder.durable(ROUTE_PLAN).quorum().build());
    }

    /** All our queues follow this rule: the messages of "abc" go to "abc.dead". */
    static String workQueueOf(String deadLetterQueue) {
        return deadLetterQueue.substring(0, deadLetterQueue.length() - ENDING.length());
    }
}
