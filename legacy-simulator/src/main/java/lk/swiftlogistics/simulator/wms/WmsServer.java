package lk.swiftlogistics.simulator.wms;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** Waits for TCP connections. Every connection gets its own virtual thread, because these threads cost almost nothing. */
@Component
class WmsServer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(WmsServer.class);

    private final WmsPackages packages;
    private final int port;
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();
    private volatile ServerSocket server;

    WmsServer(WmsPackages packages, @Value("${wms.port}") int port) {
        this.packages = packages;
        this.port = port;
    }

    @Override
    public void start() {
        try {
            server = new ServerSocket(port);
        } catch (IOException e) {
            throw new UncheckedIOException("The WMS cannot use port " + port, e);
        }
        Thread.startVirtualThread(this::acceptConnections);
        log.info("The WMS listens on port {}", port());
    }

    @Override
    public void stop() {
        close(server);
        server = null;
        connections.forEach(this::close);
    }

    @Override
    public boolean isRunning() {
        return server != null;
    }

    int port() {
        return server.getLocalPort();
    }

    private void acceptConnections() {
        ServerSocket current = server;
        while (!current.isClosed()) {
            try {
                Socket socket = current.accept();
                Thread.startVirtualThread(() -> serve(socket));
            } catch (IOException e) {
                if (!current.isClosed()) {
                    log.warn("A connection failed: {}", e.getMessage());
                }
            }
        }
    }

    private void serve(Socket socket) {
        connections.add(socket);
        try (socket) {
            new WmsConnection(socket, packages).serve();
        } catch (IOException e) {
            log.info("A client connection ended: {}", e.getMessage());
        } finally {
            connections.remove(socket);
        }
    }

    private void close(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception e) {
            log.warn("Closing failed: {}", e.getMessage());
        }
    }
}
