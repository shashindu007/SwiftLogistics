package lk.swiftlogistics.order.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import lk.swiftlogistics.order.common.OrderChanged;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

class LiveSenderTest {

    /** orderChanged runs in the thread of the client who submits an order. */
    @Test
    void aClientNeverWaitsForRabbitMq() throws InterruptedException {
        CountDownLatch rabbitWasAsked = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        RabbitTemplate slowRabbit = mock(RabbitTemplate.class, call -> {
            rabbitWasAsked.countDown();
            never.await();
            return null;
        });
        LiveSender sender = new LiveSender(mock(JdbcClient.class, RETURNS_DEEP_STUBS), slowRabbit, new JsonMapper());

        Instant start = Instant.now();
        // More than the list can hold.
        for (int i = 0; i < 5_000; i++) {
            sender.orderChanged(new OrderChanged(UUID.randomUUID()));
        }

        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(1));
        rabbitWasAsked.await();
        sender.stop();
    }
}
