package lk.swiftlogistics.integration.wms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class WmsAdapterTest {

    @Autowired
    WmsAdapter wms;
    @Autowired
    WmsClient client;

    @Test
    void undoCancelsThePackageInTheWms() throws Exception {
        DeliveryOrder order = new DeliveryOrder(UUID.randomUUID(), "ORD-60003", UUID.randomUUID(), "Tea set", 2, 1200,
                "Nimal Perera", "12 Galle Road", 6.9101, 79.8508);
        await().atMost(Duration.ofSeconds(20)).ignoreExceptions().until(() -> !wms.execute(order).isBlank());

        wms.undo(order);

        assertThat(client.ask(WmsMessage.of("QUERY").with("order", "ORD-60003")).get("status")).isEqualTo("CANCELLED");
    }
}
