package lk.swiftlogistics.integration.wms;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One open TCP connection to the WMS. Many threads can ask at the same time.
 * One thread reads all answers and gives each answer to the question with the same id.
 */
class WmsConnection implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(WmsConnection.class);
    private static final int CONNECT_LIMIT_MILLIS = 2_000;
    private static final int ANSWER_LIMIT_MILLIS = 5_000;

    private final Socket socket;
    private final WmsMessageWriter writer;
    private final Consumer<WmsEvent> onEvent;
    private final Map<String, CompletableFuture<WmsMessage>> waiting = new ConcurrentHashMap<>();
    private final AtomicLong lastId = new AtomicLong();

    private WmsConnection(Socket socket, Consumer<WmsEvent> onEvent) throws IOException {
        this.socket = socket;
        this.onEvent = onEvent;
        this.writer = new WmsMessageWriter(socket.getOutputStream());
    }

    /** The WMS sends all events with a number higher than lastSeq, and then every new one. */
    static WmsConnection open(String host, int port, long lastSeq, Consumer<WmsEvent> onEvent) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_LIMIT_MILLIS);
            WmsConnection connection = new WmsConnection(socket, onEvent);
            WmsMessageReader reader = new WmsMessageReader(socket.getInputStream());
            Thread.startVirtualThread(() -> connection.readAll(reader));
            connection.ask(WmsMessage.of("HELLO").with("after", lastSeq));
            return connection;
        } catch (IOException problem) {
            socket.close();
            throw problem;
        }
    }

    /** Sends a question and waits for its answer, but not longer than the limit. */
    WmsMessage ask(WmsMessage question) throws IOException {
        String id = Long.toString(lastId.incrementAndGet());
        CompletableFuture<WmsMessage> answer = new CompletableFuture<>();
        waiting.put(id, answer);
        try {
            writer.write(question.with("id", id));
            return answer.get(ANSWER_LIMIT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            throw new SocketTimeoutException("The WMS did not answer in time");
        } catch (ExecutionException exception) {
            throw new IOException("The connection to the WMS broke", exception.getCause());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Stopped while waiting for the WMS");
        } finally {
            waiting.remove(id);
        }
    }

    boolean isOpen() {
        return !socket.isClosed();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

    private void readAll(WmsMessageReader reader) {
        Exception reason = new IOException("The WMS closed the connection");
        try (socket) {
            Optional<WmsMessage> message = reader.read();
            while (message.isPresent()) {
                receive(message.get());
                message = reader.read();
            }
        } catch (IOException | RuntimeException problem) {
            // Also when an event could not be saved. The next connection asks for this event again.
            log.warn("The connection to the WMS ends: {}", problem.getMessage());
            reason = problem;
        }
        // The socket is closed now, so no new question can start to wait. The old ones must not wait for nothing.
        for (CompletableFuture<WmsMessage> answer : waiting.values()) {
            answer.completeExceptionally(reason);
        }
    }

    private void receive(WmsMessage message) throws IOException {
        if (message.type().equals("EVENT")) {
            onEvent.accept(WmsEvent.from(message));
            return;
        }
        CompletableFuture<WmsMessage> answer = waiting.get(message.get("id"));
        // An answer that comes too late has no question any more.
        if (answer != null) {
            answer.complete(message);
        }
    }
}
