package lk.swiftlogistics.integration.wms;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Keeps one connection to the WMS open and connects again when it breaks. */
@Component
class WmsClient {

    private static final Logger log = LoggerFactory.getLogger(WmsClient.class);

    private final String host;
    private final int port;
    private final WmsEvents events;
    /** Only the timer changes it. */
    private volatile WmsConnection connection;
    private boolean problemReported;

    WmsClient(@Value("${wms.host}") String host, @Value("${wms.port}") int port, WmsEvents events) {
        this.host = host;
        this.port = port;
        this.events = events;
    }

    /** Fails at once when there is no connection. So the callers do not wait in a long line while the WMS is down. */
    WmsMessage ask(WmsMessage question) throws IOException {
        WmsConnection current = connection;
        if (current == null || !current.isOpen()) {
            throw new IOException("There is no connection to the WMS");
        }
        return current.ask(question);
    }

    /** The PING finds a dead connection. It also tells the WMS that we are still here. */
    @Scheduled(fixedDelay = 2_000)
    void keepAlive() {
        try {
            if (connection != null && connection.isOpen()) {
                connection.ask(WmsMessage.of("PING"));
            } else {
                connection = WmsConnection.open(host, port, events.lastSeq(), events::handle);
                log.info("Connected to the WMS");
                problemReported = false;
            }
        } catch (IOException problem) {
            disconnect();
            if (!problemReported) {
                log.warn("The WMS cannot be reached. We try again every 2 seconds: {}", problem.getMessage());
            }
            problemReported = true;
        }
    }

    @PreDestroy
    void disconnect() {
        try {
            if (connection != null) {
                connection.close();
            }
        } catch (IOException problem) {
            log.warn("Closing the connection to the WMS failed: {}", problem.getMessage());
        }
    }
}
