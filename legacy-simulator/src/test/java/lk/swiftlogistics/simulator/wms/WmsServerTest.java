package lk.swiftlogistics.simulator.wms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.simulator.SimulatorTest;
import lk.swiftlogistics.simulator.control.FailureMode;
import lk.swiftlogistics.simulator.control.LegacySystem;
import lk.swiftlogistics.simulator.control.Switches;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** Talks to the WMS over a real TCP connection. */
@SimulatorTest
class WmsServerTest {

    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(2000);
    /** With this number a client gets only new events. */
    private static final long NO_OLD_EVENTS = Long.MAX_VALUE - 1;

    @Autowired
    WmsServer server;
    @Autowired
    MockMvcTester mvc;
    @Autowired
    Switches switches;

    @AfterEach
    void repair() {
        switches.set(LegacySystem.WMS, FailureMode.NORMAL);
    }

    @Test
    void aPackageIsRegisteredAndCanBeFound() throws IOException {
        try (Client client = new Client(NO_OLD_EVENTS)) {
            String order = newOrder();

            WmsMessage registered = client.ask(register(order, order + "-WMS", 1200));
            WmsMessage found = client.ask(WmsMessage.of("QUERY").with("order", order));

            assertThat(registered.type()).isEqualTo("OK");
            assertThat(registered.get("package")).as("starts with the time").matches("PKG-\\d{13}");
            assertThat(found.get("package")).isEqualTo(registered.get("package"));
            assertThat(found.get("status")).isIn("REGISTERED", "READY");
        }
    }

    @Test
    void theComparisonSeesOnlyActivePackagesAlsoWhileTheWmsIsDown() throws IOException {
        String active = newOrder();
        String cancelled = newOrder();
        try (Client client = new Client(NO_OLD_EVENTS)) {
            client.ask(register(active, active + "-WMS", 1200));
            String number = client.ask(register(cancelled, cancelled + "-WMS", 1200)).get("package");
            client.ask(WmsMessage.of("CANCEL").with("package", number));
        }
        switches.set(LegacySystem.WMS, FailureMode.DOWN);

        assertThat(mvc.get().uri("/simulator/orders/WMS")).hasStatusOk().bodyJson().extractingPath("$").asArray()
                .containsOnlyOnce(active).doesNotContain(cancelled);
    }

    // ---- the same request more than once

