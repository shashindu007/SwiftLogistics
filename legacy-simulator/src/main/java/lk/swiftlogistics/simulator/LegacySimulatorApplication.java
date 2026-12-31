package lk.swiftlogistics.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class LegacySimulatorApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(LegacySimulatorApplication.class);
        // Without this check a missing key looks like a wrong key.
        app.addInitializers(context -> context.getEnvironment().setRequiredProperties("ROS_API_KEY"));
        app.run(args);
    }
}
