package lk.swiftlogistics.order.live;

import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Base64UrlNamingStrategy;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * A user can be connected to any copy of this service. So every copy has its own queue and gets every message.
 * RabbitMQ deletes the queue when the copy stops.
 */
@Configuration
class LiveQueue {

    static final String EXCHANGE = "swift.live";

    @Bean
    FanoutExchange liveExchange() {
        return new FanoutExchange(EXCHANGE);
    }

    @Bean
    AnonymousQueue liveMessages() {
        return new AnonymousQueue(new Base64UrlNamingStrategy("orders.live."));
    }

    @Bean
    Binding liveBinding(AnonymousQueue liveMessages, FanoutExchange liveExchange) {
        return BindingBuilder.bind(liveMessages).to(liveExchange);
    }
}
