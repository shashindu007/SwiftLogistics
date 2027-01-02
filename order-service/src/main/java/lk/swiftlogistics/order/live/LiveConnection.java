package lk.swiftlogistics.order.live;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * One open browser page. Its own virtual thread writes to the browser,
 * so a browser with a slow network does not stop the messages of the others.
 */
class LiveConnection {

    private static final Duration SIGN_OF_LIFE = Duration.ofSeconds(15);
    private static final int MAX_WAITING = 100;

    private final UUID userId;
    private final boolean isOperator;
    private final Instant loginEnd;
    private final Thread thread;
    /** 0 means no time limit, because our own thread ends the connection. */
    private final SseEmitter browser = new SseEmitter(0L);
    private final BlockingQueue<LiveMessage> waiting = new ArrayBlockingQueue<>(MAX_WAITING);
    private volatile boolean closed;

    /** @param onEnd is called when the connection has ended, for every reason */
    LiveConnection(UUID userId, boolean isOperator, Instant loginEnd, Consumer<LiveConnection> onEnd) {
        this.userId = userId;
        this.isOperator = isOperator;
        this.loginEnd = loginEnd;
        this.thread = Thread.ofVirtual().name("live-connection").unstarted(() -> {
            try {
                sendUntilTheEnd();
            } finally {
                onEnd.accept(this);
            }
        });
    }

    SseEmitter start() {
        browser.onCompletion(this::close);
        thread.start();
        return browser;
    }

    boolean belongsTo(UUID user) {
        return userId.equals(user);
    }

    /** Never waits for the browser. */
    void send(LiveMessage message) {
        if (!isOperator && !message.userIds().contains(userId)) {
            return;
        }
        if (!waiting.offer(message)) {
            // This browser is much too slow. It connects again and then loads everything, so nothing stays old.
            close();
        }
    }

    /** We notice that a browser is gone only when we write to it. */
    void checkBrowser() {
        waiting.offer(LiveMessage.ALIVE);
    }

    /** Only wakes up the own thread. So a slow browser cannot block the caller. */
    void close() {
        closed = true;
        waiting.clear();
        waiting.offer(LiveMessage.ALIVE);
    }

    private void sendUntilTheEnd() {
        try {
            write(LiveMessage.ALIVE);
            while (!closed && Instant.now().isBefore(loginEnd)) {
                write(next());
            }
            browser.complete();
        } catch (IOException | IllegalStateException exception) {
            // The browser is gone. Tomcat knows it too and ends the request.
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /** Waits for the next message, but not longer than until the next sign of life or the end of the login. */
    private LiveMessage next() throws InterruptedException {
        Duration untilLoginEnd = Duration.between(Instant.now(), loginEnd);
        Duration wait = untilLoginEnd.compareTo(SIGN_OF_LIFE) < 0 ? untilLoginEnd : SIGN_OF_LIFE;
        LiveMessage message = waiting.poll(wait.toMillis(), TimeUnit.MILLISECONDS);
        return message == null ? LiveMessage.ALIVE : message;
    }

    private void write(LiveMessage message) throws IOException {
        Map<String, UUID> data = message.id() == null ? Map.of() : Map.of("id", message.id());
        browser.send(SseEmitter.event().name(message.name()).data(data, MediaType.APPLICATION_JSON));
    }
}
