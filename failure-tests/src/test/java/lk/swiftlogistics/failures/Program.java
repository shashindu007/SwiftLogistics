package lk.swiftlogistics.failures;

import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** One of our programs as its own process, like in production. A test can kill it and start it again. */
class Program {

    private static final Path TARGET = Path.of("target").toAbsolutePath();

    private final Path jar;
    private final Path log;
    private final int port;
    private final Map<String, String> settings;
    private final List<String> arguments;
    private Process process;

    /** The settings are environment variables. The port stays the same after a restart. */
    Program(String name, int port, Map<String, String> settings, String... arguments) {
        this.jar = TARGET.resolve("../../" + name + "/target/" + name + "-1.0.0-SNAPSHOT.jar").normalize();
        this.log = TARGET.resolve("logs/" + name + ".log");
        this.port = port;
        this.settings = settings;
        this.arguments = List.of(arguments);
        // Without this, the process would still run after the tests.
        Runtime.getRuntime().addShutdownHook(new Thread(this::kill));
    }

    void start() {
        if (!Files.exists(jar)) {
            throw new IllegalStateException("Build the programs first: mvnw package -DskipTests. Missing: " + jar);
        }
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx192m", "-jar", jar.toString(), "--server.port=" + port));
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().putAll(settings);
        // In this folder, the program does not find the .env file of the developer.
        builder.directory(TARGET.toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
        try {
            Files.createDirectories(log.getParent());
            process = builder.start();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot start " + jar, e);
        }
        await().atMost(Duration.ofMinutes(2)).pollInterval(Duration.ofMillis(500)).until(this::isHealthy);
    }

    /** Like a crash: the program has no time to finish its work. */
    void kill() {
        if (process != null) {
            process.destroyForcibly().onExit().join();
        }
    }

    boolean isRunning() {
        return process != null && process.isAlive();
    }

    private boolean isHealthy() {
        if (!isRunning()) {
            throw new IllegalStateException("The program stopped at the start. See " + log);
        }
        try {
            return RestClient.create("http://localhost:" + port).get().uri("/actuator/health")
                    .retrieve().toBodilessEntity().getStatusCode().is2xxSuccessful();
        } catch (RestClientException notYet) {
            return false;
        }
    }

    static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
