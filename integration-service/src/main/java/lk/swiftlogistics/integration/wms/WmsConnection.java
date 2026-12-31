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

/**
 * One open TCP connection to the WMS. Many threads can ask at the same time.
 * One thread reads all answers and gives each answer to the question with the same id.
 */
class WmsConnection implements AutoCloseable {

    private static final int CONNECT_LIMIT_MILLIS = 2_000;
    private static final int ANSWER_LIMIT_MILLIS = 5_000;

    private final Socket socket;
    private final WmsMessageWriter writer;
    private final Map<String, CompletableFuture<WmsMessage>> waiting = new ConcurrentHashMap<>();
    private final AtomicLong lastId = new AtomicLong();

    private WmsConnection(Socket socket) throws IOException {
        this.socket = socket;
        this.writer = new WmsMessageWriter(socket.getOutputStream());
    }

    static WmsConnection open(String host, int port) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_LIMIT_MILLIS);
            WmsConnection connection = new WmsConnection(socket);
            WmsMessageReader reader = new WmsMessageReader(socket.getInputStream());
            Thread.startVirtualThread(() -> connection.readAll(reader));
            connection.ask(WmsMessage.of("HELLO").with("after", 0));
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
        IOException reason = new IOException("The WMS closed the connection");
        try (socket) {
            Optional<WmsMessage> message = reader.read();
            while (message.isPresent()) {
                receive(message.get());
                message = reader.read();
            }
        } catch (IOException problem) {
            reason = problem;
        }
        // The socket is closed now, so no new question can start to wait. The old ones must not wait for nothing.
        for (CompletableFuture<WmsMessage> answer : waiting.values()) {
            answer.completeExceptionally(reason);
        }
    }

    private void receive(WmsMessage message) throws IOException {
        if (message.type().equals("EVENT")) {
            return;
        }
        CompletableFuture<WmsMessage> answer = waiting.get(message.get("id"));
        // An answer that comes too late has no question any more.
        if (answer != null) {
            answer.complete(message);
        }
    }
}
