package lk.swiftlogistics.order.events;

import java.util.ArrayList;
import java.util.List;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;

/** Describes a queue for events together with its dead letter queue. The settings are the same as in integration-service. */
public final class EventQueues {

    private EventQueues() {
    }

    /** Do not change these settings: an existing queue cannot get other settings. */
    public static Declarables create(String name, String deadName, TopicExchange eventsExchange, String... eventTypes) {
        DirectExchange deadLetters = new DirectExchange("swift.dead-letters");
        Queue dead = QueueBuilder.durable(deadName).quorum().build();
        Queue queue = QueueBuilder.durable(name)
                .quorum()
                .deadLetterExchange(deadLetters.getName())
                .deadLetterRoutingKey(deadName)
                .withArgument("x-dead-letter-strategy", "at-least-once")
                .overflow(QueueBuilder.Overflow.rejectPublish)
                .build();
        List<Declarable> all = new ArrayList<>(List.of(deadLetters, dead, queue,
                BindingBuilder.bind(dead).to(deadLetters).with(deadName)));
        for (String type : eventTypes) {
            all.add(BindingBuilder.bind(queue).to(eventsExchange).with(type));
        }
        return new Declarables(all);
    }
}
