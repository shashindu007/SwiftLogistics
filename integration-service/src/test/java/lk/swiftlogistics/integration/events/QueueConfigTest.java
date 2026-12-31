package lk.swiftlogistics.integration.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.rabbitmq.client.GetResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import lk.swiftlogistics.integration.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class QueueConfigTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin rabbitAdmin;

    @BeforeEach
    void startWithEmptyQueues() {
        rabbitAdmin.purgeQueue(QueueConfig.ORDER_RECEIVED_QUEUE, false);
        rabbitAdmin.purgeQueue(QueueConfig.ORDER_RECEIVED_DEAD_QUEUE, false);
    }

    @Test
    void aNewOrderWaitsInTheQueue() {
        rabbit.convertAndSend("swift.events", "order.received", "an order");

        assertThat(textOf(rabbit.receive(QueueConfig.ORDER_RECEIVED_QUEUE, LIMIT.toMillis()))).isEqualTo("an order");
    }

    @Test
    void aRefusedMessageGoesToTheDeadLetterQueue() {
        rabbit.convertAndSend("swift.events", "order.received", "a broken order");

        refuse(QueueConfig.ORDER_RECEIVED_QUEUE);

        assertThat(textOf(rabbit.receive(QueueConfig.ORDER_RECEIVED_DEAD_QUEUE, LIMIT.toMillis())))
                .isEqualTo("a broken order");
        assertThat(rabbit.receive(QueueConfig.ORDER_RECEIVED_QUEUE)).isNull();
    }

    /** Takes one message and says: I cannot handle it, and do not send it to me again. */
    private void refuse(String queue) {
        await().atMost(LIMIT).until(() -> rabbit.execute(channel -> {
            GetResponse message = channel.basicGet(queue, false);
            if (message == null) {
                return false;
            }
            channel.basicReject(message.getEnvelope().getDeliveryTag(), false);
            return true;
        }));
    }

    private String textOf(Message message) {
        assertThat(message).as("a message in the queue").isNotNull();
        return new String(message.getBody(), StandardCharsets.UTF_8);
    }
}
