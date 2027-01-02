package lk.swiftlogistics.simulator.wms;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lk.swiftlogistics.simulator.control.FailureMode;
import lk.swiftlogistics.simulator.control.LegacySystem;
import lk.swiftlogistics.simulator.control.SwitchChanged;
import lk.swiftlogistics.simulator.control.Switches;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Waits for TCP connections. Every connection gets its own virtual thread, because these threads cost almost nothing. */
@Component
class WmsServer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(WmsServer.class);

    private final WmsPackages packages;
    private final Switches switches;
    private final int port;
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();
    private volatile ServerSocket server;
    private Thread acceptor;

    WmsServer(WmsPackages packages, Switches switches, @Value("${wms.port}") int port) {
        this.packages = packages;
        this.switches = switches;
        this.port = port;
    }

    @Override
    public void start() {
        try {
            server = new ServerSocket(port);
        } catch (IOException e) {
            throw new UncheckedIOException("The WMS cannot use port " + port, e);
        }
        acceptor = Thread.startVirtualThread(this::acceptConnections);
        log.info("The WMS listens on port {}", port());
    }

    @Override
    public void stop() {
        close(server);
        server = null;
        waitUntilThePortIsClosed();
        connections.forEach(this::close);
    }

    @Override
    public boolean isRunning() {
        return server != null;
    }

    /** A system that is down does not listen at all, and it closes all connections. */
    @EventListener
    void switchChanged(SwitchChanged change) {
        if (change.system() != LegacySystem.WMS) {
            return;
        }
        boolean mustRun = change.mode() != FailureMode.DOWN;
        if (mustRun && !isRunning()) {
            start();
        } else if (!mustRun && isRunning()) {
            stop();
        }
    }

    int port() {
        return server.getLocalPort();
    }

    /** close() only wakes the waiting thread, and this thread closes the port. Until then, a client can still connect. */
    private void waitUntilThePortIsClosed() {
        try {
            acceptor.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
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
            if (!isRunning()) {
                return; // It was accepted at the same moment as the server stopped.
            }
            new WmsConnection(socket, packages, switches).serve();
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
