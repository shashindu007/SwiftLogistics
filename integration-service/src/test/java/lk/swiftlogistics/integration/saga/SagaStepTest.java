package lk.swiftlogistics.integration.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SimulatorProcess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Every adapter must keep the rules of SagaStep. So the same tests run against the real CMS, WMS and ROS. */
@IntegrationTest
class SagaStepTest {

    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(20_000);

    @Autowired
    List<SagaStep> steps;
    @Autowired
    SimulatorProcess simulator;

    @BeforeEach
    void waitForTheWms() {
        await().atMost(Duration.ofSeconds(20)).ignoreExceptions().until(() -> step("WMS").execute(newOrder()) != null);
    }

    @AfterEach
    void repair() {
        steps.forEach(step -> simulator.turn(step.name(), "NORMAL"));
    }

    @Test
    void theStepsRunInTheRightOrder() {
        assertThat(steps).extracting(SagaStep::name).containsExactly("CMS", "WMS", "ROS");
    }

    @Test
    void theSameOrderTwiceGivesTheSameReference() {
        DeliveryOrder order = newOrder();

        List<String> first = steps.stream().map(step -> step.execute(order)).toList();
        List<String> second = steps.stream().map(step -> step.execute(order)).toList();

        assertThat(String.join(" ", first)).matches("CMS-\\d+ PKG-\\d+ STOP-\\d+");
        assertThat(second).isEqualTo(first);
    }

    @Test
    void aRefusedOrderIsAPermanentError() {
        DeliveryOrder order = newOrder();
        DeliveryOrder changed = order(order.orderNumber(), order.weightGrams() + 1, 6.9101);

        for (SagaStep step : steps) {
            step.execute(order);
            assertThatThrownBy(() -> step.execute(changed)).as(step.name())
                    .isInstanceOf(StepRefusedException.class).hasMessageContaining("already used");
        }
    }

    @Test
    void anAddressInLondonIsRefusedWithAReason() {
        DeliveryOrder london = order(newOrder().orderNumber(), 1200, 51.5);

        assertThatThrownBy(() -> step("ROS").execute(london))
                .isInstanceOf(StepRefusedException.class).hasMessage("The address is outside the delivery area");
    }

    /** The most important rule: a system with a problem must never cancel a good order. */
    @ParameterizedTest
    @ValueSource(strings = {"CMS", "WMS", "ROS"})
    void onlyAClearNoIsAPermanentError(String system) {
        for (String mode : List.of("DOWN", "SLOW", "LOSE_ANSWER")) {
            DeliveryOrder order = newOrder();
            simulator.turn(system, mode);
            assertThat(catchThrowable(() -> step(system).execute(order))).as(mode)
                    .isInstanceOf(RuntimeException.class).isNotInstanceOf(StepRefusedException.class);

            simulator.turn(system, "NORMAL");
            await().atMost(Duration.ofSeconds(20)).ignoreExceptions()
                    .until(() -> !step(system).execute(order).isBlank());
        }

        simulator.turn(system, "REFUSE");
        assertThatThrownBy(() -> step(system).execute(newOrder()))
                .isInstanceOf(StepRefusedException.class).hasMessageNotContaining("No reason was given");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CMS", "WMS", "ROS"})
    void undoIsSafeToRepeatAndNeedsNoReference(String system) {
        DeliveryOrder order = newOrder();
        step(system).undo(order); // This system has never heard of the order.

        step(system).execute(order);
        step(system).undo(order);
        step(system).undo(order);

        simulator.turn(system, "DOWN");
        assertThat(catchThrowable(() -> step(system).undo(order))).as("the order can still be there")
                .isInstanceOf(RuntimeException.class);
    }

    /** "Not active" and "we do not know" must be different answers. The comparison needs this. */
    @ParameterizedTest
    @ValueSource(strings = {"CMS", "WMS", "ROS"})
    void findReturnsTheReferenceOnlyWhileTheOrderIsActive(String system) {
        DeliveryOrder order = newOrder();
        assertThat(step(system).find(order.orderNumber())).as("unknown").isEmpty();

        String reference = step(system).execute(order);
        assertThat(step(system).find(order.orderNumber())).contains(reference);

        simulator.turn(system, "DOWN");
        assertThat(catchThrowable(() -> step(system).find(order.orderNumber()))).isInstanceOf(RuntimeException.class);

        simulator.turn(system, "NORMAL");
        await().atMost(Duration.ofSeconds(20)).ignoreExceptions().untilAsserted(() -> step(system).undo(order));
        assertThat(step(system).find(order.orderNumber())).as("cancelled").isEmpty();
    }

    @Test
    void aStoppedSystemIsATemporaryErrorAndWorksAgainLater() {
        simulator.stop();
        try {
            for (SagaStep step : steps) {
                assertThat(catchThrowable(() -> step.execute(newOrder()))).as(step.name())
                        .isInstanceOf(RuntimeException.class).isNotInstanceOf(StepRefusedException.class);
            }
        } finally {
            simulator.start();
        }

        waitForTheWms();
        for (SagaStep step : steps) {
            assertThat(step.execute(newOrder())).as(step.name()).isNotBlank();
        }
    }

    // ---- helpers

    private SagaStep step(String name) {
        return steps.stream().filter(step -> step.name().equals(name)).findFirst().orElseThrow();
    }

    private DeliveryOrder newOrder() {
        return order("ORD-" + LAST_NUMBER.incrementAndGet(), 1200, 6.9101);
    }

    /** The text has characters with a meaning in XML and in the WMS protocol, and Sinhala letters. */
    private DeliveryOrder order(String orderNumber, int weightGrams, double latitude) {
        return new DeliveryOrder(UUID.randomUUID(), orderNumber, new UUID(0, 1), "Cups & <plates> | 100%", 2,
                weightGrams, "Nimal Perera", "12, ගාලු පාර, Colombo 03", latitude, 79.8508);
    }
}
