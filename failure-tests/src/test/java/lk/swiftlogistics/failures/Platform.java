package lk.swiftlogistics.failures;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.MountableFile;

/**
 * The whole platform: our three real programs, a real PostgreSQL and a real RabbitMQ.
 * It can break each part, and {@link #repair} makes everything work again.
 */
class Platform {

    static final List<String> SYSTEMS = List.of("CMS", "WMS", "ROS");
    private static final String OPERATOR_EMAIL = "operator@test.lk";
    private static final String PASSWORD = "only-for-the-failure-tests";

    private final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7")
            .withUsername("postgres")
            .withDatabaseName("postgres")
            .withEnv("ORDERS_DB_PASSWORD", PASSWORD)
            .withEnv("INTEGRATION_DB_PASSWORD", PASSWORD)
            // The same script as in docker-compose.yml: one database and one user for each service.
            .withCopyFileToContainer(MountableFile.forHostPath("../infra/postgres/01-create-databases.sh", 0755),
                    "/docker-entrypoint-initdb.d/01-create-databases.sh");
    private final RabbitMQContainer rabbitMq = new RabbitMQContainer("rabbitmq:4.4.2-management-alpine");

    private final int orderPort = Program.freePort();
    private final int integrationPort = Program.freePort();
    private final int simulatorPort = Program.freePort();
    private Program integrationService;

    void start() {
        Startables.deepStart(postgres, rabbitMq).join();
        Map<String, String> settings = settings();
        new Program("legacy-simulator", simulatorPort, settings, "--wms.ready-after=500ms").start();
        // After 2 failed undos, an operator must help. With 10, the test would need 5 minutes.
        // One second is enough to get a database connection, and a closed database is noticed sooner.
        integrationService = new Program("integration-service", integrationPort, settings,
                "--saga.max-undo-attempts=2", "--spring.datasource.hikari.connection-timeout=1000");
        integrationService.start();
        new Program("order-service", orderPort, settings).start();
    }

    /** All programs get the same settings, like from the .env file. */
    private Map<String, String> settings() {
        String database = "jdbc:postgresql://" + postgres.getHost() + ":"
                + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/";
        Map<String, String> settings = new HashMap<>();
        settings.put("ORDERS_DB_URL", database + "orders");
        settings.put("ORDERS_DB_PASSWORD", PASSWORD);
        settings.put("INTEGRATION_DB_URL", database + "integration");
        settings.put("INTEGRATION_DB_PASSWORD", PASSWORD);
        settings.put("RABBITMQ_HOST", rabbitMq.getHost());
        settings.put("SPRING_RABBITMQ_PORT", String.valueOf(rabbitMq.getAmqpPort()));
        settings.put("RABBITMQ_USER", rabbitMq.getAdminUsername());
        settings.put("RABBITMQ_PASSWORD", rabbitMq.getAdminPassword());
        settings.put("CMS_URL", "http://localhost:" + simulatorPort + "/cms");
        settings.put("ROS_URL", "http://localhost:" + simulatorPort + "/ros");
        settings.put("ROS_API_KEY", PASSWORD);
        settings.put("WMS_HOST", "localhost");
        settings.put("WMS_PORT", String.valueOf(Program.freePort()));
        settings.put("JWT_SECRET", PASSWORD + PASSWORD);
        settings.put("OPERATOR_EMAIL", OPERATOR_EMAIL);
        settings.put("OPERATOR_PASSWORD", PASSWORD);
        return settings;
    }

    User newClient() {
        return User.newClient(orderPort);
    }

    User operator() {
        return User.login(orderPort, OPERATOR_EMAIL, PASSWORD);
    }

    // ---- break and repair

    /** For example WMS and DOWN. The modes are in FailureMode of the simulator. */
    void turn(String system, String mode) {
        RestClient.create("http://localhost:" + simulatorPort)
                .put().uri("/simulator/switches/{system}/{mode}", system, mode)
                .retrieve().toBodilessEntity();
    }

    void killIntegrationService() {
        integrationService.kill();
    }

    void startIntegrationService() {
        integrationService.start();
    }

    /** Stops only RabbitMQ inside the container. A restart of the container would change its port. */
    void stopRabbitMq() {
        run(rabbitMq, "rabbitmqctl", "stop_app");
    }

    void startRabbitMq() {
        run(rabbitMq, "rabbitmqctl", "start_app");
    }

    /** The database refuses new connections, and all open connections break. */
    void closeDatabase(String name) {
        sql("postgres", "ALTER DATABASE " + name + " ALLOW_CONNECTIONS false");
        sql("postgres", "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '" + name + "'");
    }

    void openDatabase(String name) {
        sql("postgres", "ALTER DATABASE " + name + " ALLOW_CONNECTIONS true");
    }

    /** After this, everything works again. Repairing a part that works changes nothing. */
    void repair() {
        SYSTEMS.forEach(system -> turn(system, "NORMAL"));
        openDatabase("orders");
        openDatabase("integration");
        startRabbitMq();
        if (!integrationService.isRunning()) {
            integrationService.start();
        }
    }

    // ---- look inside

    /** The order numbers in the memory of one system, without the cancelled ones. */
    List<String> activeOrders(String system) {
        String answer = RestClient.create("http://localhost:" + simulatorPort)
                .get().uri("/simulator/orders/{system}", system)
                .retrieve().body(String.class);
        return JsonPath.read(answer, "$");
    }

    /** integration-service compares all its orders with the three systems. */
    Map<String, Object> comparison() {
        String answer = RestClient.create("http://localhost:" + integrationPort)
                .get().uri("/actuator/comparison?since=2000-01-01T00:00:00Z")
                .retrieve().body(String.class);
        return JsonPath.read(answer, "$");
    }

    /** Works as the administrator of PostgreSQL, and returns the result as text. */
    String sql(String database, String text) {
        return run(postgres, "psql", "-U", "postgres", "-d", database, "-v", "ON_ERROR_STOP=1", "-Atc", text);
    }

    private String run(GenericContainer<?> container, String... command) {
        try {
            ExecResult result = container.execInContainer(command);
            assertThat(result.getExitCode()).as(result.getStderr()).isZero();
            return result.getStdout().strip();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
