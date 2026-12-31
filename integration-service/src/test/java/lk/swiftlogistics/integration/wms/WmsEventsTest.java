package lk.swiftlogistics.integration.wms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SimulatorProcess;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.Sagas;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class WmsEventsTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(40_000);

    @Autowired
    Sagas sagas;
    @Autowired
    WmsEvents events;
    @Autowired
    WmsClient client;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate transaction;
    @Autowired
    SimulatorProcess simulator;

    private DeliveryOrder order;
    private String packageNumber;

    /** Every test starts with an order that the warehouse has packed. */
    @BeforeEach
    void waitForAPackedOrder() {
        order = new DeliveryOrder(UUID.randomUUID(), "ORD-" + LAST_NUMBER.incrementAndGet(), UUID.randomUUID(),
                "Tea set", 2, 1200, "Nimal Perera", "12 Galle Road, Colombo 03", 6.9101, 79.8508);
        sagas.start(order);
        await().atMost(LIMIT).until(() -> !packageEvents().isEmpty());
        packageNumber = JsonPath.read(packageEvents().getFirst(), "$.data.packageNumber");
    }

    @Test
    void aPackedAndLoadedPackageSendsTwoEventsThatMatchTheContract() throws Exception {
        simulator.load(packageNumber);

        await().atMost(LIMIT).until(() -> packageEvents().size() == 2);
        assertThat(packageEvents()).extracting(event -> JsonPath.<String>read(event, "$.data.status"))
                .containsExactly("READY", "LOADED");
        String contract = Files.readString(Path.of("../contracts/events/package.status.changed.v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        for (String event : packageEvents()) {
            assertThat(schema.validate(event, InputFormat.JSON)).isEmpty();
        }
    }

    @Test
    void anEventThatHappensWithoutAConnectionArrivesLater() throws Exception {
        client.disconnect();

        simulator.load(packageNumber);

        await().atMost(LIMIT).until(() -> packageEvents().size() == 2);
    }

    @Test
    void theSameEventAndAnOlderEventAreIgnored() {
        withInventedNumbers(next -> {
            events.handle(new WmsEvent(next, packageNumber, order.orderNumber(), "LOADED"));
            events.handle(new WmsEvent(next, packageNumber, order.orderNumber(), "LOADED"));
            events.handle(new WmsEvent(next - 1, packageNumber, order.orderNumber(), "READY"));

            assertThat(packageEvents()).hasSize(2);
            assertThat(events.lastSeq()).isEqualTo(next);
        });
    }

    @Test
    void anEventForAnUnknownOrderChangesOnlyTheNumber() {
        withInventedNumbers(next -> {
            events.handle(new WmsEvent(next, "PKG-1", "ORD-999999", "READY"));

            assertThat(events.lastSeq()).isEqualTo(next);
        });
    }

    /** Everything is undone at the end. Otherwise the next real event of the WMS could have the same number. */
    private void withInventedNumbers(LongConsumer test) {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            test.accept(events.lastSeq() + 1);
        });
    }

    private List<String> packageEvents() {
        return jdbc.sql("""
                        SELECT payload FROM outbox WHERE order_id = :id AND type = 'package.status.changed'
                        ORDER BY created_at
                        """)
                .param("id", order.orderId()).query(String.class).list();
    }
}
