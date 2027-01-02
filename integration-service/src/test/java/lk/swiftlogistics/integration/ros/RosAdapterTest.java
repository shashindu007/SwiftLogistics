package lk.swiftlogistics.integration.ros;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SilentServer;
import lk.swiftlogistics.integration.SimulatorProcess;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.StepRefusedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClient;

@IntegrationTest
class RosAdapterTest {

    @Autowired
    RestClient.Builder builder;

    @Autowired
    RosAdapter ros;
    @Autowired
    SimulatorProcess simulator;

    @Test
    void undoRemovesTheStopFromTheRos() {
        DeliveryOrder order = new DeliveryOrder(UUID.randomUUID(), "ORD-60002", UUID.randomUUID(), "Tea set", 2, 1200,
                "Nimal Perera", "12 Galle Road", 6.9101, 79.8508);
        String stopId = ros.execute(order);
        assertThat(simulator.stopsOf("ORD-60002")).contains(stopId);

        ros.undo(order);

        assertThat(simulator.stopsOf("ORD-60002")).isEqualTo("[]");
    }

    @Test
    void aSystemThatHangsIsATemporaryErrorAfterAShortTime() throws Exception {
        DeliveryOrder order = new DeliveryOrder(UUID.randomUUID(), "ORD-1", UUID.randomUUID(), "Tea set", 2, 1200,
                "Nimal Perera", "12 Galle Road", 6.9101, 79.8508);

        try (SilentServer server = new SilentServer()) {
            RosAdapter adapter = new RosAdapter(builder.baseUrl(server.url()).build());
            Instant start = Instant.now();

            assertThat(catchThrowable(() -> adapter.execute(order)))
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(StepRefusedException.class);

            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(9));
        }
    }
}
