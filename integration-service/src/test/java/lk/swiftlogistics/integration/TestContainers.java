package lk.swiftlogistics.integration;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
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

    @Bean
    SimulatorProcess simulator() {
        return new SimulatorProcess();
    }

    /** Tells the service where the simulator is. */
    @Bean
    DynamicPropertyRegistrar simulatorAddress(SimulatorProcess simulator) {
        return settings -> {
            settings.add("cms.url", () -> "http://localhost:" + simulator.httpPort + "/cms");
            settings.add("ros.url", () -> "http://localhost:" + simulator.httpPort + "/ros");
            settings.add("ros.api-key", () -> SimulatorProcess.API_KEY);
            settings.add("wms.port", () -> simulator.wmsPort);
        };
    }
}
