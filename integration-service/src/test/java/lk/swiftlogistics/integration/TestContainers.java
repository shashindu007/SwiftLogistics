package lk.swiftlogistics.integration;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@TestConfiguration(proxyBeanMethods = false)
class TestContainers {

    /** ServiceConnection gives the address and the password of the container to Spring. */
    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitMq() {
        return new RabbitMQContainer("rabbitmq:4.4.2-management-alpine");
    }
}
