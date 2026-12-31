package lk.swiftlogistics.integration;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class IntegrationServiceApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(IntegrationServiceApplication.class);
        // Without this check a missing password looks like a wrong password.
        app.addInitializers(context ->
                context.getEnvironment().setRequiredProperties(
                        "INTEGRATION_DB_PASSWORD", "RABBITMQ_USER", "RABBITMQ_PASSWORD", "ROS_API_KEY"));
        app.run(args);
    }
}
