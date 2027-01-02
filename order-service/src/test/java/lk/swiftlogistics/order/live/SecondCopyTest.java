package lk.swiftlogistics.order.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.OrderServiceApplication;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/** Starts a second copy of the service with a real web server. Both copies use the same database and RabbitMQ. */
@IntegrationTest
class SecondCopyTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    @Autowired
    MockMvcTester firstCopy;
    @Autowired
    TestUsers users;
    @Autowired
    PostgreSQLContainer postgres;
    @Autowired
    RabbitMQContainer rabbitMq;

    @Test
    void aBrowserAtTheSecondCopyGetsTheMessageAndDoesNotDelayTheStop() {
        Cookie client = users.newClient();
        Queue<String> lines = new ConcurrentLinkedQueue<>();
        // The last one is closed first. The browser would wait forever for an open answer.
        try (HttpClient browser = HttpClient.newHttpClient();
                ConfigurableApplicationContext secondCopy = startSecondCopy()) {
            CompletableFuture<Void> stream = browser
                    .sendAsync(streamOf(secondCopy, client), HttpResponse.BodyHandlers.ofLines())
                    .thenAcceptAsync(answer -> answer.body().forEach(lines::add));
            await().atMost(LIMIT).until(() -> lines.contains("event:alive"));

            String order = submitAtTheFirstCopy(client);
            await().atMost(LIMIT).until(() -> lines.contains("data: {\"id\":\"" + order + "\"}"));

            Instant start = Instant.now();
            secondCopy.close();
            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(10));
            assertThat(stream).as("the answer ends without an error").succeedsWithin(LIMIT);
        }
    }

    private ConfigurableApplicationContext startSecondCopy() {
        return SpringApplication.run(OrderServiceApplication.class,
                "--server.port=0",
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.rabbitmq.host=" + rabbitMq.getHost(),
                "--spring.rabbitmq.port=" + rabbitMq.getAmqpPort(),
                "--spring.rabbitmq.username=" + rabbitMq.getAdminUsername(),
                "--spring.rabbitmq.password=" + rabbitMq.getAdminPassword(),
                "--JWT_SECRET=" + IntegrationTest.JWT_SECRET,
                "--OPERATOR_EMAIL=" + IntegrationTest.OPERATOR_EMAIL,
                "--OPERATOR_PASSWORD=" + IntegrationTest.OPERATOR_PASSWORD);
    }

    private HttpRequest streamOf(ConfigurableApplicationContext copy, Cookie session) {
        String port = copy.getEnvironment().getProperty("local.server.port");
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/stream"))
                .header("Cookie", "session=" + session.getValue()).build();
    }

    private String submitAtTheFirstCopy(Cookie client) {
        MvcTestResult result = firstCopy.post().uri("/api/v1/orders").cookie(client)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """).exchange();
        return JsonPath.read(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8), "$.id");
    }
}
