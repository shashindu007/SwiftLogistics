package lk.swiftlogistics.order.outbox;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** EnableScheduling starts the timer of {@link OutboxPublisher}. */
@Configuration
@EnableScheduling
class OutboxConfig {

    static final String EXCHANGE = "swift.events";

    /** This service knows only the exchange. Each reader creates its own queue. */
    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EXCHANGE);
    }
}
