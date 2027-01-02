package lk.swiftlogistics.order;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@TestConfiguration(proxyBeanMethods = false)
class TestContainers {

    /** ServiceConnection gives the address and the password of the container to Spring. */
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:18.7");
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitMq() {
        return new RabbitMQContainer("rabbitmq:4.4.2-management-alpine");
    }

    /** Plays the queue of integration-service. */
    @Bean
    Queue testQueue() {
        return new Queue("test.order-received");
    }

    @Bean
    Binding testBinding(Queue testQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(testQueue).to(eventsExchange).with("order.received");
    }

    /** Also a queue of integration-service. Without it, a restart would wait in the outbox forever. */
    @Bean
    Declarables testRetryQueue(TopicExchange eventsExchange) {
        Queue queue = new Queue("test.saga-retry-requested");
        return new Declarables(queue, BindingBuilder.bind(queue).to(eventsExchange).with("saga.retry.requested"));
    }

    /** The same for a route plan. */
    @Bean
    Declarables testRoutePlanQueue(TopicExchange eventsExchange) {
        Queue queue = new Queue("test.route-plan-requested");
        return new Declarables(queue, BindingBuilder.bind(queue).to(eventsExchange).with("route.plan.requested"));
    }
}
