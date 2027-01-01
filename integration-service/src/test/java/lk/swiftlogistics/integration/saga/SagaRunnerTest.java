package lk.swiftlogistics.integration.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import lk.swiftlogistics.integration.IntegrationTest;
import lk.swiftlogistics.integration.SimulatorProcess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class SagaRunnerTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(30_000);

    record Step(String step, String status, int attempts, String reference) {
    }

    @Autowired
    Sagas sagas;
    @Autowired
    SagaRepository repository;
    @Autowired
    SagaRunner runner;
    @Autowired
    List<SagaStep> steps;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate transaction;
    @Autowired
    SimulatorProcess simulator;

    /** After this, the connection to the WMS is open, and no step needs a second attempt. */
    @BeforeEach
    void waitUntilOneOrderWorks() {
        DeliveryOrder order = newOrder();
        sagas.start(order);
        waitUntilConfirmed(order);
    }

    @AfterEach
    void repair() {
        steps.forEach(step -> simulator.turn(step.name(), "NORMAL"));
    }

    @Test
    void anOrderReachesAllThreeSystems() {
        DeliveryOrder order = newOrder();

        sagas.start(order);

        waitUntilConfirmed(order);
        assertThat(stepsOf(order)).extracting(Step::step).containsExactly("CMS", "ROS", "WMS");
        assertThat(stepsOf(order)).allMatch(step -> step.status().equals("DONE") && step.attempts() == 1);
        assertThat(stepsOf(order).stream().map(Step::reference).toList().toString())
                .matches("\\[CMS-\\d+, STOP-\\d+, PKG-\\d+]");
    }

    @Test
    void everyChangeSendsAnEventThatMatchesItsContract() throws IOException {
        DeliveryOrder order = newOrder();

        sagas.start(order);

        waitUntilConfirmed(order);
        List<String> events = eventsOf(order);
        assertThat(events).hasSize(7).extracting(event -> JsonPath.<Integer>read(event, "$.sequence"))
                .doesNotHaveDuplicates();
        assertThat(changesOf(order)).containsExactly("CMS RUNNING", "CMS DONE", "WMS RUNNING", "WMS DONE", "ROS RUNNING", "ROS DONE");
        assertThat(JsonPath.<String>read(events.getLast(), "$.type")).isEqualTo("order.confirmed");
        for (String event : events) {
            assertThat(problemsWithTheContract(event)).isEmpty();
        }
        await().atMost(LIMIT).until(() -> unsentEventsOf(order) == 0);
    }

    // ---- crashes and failures

    /** We play the copy that crashes: the CMS step is saved, but the answer of the WMS is lost. */
    @Test
    void afterACrashTheSagaContinuesAndNoSystemGetsTheOrderTwice() {
        DeliveryOrder order = newOrder();
        transaction.executeWithoutResult(status -> {
            repository.insert(order);
            nextAttempt(order, "now() + interval '1 hour'");
        });
        String cmsReference = steps.get(0).execute(order);
        sagas.stepStarts(order, "CMS");
        sagas.stepIsDone(order, "CMS", cmsReference);
        sagas.stepStarts(order, "WMS");
        String lostPackage = steps.get(1).execute(order);

        nextAttempt(order, "now()");

        waitUntilConfirmed(order);
        assertThat(stepsOf(order)).contains(
                new Step("CMS", "DONE", 1, cmsReference),
                new Step("WMS", "DONE", 2, lostPackage));
        assertThat(eventsOf(order)).hasSize(7);
    }

    @Test
    void anOrderWaitsWhileTheOtherSystemsAreDown() {
        DeliveryOrder order = newOrder();
        simulator.stop();
        try {
            sagas.start(order);

            await().atMost(LIMIT).until(() -> stepsOf(order).stream().anyMatch(step -> step.attempts() > 1));
            assertThat(statusOf(order)).isEqualTo("RUNNING");
            assertThat(jdbc.sql("SELECT last_error FROM saga_step WHERE order_id = :id").param("id", order.orderId())
                    .query(String.class).single()).isNotBlank();
        } finally {
            simulator.start();
        }

        waitUntilConfirmed(order);
        assertThat(changesOf(order)).startsWith("CMS RUNNING", "CMS WAITING", "CMS WAITING");
        assertThat(withoutWaiting(changesOf(order))).containsExactly(
                "CMS RUNNING", "CMS DONE", "WMS RUNNING", "WMS DONE", "ROS RUNNING", "ROS DONE");
    }

    /** The number of attempts and the time of the next one are in the database, so a restart does not forget them. */
    @Test
    void afterEachFailedAttemptTheNextOneComesLater() {
        DeliveryOrder order = newOrder();
        transaction.executeWithoutResult(status -> {
            repository.insert(order);
            nextAttempt(order, "now() + interval '1 hour'");
        });

        for (int seconds : List.of(2, 4, 8, 16)) {
            sagas.stepStarts(order, "CMS");
            assertThat(secondsUntilTheNextAttempt(order)).as("reservation").isBetween(25.0, 30.0);
            sagas.stepFailed(order, "CMS", "ConnectException");
            assertThat(secondsUntilTheNextAttempt(order)).isBetween(seconds - 1.0, seconds * 1.2);
        }

        nextAttempt(order, "now()");
        waitUntilConfirmed(order);
        assertThat(stepsOf(order)).extracting(Step::attempts).containsExactly(5, 1, 1);
    }

    @Test
    void aLongFailureSendsOnlyAFewEvents() throws IOException {
        DeliveryOrder order = newOrder();
        transaction.executeWithoutResult(status -> {
            repository.insert(order);
            nextAttempt(order, "now() + interval '1 hour'");
        });

        for (int attempt = 1; attempt <= 20; attempt++) {
            sagas.stepStarts(order, "CMS");
            sagas.stepFailed(order, "CMS", "ConnectException " + "x".repeat(600));
        }
        nextAttempt(order, "now() + interval '1 hour'");

        assertThat(problemsOf(order)).containsExactly(
                "CMS WAITING 1", "CMS WAITING 2", "CMS WAITING 4", "CMS WAITING 8", "CMS WAITING 16");
        for (String event : eventsOf(order)) {
            assertThat(problemsWithTheContract(event)).isEmpty();
        }
    }

    // ---- refused orders

    private static final List<String> ALL_CHANGES_OF_A_REFUSED_ORDER = List.of(
            "CMS RUNNING", "CMS DONE", "WMS RUNNING", "WMS DONE", "ROS RUNNING", "ROS REFUSED",
            "ROS UNDONE", "WMS UNDONE", "CMS UNDONE");

    @Test
    void anOrderThatTheRosRefusesIsUndoneInReverseOrder() throws IOException {
        DeliveryOrder london = newOrder(51.5);

        sagas.start(london);

        waitUntilRejected(london);
        assertThat(stepsOf(london)).hasSize(3).allMatch(step -> step.status().equals("UNDONE") && step.attempts() == 1);
        assertThat(changesOf(london)).isEqualTo(ALL_CHANGES_OF_A_REFUSED_ORDER);
        String last = eventsOf(london).getLast();
        assertThat(JsonPath.<String>read(last, "$.type")).isEqualTo("order.rejected");
        assertThat(JsonPath.<String>read(last, "$.data.reason")).isEqualTo("The address is outside the delivery area");
        for (String event : eventsOf(london)) {
            assertThat(problemsWithTheContract(event)).isEmpty();
        }
        await().atMost(LIMIT).until(() -> unsentEventsOf(london) == 0);
    }

    /** The ROS saved the first attempt, but we do not know it. So the refused step must be undone too. */
    @Test
    void aStopWhoseAnswerWasLostIsAlsoRemoved() {
        DeliveryOrder order = newOrder();
        simulator.turn("ROS", "LOSE_ANSWER");
        sagas.start(order);
        await().atMost(LIMIT).until(() -> hasFailed(order, "ROS"));
        nextAttempt(order, "now() + interval '1 hour'");
        simulator.turn("ROS", "REFUSE");
        assertThat(simulator.stopsOf(order.orderNumber())).contains("STOP-");

        nextAttempt(order, "now()");

        waitUntilRejected(order);
        assertThat(simulator.stopsOf(order.orderNumber())).isEqualTo("[]");
    }

    /** We play the copy that crashes: the WMS has cancelled the package, but this is not saved. */
    @Test
    void afterACrashTheUndoContinues() {
        DeliveryOrder order = refusedOrderThatWaits();
        sagas.undoStarts(order, "ROS");
        sagas.stepIsUndone(order, "ROS");
        sagas.undoStarts(order, "WMS");
        steps.get(1).undo(order);

        nextAttempt(order, "now()");

        waitUntilRejected(order);
        assertThat(changesOf(order)).isEqualTo(ALL_CHANGES_OF_A_REFUSED_ORDER);
    }

    @Test
    void anUndoThatFailsIsTriedAgainUntilItWorks() {
        DeliveryOrder order = refusedOrderThatWaits();
        simulator.turn("WMS", "DOWN");
        nextAttempt(order, "now()");

        await().atMost(LIMIT).until(() -> undoAttemptsOf(order, "WMS") > 1);
        assertThat(statusOf(order)).isEqualTo("UNDOING");
        assertThat(changesOf(order)).contains("WMS UNDO_WAITING");
        assertThat(withoutWaiting(changesOf(order))).as("the CMS waits for the WMS").endsWith("ROS UNDONE");

        simulator.turn("WMS", "NORMAL");
        waitUntilRejected(order);
        assertThat(withoutWaiting(changesOf(order))).isEqualTo(ALL_CHANGES_OF_A_REFUSED_ORDER);
    }

    // ---- orders that need an operator

    @Test
    void afterTenFailedUndosTheSagaNeedsAttentionAndNobodyTouchesIt() throws IOException {
        DeliveryOrder order = orderThatNeedsAttention();

        nextAttempt(order, "now()");
        runner.runDueSagas();

        assertThat(statusOf(order)).isEqualTo("NEEDS_ATTENTION");
        assertThat(undoAttemptsOf(order, "WMS")).isEqualTo(10);
        assertThat(problemsOf(order)).containsExactly("WMS UNDO_WAITING 1", "WMS UNDO_WAITING 2",
                "WMS UNDO_WAITING 4", "WMS UNDO_WAITING 8", "WMS NEEDS_ATTENTION 10");
        assertThat(problemsWithTheContract(eventsOf(order).getLast())).isEmpty();
    }

    @Test
    void afterARestartTheUndoContinuesToTheEnd() {
        DeliveryOrder order = orderThatNeedsAttention();

        sagas.restart(order.orderId(), order.orderNumber(), lastSequenceOf(order));

        waitUntilRejected(order);
        assertThat(undoAttemptsOf(order, "WMS")).as("the attempts begin with 1 again").isEqualTo(1);
        assertThat(changesOf(order)).endsWith("WMS NEEDS_ATTENTION", "WMS UNDONE", "CMS UNDONE");
    }

    @Test
    void aRestartThatNobodyNeedsChangesNothing() {
        DeliveryOrder stuck = orderThatNeedsAttention();
        sagas.restart(stuck.orderId(), stuck.orderNumber(), lastSequenceOf(stuck) - 1);
        assertThat(statusOf(stuck)).as("the request answers an older problem").isEqualTo("NEEDS_ATTENTION");

        DeliveryOrder confirmed = newOrder();
        sagas.start(confirmed);
        waitUntilConfirmed(confirmed);
        sagas.restart(confirmed.orderId(), confirmed.orderNumber(), lastSequenceOf(confirmed));
        assertThat(statusOf(confirmed)).isEqualTo("CONFIRMED");
    }

    // ---- more than one copy of the service

    @Test
    void manyRunnersAtTheSameMomentRunEachStepOnce() {
        List<DeliveryOrder> orders = Stream.generate(this::newOrder).limit(30).toList();
        transaction.executeWithoutResult(status -> orders.forEach(repository::insert));

        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) {
                threads.submit(runner::runDueSagas);
            }
        }

        for (DeliveryOrder order : orders) {
            waitUntilConfirmed(order);
            assertThat(stepsOf(order)).hasSize(3).allMatch(step -> step.attempts() == 1);
            assertThat(eventsOf(order)).hasSize(7);
        }
    }

    // ---- helpers

    private DeliveryOrder newOrder() {
        return newOrder(6.9101);
    }

    private DeliveryOrder newOrder(double latitude) {
        return new DeliveryOrder(UUID.randomUUID(), "ORD-" + LAST_NUMBER.incrementAndGet(), UUID.randomUUID(),
                "Tea set", 2, 1200, "Nimal Perera", "12 Galle Road, Colombo 03", latitude, 79.8508);
    }

    private void waitUntilConfirmed(DeliveryOrder order) {
        await().atMost(LIMIT).until(() -> statusOf(order).equals("CONFIRMED"));
    }

    private String statusOf(DeliveryOrder order) {
        return jdbc.sql("SELECT status FROM saga WHERE order_id = :id").param("id", order.orderId())
                .query(String.class).single();
    }

    /** The CMS and the WMS have this order, the ROS refused it, and the runner does not touch it yet. */
    private DeliveryOrder refusedOrderThatWaits() {
        DeliveryOrder order = newOrder(51.5);
        transaction.executeWithoutResult(status -> {
            repository.insert(order);
            nextAttempt(order, "now() + interval '1 hour'");
        });
        for (SagaStep step : steps.subList(0, 2)) {
            sagas.stepStarts(order, step.name());
            sagas.stepIsDone(order, step.name(), step.execute(order));
        }
        sagas.stepStarts(order, "ROS");
        transaction.executeWithoutResult(status -> {
            sagas.stepRefused(order, "ROS", "The address is outside the delivery area");
            nextAttempt(order, "now() + interval '1 hour'");
        });
        return order;
    }

    /** The ROS refused the order, and the WMS did not cancel it in 10 attempts. */
    private DeliveryOrder orderThatNeedsAttention() {
        DeliveryOrder order = refusedOrderThatWaits();
        sagas.undoStarts(order, "ROS");
        sagas.stepIsUndone(order, "ROS");
        for (int attempt = 1; attempt <= 10; attempt++) {
            sagas.undoStarts(order, "WMS");
            sagas.undoFailed(order, "WMS", "ConnectException");
        }
        return order;
    }

    private int lastSequenceOf(DeliveryOrder order) {
        return jdbc.sql("SELECT last_sequence FROM saga WHERE order_id = :id").param("id", order.orderId())
                .query(Integer.class).single();
    }

    private void waitUntilRejected(DeliveryOrder order) {
        await().atMost(LIMIT).until(() -> statusOf(order).equals("REJECTED"));
    }

    private boolean hasFailed(DeliveryOrder order, String step) {
        return jdbc.sql("SELECT count(last_error) FROM saga_step WHERE order_id = :id AND step = :step")
                .param("id", order.orderId()).param("step", step).query(Integer.class).single() == 1;
    }

    private int undoAttemptsOf(DeliveryOrder order, String step) {
        return jdbc.sql("SELECT undo_attempts FROM saga_step WHERE order_id = :id AND step = :step")
                .param("id", order.orderId()).param("step", step).query(Integer.class).single();
    }

    /** For example "CMS RUNNING", in the order in which they happened. */
    private List<String> changesOf(DeliveryOrder order) {
        return eventsOf(order).stream()
                .filter(event -> JsonPath.read(event, "$.type").equals("saga.step.changed"))
                .map(event -> JsonPath.read(event, "$.data.step") + " " + JsonPath.read(event, "$.data.status"))
                .toList();
    }

    /** How often a step waits depends on the time, so some tests do not look at it. */
    private List<String> withoutWaiting(List<String> changes) {
        return changes.stream().filter(change -> !change.endsWith("WAITING")).toList();
    }

    /** The changes with an error and the number of the attempt, for example "CMS WAITING 2". */
    private List<String> problemsOf(DeliveryOrder order) {
        return eventsOf(order).stream()
                .filter(event -> event.contains("\"error\""))
                .map(event -> JsonPath.read(event, "$.data.step") + " " + JsonPath.read(event, "$.data.status")
                        + " " + JsonPath.read(event, "$.data.attempt"))
                .toList();
    }

    private List<Step> stepsOf(DeliveryOrder order) {
        return jdbc.sql("SELECT step, status, attempts, reference FROM saga_step WHERE order_id = :id ORDER BY step")
                .param("id", order.orderId()).query(Step.class).list();
    }

    /** Without the events of the warehouse, because they can come at any time. WmsEventsTest tests them. */
    private List<String> eventsOf(DeliveryOrder order) {
        return jdbc.sql("""
                        SELECT payload FROM outbox WHERE order_id = :id AND type <> 'package.status.changed'
                        ORDER BY (payload::json ->> 'sequence')::int
                        """)
                .param("id", order.orderId()).query(String.class).list();
    }

    private long unsentEventsOf(DeliveryOrder order) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE order_id = :id AND sent_at IS NULL")
                .param("id", order.orderId()).query(Long.class).single();
    }

    private double secondsUntilTheNextAttempt(DeliveryOrder order) {
        return jdbc.sql("SELECT extract(epoch FROM next_attempt_at - clock_timestamp()) FROM saga WHERE order_id = :id")
                .param("id", order.orderId()).query(Double.class).single();
    }

    private void nextAttempt(DeliveryOrder order, String time) {
        jdbc.sql("UPDATE saga SET next_attempt_at = " + time + " WHERE order_id = :id")
                .param("id", order.orderId()).update();
    }

    private List<com.networknt.schema.Error> problemsWithTheContract(String event) throws IOException {
        String type = JsonPath.read(event, "$.type");
        String contract = Files.readString(Path.of("../contracts/events/" + type + ".v1.schema.json"));
        Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(contract);
        return schema.validate(event, InputFormat.JSON);
    }
}
