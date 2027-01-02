package lk.swiftlogistics.order.orders;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class SubmitOrderTest {

    private static final String ORDER = """
            {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
             "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
             "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
            """;

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    JdbcClient jdbc;

    @Test
    void anOrderIsAcceptedAndGetsANumber() {
        MvcTestResult result = submit(users.newClient(), newKey(), ORDER);

        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        assertThat(result).bodyJson().extractingPath("$.orderNumber").asString().matches("ORD-\\d+");
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("RECEIVED");
        assertThat(result).bodyJson().extractingPath("$.weightGrams").isEqualTo(1200);
    }

    // ---- the same request sent more than once

    @Test
    void theSameKeyTwiceCreatesOneOrder() {
        Cookie client = users.newClient();
        String key = newKey();

        MvcTestResult first = submit(client, key, ORDER);
        MvcTestResult second = submit(client, key, ORDER);

        assertThat(second).hasStatus(HttpStatus.ACCEPTED);
        assertThat(orderId(second)).isEqualTo(orderId(first));
        assertThat(ordersOfOwner(orderId(first))).isEqualTo(1);
    }

    @Test
    void tenRequestsAtTheSameMomentCreateOneOrder() throws Exception {
        Cookie client = users.newClient();
        String key = newKey();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcTestResult>> answers = new ArrayList<>();

        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                answers.add(threads.submit(() -> {
                    start.await();
                    return submit(client, key, ORDER);
                }));
            }
            start.countDown();
        }

        String firstId = orderId(answers.getFirst().get());
        for (Future<MvcTestResult> answer : answers) {
            assertThat(answer.get()).hasStatus(HttpStatus.ACCEPTED);
            assertThat(orderId(answer.get())).isEqualTo(firstId);
        }
        assertThat(ordersOfOwner(firstId)).isEqualTo(1);
    }

    @Test
    void theSameKeyWithAnotherOrderIsRefused() {
        Cookie client = users.newClient();
        String key = newKey();
        String orderId = orderId(submit(client, key, ORDER));

        assertThat(submit(client, key, ORDER.replace("\"quantity\": 2", "\"quantity\": 3")))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(ordersOfOwner(orderId)).isEqualTo(1);
    }

    @Test
    void twoClientsCanUseTheSameKey() {
        String key = newKey();

        MvcTestResult first = submit(users.newClient(), key, ORDER);
        MvcTestResult second = submit(users.newClient(), key, ORDER);

        assertThat(second).hasStatus(HttpStatus.ACCEPTED);
        assertThat(orderId(second)).isNotEqualTo(orderId(first));
    }

    @Test
    void aFailedOrderDoesNotUseUpTheKey() {
        Cookie client = users.newClient();
        String key = newKey();
        // PostgreSQL cannot save a zero character. The key is saved first, so it must be undone too.
        String brokenOrder = ORDER.replace("\"priority\"", "\"note\": \"\\u0000\", \"priority\"");

        assertThat(submit(client, key, brokenOrder)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(submit(client, key, ORDER)).hasStatus(HttpStatus.ACCEPTED);
    }

    // ---- wrong input

    @Test
    void aKeyIsNeeded() {
        Cookie client = users.newClient();

        assertThat(mvc.post().uri("/api/v1/orders").cookie(client)
                .contentType(MediaType.APPLICATION_JSON).content(ORDER)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(submit(client, " ", ORDER)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(submit(client, "k".repeat(101), ORDER)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            "weightGrams": 1200  | "weightGrams": 0     | weightGrams
            "weightGrams": 1200, |                      | weightGrams
            "quantity": 2        | "quantity": 1001     | quantity
            "latitude": 6.9101   | "latitude": 91       | latitude
            "latitude": 6.9101   | "latitude": "NaN"    | latitude
            "product": "Tea set" | "product": " "       | product
            """, quoteCharacter = '\'')
    void aWrongFieldIsNamedInTheAnswer(String old, String wrong, String field) {
        String body = ORDER.replace(old, wrong == null ? "" : wrong);

        assertThat(submit(users.newClient(), newKey(), body)).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo(field);
    }

    /** Such an order could never reach the CMS, because the CMS works with XML. */
    @ParameterizedTest
    @ValueSource(strings = {"product", "recipientName", "address"})
    void aCharacterThatXmlCannotCarryIsRefused(String field) {
        for (String character : List.of("\\u0001", "\\u001b", "\\uffff", "\\ud800")) {
            String body = ORDER.replaceFirst("\"" + field + "\": \"", "$0" + Matcher.quoteReplacement(character));

            assertThat(submit(users.newClient(), newKey(), body)).as(character).hasStatus(HttpStatus.BAD_REQUEST)
                    .bodyJson().extractingPath("$.errors[0].field").isEqualTo(field);
        }
    }

    @Test
    void lineBreaksSinhalaAndEmojiAreAllowed() {
        String body = ORDER.replace("12 Galle Road, Colombo 03", "12 ගාලු පාර\\n\\tColombo 03 🎁 <&>");

        assertThat(submit(users.newClient(), newKey(), body)).hasStatus(HttpStatus.ACCEPTED);
    }

    @Test
    void aBrokenNumberIsRefusedAndNotRounded() {
        String body = ORDER.replace("\"quantity\": 2", "\"quantity\": 2.7");

        assertThat(submit(users.newClient(), newKey(), body)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // ---- who can submit

    @Test
    void onlyClientsCanSubmitOrders() {
        assertThat(submit(users.newDriver(), newKey(), ORDER)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(submit(users.operator(), newKey(), ORDER)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(submit(new Cookie("session", ""), newKey(), ORDER)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // ---- helpers

    private String newKey() {
        return UUID.randomUUID().toString();
    }

    private MvcTestResult submit(Cookie session, String key, String body) {
        return mvc.post().uri("/api/v1/orders").cookie(session).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private String orderId(MvcTestResult result) {
        return JsonPath.read(new String(result.getResponse().getContentAsByteArray()), "$.id");
    }

    /** How many orders the owner of this order has. Each test uses a new client. */
    private long ordersOfOwner(String orderId) {
        return jdbc.sql("""
                        SELECT count(*) FROM client_order
                        WHERE owner_id = (SELECT owner_id FROM client_order WHERE id = ?)
                        """)
                .param(UUID.fromString(orderId)).query(Long.class).single();
    }
}
