package lk.swiftlogistics.integration.ros;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
class RosConfig {

    /** The connection to the ROS, with its address and our key. The time limits are in application.yaml. */
    @Bean
    RestClient rosClient(RestClient.Builder builder, @Value("${ros.url}") String url,
                         @Value("${ros.api-key}") String apiKey) {
        return builder.baseUrl(url).defaultHeader("X-Api-Key", apiKey).build();
    }
}
