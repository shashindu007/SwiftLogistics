package lk.swiftlogistics.integration.events;

import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The queues of this service. New orders wait here until this service handles them. */
@Configuration
class QueueConfig {

    static final String EVENTS_EXCHANGE = "swift.events";
    static final String DEAD_LETTER_EXCHANGE = "swift.dead-letters";
    static final String ORDER_RECEIVED = "order.received";
    static final String ORDER_RECEIVED_QUEUE = "integration.order-received";
    static final String ORDER_RECEIVED_DEAD_QUEUE = "integration.order-received.dead";

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE);
    }

    @Bean
    DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE);
    }

    /**
     * A message that fails too often goes to the dead letter queue. Without this, RabbitMQ deletes it.
     * At-least-once means: it leaves this queue only after the dead letter queue has it. It needs reject-publish.
     * The settings are here from the start, because an existing queue cannot get other settings.
     */
    @Bean
    Queue orderReceivedQueue() {
        return QueueBuilder.durable(ORDER_RECEIVED_QUEUE)
                .quorum()
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(ORDER_RECEIVED_DEAD_QUEUE)
                .withArgument("x-dead-letter-strategy", "at-least-once")
                .overflow(QueueBuilder.Overflow.rejectPublish)
                .build();
    }

    @Bean
    Queue orderReceivedDeadQueue() {
        return QueueBuilder.durable(ORDER_RECEIVED_DEAD_QUEUE).quorum().build();
    }

    @Bean
    Binding orderReceivedBinding(Queue orderReceivedQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(orderReceivedQueue).to(eventsExchange).with(ORDER_RECEIVED);
    }

    @Bean
    Binding orderReceivedDeadBinding(Queue orderReceivedDeadQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(orderReceivedDeadQueue).to(deadLetterExchange).with(ORDER_RECEIVED_DEAD_QUEUE);
    }

    /** Spring creates queues only when a connection opens. No code here reads a queue yet, so we do it at startup. */
    @Bean
    ApplicationRunner createQueuesAtStartup(AmqpAdmin rabbitAdmin) {
        return args -> rabbitAdmin.initialize();
    }
}
