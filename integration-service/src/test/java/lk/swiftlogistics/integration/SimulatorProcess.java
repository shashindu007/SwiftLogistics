package lk.swiftlogistics.integration;

import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.web.client.RestClient;

/**
 * The real CMS, WMS and ROS simulator as its own process, like in production. Tests can stop and start it.
 * Its log is in target/simulator.log.
 */
public class SimulatorProcess implements AutoCloseable {

    static final String API_KEY = "test-key";
    private static final Path JAR = Path.of("../legacy-simulator/target/legacy-simulator-1.0.0-SNAPSHOT.jar");

    /** The ports stay the same after a restart. */
    final int httpPort = freePort();
    final int wmsPort = freePort();
    private Process process;

    SimulatorProcess() {
        start();
    }

    public void start() {
        if (!Files.exists(JAR)) {
            throw new IllegalStateException("Build the simulator first: mvnw -pl legacy-simulator package -DskipTests");
        }
        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx128m", "-jar", JAR.toString(),
                "--server.port=" + httpPort, "--wms.port=" + wmsPort, "--wms.ready-after=500ms");
        builder.environment().put("ROS_API_KEY", API_KEY);
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.appendTo(Path.of("target/simulator.log").toFile()));
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IllegalStateException("The simulator does not start", e);
        }
        await().atMost(Duration.ofSeconds(90)).until(() -> isOpen(httpPort) && isOpen(wmsPort));
    }

    public void stop() {
        process.destroyForcibly().onExit().join();
    }

    /** Plays the worker who puts a packed package on the vehicle. */
    public void load(String packageNumber) {
        RestClient.create("http://localhost:" + httpPort)
                .post().uri("/simulator/wms/packages/{number}/load", packageNumber)
                .retrieve().toBodilessEntity();
    }

    /** Breaks or repairs one system, for example WMS and DOWN. */
    public void turn(String system, String mode) {
        RestClient.create("http://localhost:" + httpPort)
                .put().uri("/simulator/switches/{system}/{mode}", system, mode)
                .retrieve().toBodilessEntity();
    }

    /** The answer of the ROS: a JSON list with one stop, or an empty list. */
    public String stopsOf(String orderNumber) {
        return RestClient.create("http://localhost:" + httpPort)
                .get().uri("/ros/v1/stops?orderNumber={number}", orderNumber).header("X-Api-Key", API_KEY)
                .retrieve().body(String.class);
    }

    @Override
    public void close() {
        stop();
    }

    private boolean isOpen(int port) {
        try (Socket socket = new Socket("localhost", port)) {
            return true;
        } catch (IOException notYet) {
            return false;
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
