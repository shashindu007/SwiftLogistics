package lk.swiftlogistics.order.limits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The tests use the real numbers of application.yaml: 10 logins, 100 requests of a visitor and 120 orders. */
@IntegrationTest
class RequestLimitsTest {

    private static final String PASSWORD = "a-good-password";

    @Autowired
    MockMvcTester mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TestUsers users;
    @Autowired
    RequestLimits limits;

    @Test
    void theEleventhLoginIsRefusedAlsoWithTheRightPassword() {
        String email = newValue() + "@test.lk";
        String visitor = newValue();
        assertThat(register(email, visitor)).hasStatus(HttpStatus.CREATED);
        for (int i = 0; i < 10; i++) {
            // Capital letters are no way around the limit.
            assertThat(login(i % 2 == 0 ? email : email.toUpperCase(), "a-wrong-password", visitor))
                    .hasStatus(HttpStatus.UNAUTHORIZED);
        }

        MvcTestResult eleventh = login(email, PASSWORD, visitor);

        assertThat(eleventh).hasStatus(HttpStatus.TOO_MANY_REQUESTS)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.detail").asString().matches("Too many requests. Please wait \\d+ minutes.");
        assertThat(eleventh.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).matches("[1-9]\\d*");
        // The attacker cannot lock out the real user, who has another address.
        assertThat(login(email, PASSWORD, newValue())).hasStatusOk();
    }

    @Test
    void aVisitorCannotTryManyEmailsOrCreateManyAccounts() {
        String visitor = newValue();
        checkTimes(100, Limit.VISITOR, visitor);

        assertThat(login(newValue() + "@test.lk", PASSWORD, visitor)).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(register(newValue() + "@test.lk", visitor)).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void anOrderThatIsSentAgainCountsTooButStaysTheSameOrder() {
        Cookie client = users.newClient();
        checkTimes(118, Limit.ORDER, idOf(client));
        String key = newValue();

        MvcTestResult first = submit(client, key);
        MvcTestResult again = submit(client, key);

        assertThat(first).hasStatus(HttpStatus.ACCEPTED);
        assertThat(again).hasStatus(HttpStatus.ACCEPTED);
        assertThat(again).bodyJson().extractingPath("$.id").isEqualTo(read(first, "$.id"));
        assertThat(submit(client, key)).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(submit(users.newClient(), newValue())).as("another client").hasStatus(HttpStatus.ACCEPTED);
    }

    @Test
    void requestsAtTheSameMomentAreAllCounted() throws Exception {
        String key = newValue();
        Callable<Boolean> request = () -> isAllowed(limits, key);
        int allowed = 0;
        try (ExecutorService visitors = Executors.newFixedThreadPool(20)) {
            List<Future<Boolean>> answers = visitors.invokeAll(Stream.generate(() -> request).limit(20).toList());
            for (Future<Boolean> answer : answers) {
                allowed += answer.get() ? 1 : 0;
            }
        }
        assertThat(allowed).isEqualTo(10);
    }

    @Test
    void afterThePeriodItWorksAgain() {
        LimitSettings.Rule oneInTwoSeconds = new LimitSettings.Rule(1, Duration.ofSeconds(2));
        RequestLimits shortPeriod =
                new RequestLimits(jdbc, new LimitSettings(oneInTwoSeconds, oneInTwoSeconds, oneInTwoSeconds));
        String key = newValue();

        await().until(() -> !isAllowed(shortPeriod, key));
        await().until(() -> isAllowed(shortPeriod, key));
    }

    @Test
    void oldCountersAreDeletedAndNoEmailIsSaved() {
        String oldCounter = "a".repeat(64);
        jdbc.sql("INSERT INTO request_limit (key_hash, period_start) VALUES (?, now() - interval '25 hours')")
                .param(oldCounter).update();
        limits.deleteOldCounters();
        limits.check(Limit.LOGIN, "nimal@test.lk");

        List<String> keys = jdbc.sql("SELECT key_hash FROM request_limit").query(String.class).list();
        assertThat(keys).isNotEmpty().doesNotContain(oldCounter).allMatch(key -> key.matches("[0-9a-f]{64}"));
    }

    // ---- helpers

    private void checkTimes(int times, Limit limit, String key) {
        assertThatNoException().isThrownBy(() -> {
            for (int i = 0; i < times; i++) {
                limits.check(limit, key);
            }
        });
    }

    private boolean isAllowed(RequestLimits limits, String key) {
        try {
            limits.check(Limit.LOGIN, key);
            return true;
        } catch (TooManyRequestsException exception) {
            return false;
        }
    }

    private MvcTestResult register(String email, String visitor) {
        return post("/api/v1/auth/register", visitor, """
                {"email": "%s", "name": "Shop", "password": "%s"}
                """.formatted(email, PASSWORD));
    }

    private MvcTestResult login(String email, String password, String visitor) {
        return post("/api/v1/auth/login", visitor, """
                {"email": "%s", "password": "%s"}
                """.formatted(email, password));
    }

    private MvcTestResult post(String address, String visitor, String body) {
        return mvc.post().uri(address).remoteAddress(visitor)
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult submit(Cookie client, String key) {
        return mvc.post().uri("/api/v1/orders").cookie(client).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """).exchange();
    }

    private String idOf(Cookie client) {
        return read(mvc.get().uri("/api/v1/auth/me").cookie(client).exchange(), "$.id");
    }

    private String read(MvcTestResult result, String path) {
        return JsonPath.read(
                new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8), path);
    }

    private String newValue() {
        return UUID.randomUUID().toString();
    }
}
