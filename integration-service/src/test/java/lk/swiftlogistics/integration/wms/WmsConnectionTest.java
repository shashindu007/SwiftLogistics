package lk.swiftlogistics.integration.wms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** Each test plays the WMS itself, so it can answer in a strange way. */
class WmsConnectionTest {

    private final List<WmsEvent> events = new CopyOnWriteArrayList<>();

    interface Behaviour {
        void answer(WmsMessageReader reader, WmsMessageWriter writer) throws IOException;
    }

    @Test
    void answersInTheWrongOrderReachTheRightQuestion() throws Exception {
        try (ServerSocket server = wmsThat((reader, writer) -> {
            WmsMessage first = reader.read().orElseThrow();
            WmsMessage second = reader.read().orElseThrow();
            writer.write(okFor(second));
            writer.write(event());
            writer.write(okFor(first));
        }); WmsConnection connection = open(server); ExecutorService threads = Executors.newFixedThreadPool(2)) {

            Future<WmsMessage> tea = threads.submit(() -> connection.ask(WmsMessage.of("QUERY").with("order", "tea")));
            Future<WmsMessage> rice = threads.submit(() -> connection.ask(WmsMessage.of("QUERY").with("order", "rice")));

            assertThat(tea.get().get("order")).isEqualTo("tea");
            assertThat(rice.get().get("order")).isEqualTo("rice");
            assertThat(events).containsExactly(new WmsEvent(5521, "PKG-1", "ORD-1", "READY"));
        }
    }

    @Test
    void aSilentWmsIsATimeoutAndNotAnEndlessWait() throws Exception {
        try (ServerSocket server = wmsThat((reader, writer) -> {
            while (reader.read().isPresent()) {
                // Reads everything and says nothing.
            }
        }); WmsConnection connection = open(server)) {

            assertThatThrownBy(() -> connection.ask(WmsMessage.of("PING"))).isInstanceOf(IOException.class)
                    .hasMessage("The WMS did not answer in time");
        }
    }

    @Test
    void whenTheConnectionBreaksTheQuestionFailsAtOnce() throws Exception {
        try (ServerSocket server = wmsThat((reader, writer) -> reader.read());
             WmsConnection connection = open(server)) {

            assertThatThrownBy(() -> connection.ask(WmsMessage.of("PING"))).isInstanceOf(IOException.class)
                    .hasMessage("The connection to the WMS broke");
            assertThat(connection.isOpen()).isFalse();
        }
    }

    /** The number of the event was not saved, so the next connection gets the event again. */
    @Test
    void whenAnEventCannotBeSavedTheConnectionEnds() throws Exception {
        try (ServerSocket server = wmsThat((reader, writer) -> {
            writer.write(event());
            reader.read();
        }); WmsConnection connection = WmsConnection.open("localhost", server.getLocalPort(), 0, event -> {
            throw new IllegalStateException("The database is down");
        })) {
            await().atMost(Duration.ofSeconds(5)).until(() -> !connection.isOpen());
        }
    }

    // ---- helpers

    private static WmsMessage event() {
        return WmsMessage.of("EVENT").with("seq", 5521).with("package", "PKG-1").with("order", "ORD-1")
                .with("status", "READY");
    }

    private WmsConnection open(ServerSocket server) throws IOException {
        return WmsConnection.open("localhost", server.getLocalPort(), 0, events::add);
    }

    private static WmsMessage okFor(WmsMessage question) throws IOException {
        return WmsMessage.of("OK").with("id", question.get("id")).with("order", question.get("order"));
    }

    /** Accepts one connection, answers the HELLO, and then does what the test wants. */
    private ServerSocket wmsThat(Behaviour behaviour) throws IOException {
        ServerSocket server = new ServerSocket(0);
        Thread.startVirtualThread(() -> {
            try (Socket socket = server.accept()) {
                WmsMessageReader reader = new WmsMessageReader(socket.getInputStream());
                WmsMessageWriter writer = new WmsMessageWriter(socket.getOutputStream());
                writer.write(WmsMessage.of("OK").with("id", reader.read().orElseThrow().get("id")));
                behaviour.answer(reader, writer);
            } catch (IOException finished) {
                // The test closed the connection.
            }
        });
        return server;
    }
}
