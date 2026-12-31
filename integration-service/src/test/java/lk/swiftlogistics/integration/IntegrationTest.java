package lk.swiftlogistics.integration;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/** Starts the whole service with a real PostgreSQL, a real RabbitMQ and the simulator. All test classes share one service. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
// Starts the containers at the same time, not one after the other.
@SpringBootTest(properties = "spring.testcontainers.beans.startup=parallel")
@AutoConfigureMockMvc
@Import(TestContainers.class)
public @interface IntegrationTest {
}
