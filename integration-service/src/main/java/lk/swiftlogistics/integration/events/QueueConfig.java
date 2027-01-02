package lk.swiftlogistics.integration.events;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The queues of this service. Events wait here until this service handles them. */
@Configuration
class QueueConfig {

    static final String EVENTS_EXCHANGE = "swift.events";
    static final String DEAD_LETTER_EXCHANGE = "swift.dead-letters";
    static final String ORDER_RECEIVED = "order.received";
    static final String ORDER_RECEIVED_QUEUE = "integration.order-received";
    static final String ORDER_RECEIVED_DEAD_QUEUE = "integration.order-received.dead";
    static final String SAGA_RETRY = "saga.retry.requested";
    static final String SAGA_RETRY_QUEUE = "integration.saga-retry-requested";
    static final String SAGA_RETRY_DEAD_QUEUE = "integration.saga-retry-requested.dead";
    static final String ROUTE_PLAN = "route.plan.requested";
    static final String ROUTE_PLAN_QUEUE = "integration.route-plan-requested";
    static final String ROUTE_PLAN_DEAD_QUEUE = "integration.route-plan-requested.dead";

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE);
    }

    @Bean
    DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE);
    }

    @Bean
    Declarables orderReceivedQueues(TopicExchange eventsExchange, DirectExchange deadLetterExchange) {
        return queues(ORDER_RECEIVED, ORDER_RECEIVED_QUEUE, ORDER_RECEIVED_DEAD_QUEUE,
                eventsExchange, deadLetterExchange);
    }

    @Bean
    Declarables sagaRetryQueues(TopicExchange eventsExchange, DirectExchange deadLetterExchange) {
        return queues(SAGA_RETRY, SAGA_RETRY_QUEUE, SAGA_RETRY_DEAD_QUEUE,
                eventsExchange, deadLetterExchange);
    }

    @Bean
    Declarables routePlanQueues(TopicExchange eventsExchange, DirectExchange deadLetterExchange) {
        return queues(ROUTE_PLAN, ROUTE_PLAN_QUEUE, ROUTE_PLAN_DEAD_QUEUE,
                eventsExchange, deadLetterExchange);
    }

    /**
     * A queue for one type of event, and its dead letter queue. Without the second one, RabbitMQ deletes a broken
     * message. {@link EventReader} decides which message is broken.
     * At-least-once means: it leaves the first queue only after the dead letter queue has it. It needs reject-publish.
     * Do not change these settings: an existing queue cannot get other settings.
     */
    private Declarables queues(String eventType, String name, String deadName,
                               TopicExchange eventsExchange, DirectExchange deadLetterExchange) {
        Queue queue = QueueBuilder.durable(name)
                .quorum()
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(deadName)
                .withArgument("x-dead-letter-strategy", "at-least-once")
                .overflow(QueueBuilder.Overflow.rejectPublish)
                .build();
        Queue deadQueue = QueueBuilder.durable(deadName).quorum().build();
        return new Declarables(queue, deadQueue,
                BindingBuilder.bind(queue).to(eventsExchange).with(eventType),
                BindingBuilder.bind(deadQueue).to(deadLetterExchange).with(deadName));
    }
}
