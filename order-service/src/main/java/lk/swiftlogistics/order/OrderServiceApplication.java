package lk.swiftlogistics.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(OrderServiceApplication.class);
        // Without this check the service starts with a missing password and fails later, at the first query.
        app.addInitializers(context ->
                context.getEnvironment().setRequiredProperties(
                        "ORDERS_DB_PASSWORD", "JWT_SECRET", "RABBITMQ_USER", "RABBITMQ_PASSWORD"));
        app.run(args);
    }
}
