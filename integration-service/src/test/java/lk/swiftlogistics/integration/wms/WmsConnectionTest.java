package lk.swiftlogistics.integration.wms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** Each test plays the WMS itself, so it can answer in a strange way. */
class WmsConnectionTest {

    interface Behaviour {
        void answer(WmsMessageReader reader, WmsMessageWriter writer) throws IOException;
    }

    @Test
    void answersInTheWrongOrderReachTheRightQuestion() throws Exception {
        try (ServerSocket server = wmsThat((reader, writer) -> {
            WmsMessage first = reader.read().orElseThrow();
            WmsMessage second = reader.read().orElseThrow();
            writer.write(okFor(second));
            writer.write(WmsMessage.of("EVENT").with("seq", 1));
            writer.write(okFor(first));
        }); WmsConnection connection = open(server); ExecutorService threads = Executors.newFixedThreadPool(2)) {

            Future<WmsMessage> tea = threads.submit(() -> connection.ask(WmsMessage.of("QUERY").with("order", "tea")));
            Future<WmsMessage> rice = threads.submit(() -> connection.ask(WmsMessage.of("QUERY").with("order", "rice")));

            assertThat(tea.get().get("order")).isEqualTo("tea");
            assertThat(rice.get().get("order")).isEqualTo("rice");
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

    // ---- helpers

    private WmsConnection open(ServerSocket server) throws IOException {
        return WmsConnection.open("localhost", server.getLocalPort());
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
