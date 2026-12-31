package lk.swiftlogistics.integration;

import java.io.IOException;
import java.net.ServerSocket;

/** A system that hangs: it accepts connections, but never answers. */
public class SilentServer implements AutoCloseable {

    private final ServerSocket server = new ServerSocket(0);

    public SilentServer() throws IOException {
    }

    public String url() {
        return "http://localhost:" + server.getLocalPort();
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
