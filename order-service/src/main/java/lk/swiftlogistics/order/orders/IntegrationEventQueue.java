package lk.swiftlogistics.order.orders;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The queue for the events of integration-service. The settings are the same as for its own queue. */
@Configuration
public class IntegrationEventQueue {

    static final String NAME = "orders.integration-events";
    public static final String DEAD_NAME = "orders.integration-events.dead";

    @Bean
    Declarables integrationEventQueues(TopicExchange eventsExchange) {
        DirectExchange deadLetters = new DirectExchange("swift.dead-letters");
        Queue dead = QueueBuilder.durable(DEAD_NAME).quorum().build();
        Queue queue = QueueBuilder.durable(NAME)
                .quorum()
                .deadLetterExchange(deadLetters.getName())
                .deadLetterRoutingKey(DEAD_NAME)
                .withArgument("x-dead-letter-strategy", "at-least-once")
                .overflow(QueueBuilder.Overflow.rejectPublish)
                .build();
        return new Declarables(deadLetters, dead, queue,
                BindingBuilder.bind(dead).to(deadLetters).with(DEAD_NAME),
                eventsOfType(IntegrationEvent.STEP_CHANGED, queue, eventsExchange),
                eventsOfType(IntegrationEvent.ORDER_CONFIRMED, queue, eventsExchange),
                eventsOfType(IntegrationEvent.ORDER_REJECTED, queue, eventsExchange),
                eventsOfType(IntegrationEvent.PACKAGE_CHANGED, queue, eventsExchange));
    }

    private Binding eventsOfType(String type, Queue queue, TopicExchange exchange) {
        return BindingBuilder.bind(queue).to(exchange).with(type);
    }
}
