package lk.swiftlogistics.integration.cms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SilentServer;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.StepRefusedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webservices.client.WebServiceTemplateBuilder;

@IntegrationTest
class CmsAdapterTest {

    @Autowired
    WebServiceTemplateBuilder builder;

    @Test
    void aSystemThatHangsIsATemporaryErrorAfterAShortTime() throws Exception {
        DeliveryOrder order = new DeliveryOrder(UUID.randomUUID(), "ORD-1", UUID.randomUUID(), "Tea set", 2, 1200,
                "Nimal Perera", "12 Galle Road", 6.9101, 79.8508);

        try (SilentServer server = new SilentServer()) {
            CmsAdapter adapter = new CmsAdapter(builder, server.url());
            Instant start = Instant.now();

            assertThat(catchThrowable(() -> adapter.execute(order)))
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(StepRefusedException.class);

            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(9));
        }
    }
}