    @Test
    void tenEqualRequestsOnTenConnectionsRegisterOnePackage() throws Exception {
        String order = newOrder();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                answers.add(threads.submit(() -> {
                    try (Client client = new Client(NO_OLD_EVENTS)) {
                        start.await();
                        return client.ask(register(order, order + "-WMS", 1200)).get("package");
                    }
                }));
            }
            start.countDown();
        }

        Set<String> packages = new HashSet<>();
        for (Future<String> answer : answers) {
            packages.add(answer.get());
        }
        assertThat(packages).hasSize(1);
    }

    @Test
    void aKeyOrAnOrderCannotBeUsedForAnotherPackage() throws IOException {
        try (Client client = new Client(NO_OLD_EVENTS)) {
            String order = newOrder();
            client.ask(register(order, order + "-WMS", 1200));

            assertRefused(client.ask(register(order, order + "-WMS", 999)), "KEY_USED_FOR_ANOTHER_PACKAGE");
            assertRefused(client.ask(register(order, "another-key-" + order, 1200)), "ORDER_ALREADY_REGISTERED");
        }
    }

    @Test
    void aPackageCanBeCancelledTwiceAndIsNotPacked() throws Exception {
        try (Client client = new Client(NO_OLD_EVENTS)) {
            String order = newOrder();
            String number = client.ask(register(order, order + "-WMS", 1200)).get("package");

            assertThat(client.ask(WmsMessage.of("CANCEL").with("package", number)).type()).isEqualTo("OK");
            assertThat(client.ask(WmsMessage.of("CANCEL").with("package", number)).type()).isEqualTo("OK");

            assertThat(client.ask(WmsMessage.of("QUERY").with("order", order)).get("status")).isEqualTo("CANCELLED");
            assertThat(mvc.post().uri("/simulator/wms/packages/" + number + "/load")).hasStatus(HttpStatus.CONFLICT);
        }
    }

    // ---- events

    @Test
    void aPackageGetsReadyByItselfAndIsLoadedByHand() throws IOException {
        try (Client client = new Client(0)) {
            String order = newOrder();
            String number = client.ask(register(order, order + "-WMS", 1200)).get("package");

            WmsMessage ready = client.nextEventOf(order);
            assertThat(mvc.post().uri("/simulator/wms/packages/" + number + "/load")).hasStatus(HttpStatus.NO_CONTENT);
            WmsMessage loaded = client.nextEventOf(order);

            assertThat(ready.get("status")).isEqualTo("READY");
            assertThat(ready.get("package")).isEqualTo(number);
            assertThat(loaded.get("status")).isEqualTo("LOADED");
            assertThat(Long.parseLong(loaded.get("seq"))).isGreaterThan(Long.parseLong(ready.get("seq")));
        }
    }

    @Test
    void afterANewConnectionTheMissedEventsAreSent() throws IOException {
        String order = newOrder();
        String number;
        String lastSeq;
        try (Client client = new Client(0)) {
            number = client.ask(register(order, order + "-WMS", 1200)).get("package");
            lastSeq = client.nextEventOf(order).get("seq");
        }
        // Nobody is connected now.
        assertThat(mvc.post().uri("/simulator/wms/packages/" + number + "/load")).hasStatus(HttpStatus.NO_CONTENT);

        try (Client client = new Client(Long.parseLong(lastSeq))) {
            assertThat(client.nextEventOf(order).get("status")).isEqualTo("LOADED");
        }
    }

    // ---- wrong messages

    @Test
    void aWrongQuestionIsRefusedAndTheConnectionStaysOpen() throws IOException {
        try (Client client = new Client(NO_OLD_EVENTS)) {
            assertRefused(client.ask(WmsMessage.of("DANCE")), "INVALID_MESSAGE");
            assertRefused(client.ask(WmsMessage.of("REGISTER").with("key", "k")), "INVALID_MESSAGE");
            assertRefused(client.ask(register("ORD-1", "k", 1).with("weightGrams", "heavy")), "INVALID_MESSAGE");
            assertRefused(client.ask(WmsMessage.of("QUERY").with("order", "ORD-0")), "UNKNOWN_PACKAGE");
            assertThat(client.ask(WmsMessage.of("PING")).type()).isEqualTo("PONG");
        }
    }

    @Test
    void aConnectionWithoutHelloIsClosed() throws IOException {
        try (Socket socket = new Socket("localhost", server.port())) {
            socket.setSoTimeout(10_000);
            new WmsMessageWriter(socket.getOutputStream()).write(WmsMessage.of("PING").with("id", 1));

            assertThat(new WmsMessageReader(socket.getInputStream()).read()).isEmpty();
        }
    }

    // ---- switches

    @Test
    void aWmsThatIsDownClosesEveryConnectionAndAcceptsNoNewOne() throws IOException {
        int port = server.port();
        try (Client client = new Client(NO_OLD_EVENTS)) {
            switches.set(LegacySystem.WMS, FailureMode.DOWN);

            assertThatThrownBy(() -> client.ask(WmsMessage.of("PING"))).isInstanceOfAny(
                    IOException.class, NoSuchElementException.class);
            assertThatThrownBy(() -> new Socket("localhost", port).close()).isInstanceOf(IOException.class);
        }

        switches.set(LegacySystem.WMS, FailureMode.NORMAL);
        try (Client client = new Client(NO_OLD_EVENTS)) {
            assertThat(client.ask(WmsMessage.of("PING")).type()).isEqualTo("PONG");
        }
    }

    @Test
    void aSlowWmsStillAnswersAPingAtOnce() throws IOException {
        try (Client client = new Client(NO_OLD_EVENTS)) {
            switches.set(LegacySystem.WMS, FailureMode.SLOW);
            String order = newOrder();

            client.writer.write(register(order, order + "-WMS", 1200).with("id", "slow"));

            assertThat(client.ask(WmsMessage.of("PING")).type()).isEqualTo("PONG");
            assertThat(client.nextAnswer().get("id")).isEqualTo("slow");
        }
    }

    @Test
    void aWmsThatRefusesSaysNoOnlyToNewPackages() throws IOException {
        try (Client client = new Client(NO_OLD_EVENTS)) {
            String known = newOrder();
            String number = client.ask(register(known, known + "-WMS", 1200)).get("package");
            switches.set(LegacySystem.WMS, FailureMode.REFUSE);

            assertRefused(client.ask(register(newOrder(), "key", 1200)), "NOT_ACCEPTED");
            assertThat(client.ask(WmsMessage.of("CANCEL").with("package", number)).type()).isEqualTo("OK");
        }
    }

    @Test
    void whenTheAnswerIsLostThePackageIsStillRegistered() throws IOException {
        String order = newOrder();
        switches.set(LegacySystem.WMS, FailureMode.LOSE_ANSWER);
        try (Client client = new Client(NO_OLD_EVENTS)) {
            assertThatThrownBy(() -> client.ask(register(order, order + "-WMS", 1200))).isInstanceOfAny(
                    IOException.class, NoSuchElementException.class);
        }

        switches.set(LegacySystem.WMS, FailureMode.NORMAL);
        try (Client client = new Client(NO_OLD_EVENTS)) {
            assertThat(client.ask(WmsMessage.of("QUERY").with("order", order)).type()).isEqualTo("OK");
        }
    }

    // ---- helpers

    private String newOrder() {
        return "ORD-" + LAST_NUMBER.incrementAndGet();
    }

    private WmsMessage register(String order, String key, int weightGrams) {
        return WmsMessage.of("REGISTER").with("key", key).with("order", order).with("weightGrams", weightGrams);
    }

    private void assertRefused(WmsMessage answer, String code) throws IOException {
        assertThat(answer.type()).isEqualTo("REFUSED");
        assertThat(answer.get("code")).isEqualTo(code);
        assertThat(answer.get("reason")).isNotBlank();
    }

    /** A very simple client: asks one question and waits for its answer. */
    private class Client implements AutoCloseable {

        private final Socket socket = new Socket("localhost", server.port());
        private final WmsMessageReader reader = new WmsMessageReader(socket.getInputStream());
        private final WmsMessageWriter writer = new WmsMessageWriter(socket.getOutputStream());
        private final List<WmsMessage> events = new ArrayList<>();
        private int lastId;

        Client(long after) throws IOException {
            socket.setSoTimeout(10_000);
            assertThat(ask(WmsMessage.of("HELLO").with("after", after)).type()).isEqualTo("OK");
        }

        WmsMessage ask(WmsMessage question) throws IOException {
            String id = String.valueOf(++lastId);
            writer.write(question.with("id", id));
            WmsMessage answer = nextAnswer();
            assertThat(answer.get("id")).isEqualTo(id);
            return answer;
        }

        /** Events can come at any time, also between a question and its answer. */
        WmsMessage nextAnswer() throws IOException {
            WmsMessage message = reader.read().orElseThrow();
            while (message.type().equals("EVENT")) {
                events.add(message);
                message = reader.read().orElseThrow();
            }
            return message;
        }

        WmsMessage nextEventOf(String order) throws IOException {
            while (true) {
                WmsMessage event = events.isEmpty() ? reader.read().orElseThrow() : events.removeFirst();
                if (event.get("order").equals(order)) {
                    return event;
                }
            }
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
