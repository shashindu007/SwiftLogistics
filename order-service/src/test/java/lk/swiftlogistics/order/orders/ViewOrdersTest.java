package lk.swiftlogistics.order.orders;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class ViewOrdersTest {

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;

    // ---- the list

    @Test
    void aClientSeesOnlyTheirOwnOrders() {
        Cookie client = users.newClient();
        Cookie otherClient = users.newClient();
        String own = submit(client, "Tea set");
        submit(otherClient, "Lamp");

        MvcTestResult list = get("/api/v1/orders", client);

        assertThat(list).hasStatusOk();
        assertThat(idsOf(list)).containsExactly(own);
        assertThat(totalOf(list)).isEqualTo(1);
    }

    @Test
    void theNewestOrderIsFirst() {
        Cookie client = users.newClient();
        String first = submit(client, "First");
        String second = submit(client, "Second");
        String third = submit(client, "Third");

        assertThat(idsOf(get("/api/v1/orders", client))).containsExactly(third, second, first);
    }

    @Test
    void theListComesInPages() {
        Cookie client = users.newClient();
        String first = submit(client, "First");
        String second = submit(client, "Second");
        String third = submit(client, "Third");

        MvcTestResult page0 = get("/api/v1/orders?page=0&size=2", client);
        MvcTestResult page1 = get("/api/v1/orders?page=1&size=2", client);
        MvcTestResult page2 = get("/api/v1/orders?page=2&size=2", client);

        assertThat(idsOf(page0)).containsExactly(third, second);
        assertThat(idsOf(page1)).containsExactly(first);
        assertThat(idsOf(page2)).isEmpty();
        assertThat(List.of(totalOf(page0), totalOf(page1), totalOf(page2))).containsOnly(3);
    }

    @Test
    void aNewClientGetsAnEmptyListWithTheDefaultPage() {
        MvcTestResult list = get("/api/v1/orders", users.newClient());

        assertThat(list).hasStatusOk().bodyJson().isStrictlyEqualTo("""
                {"items": [], "page": 0, "size": 20, "total": 0}
                """);
    }

    @Test
    void aVeryHighPageNumberIsJustEmpty() {
        Cookie client = users.newClient();
        submit(client, "Tea set");

        MvcTestResult list = get("/api/v1/orders?page=2147483647&size=50", client);

        assertThat(list).hasStatusOk();
        assertThat(idsOf(list)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"page=-1, page", "size=0, size", "size=51, size"})
    void aWrongPageIsRefused(String query, String field) {
        assertThat(get("/api/v1/orders?" + query, users.newClient())).hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo(field);
    }

    @Test
    void aPageThatIsNotANumberIsRefused() {
        assertThat(get("/api/v1/orders?page=abc", users.newClient())).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // ---- one order

    @Test
    void aClientOpensTheirOwnOrder() {
        Cookie client = users.newClient();
        String id = submit(client, "Tea set");

        MvcTestResult order = get("/api/v1/orders/" + id, client);

        assertThat(order).hasStatusOk();
        assertThat(order).bodyJson().extractingPath("$.id").isEqualTo(id);
        assertThat(order).bodyJson().extractingPath("$.product").isEqualTo("Tea set");
        assertThat(order).bodyJson().extractingPath("$.status").isEqualTo("RECEIVED");
    }

    @Test
    void theHistoryOfANewOrderHasOneEntry() {
        Cookie client = users.newClient();
        String id = submit(client, "Tea set");

        MvcTestResult timeline = get("/api/v1/orders/" + id + "/timeline", client);

        assertThat(timeline).hasStatusOk();
        assertThat(JsonPath.<List<String>>read(bodyOf(timeline), "$[*].status")).containsExactly("RECEIVED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/timeline"})
    void anotherClientsOrderLooksLikeAnUnknownOrder(String page) {
        Cookie client = users.newClient();
        String idOfAnotherClient = submit(users.newClient(), "Lamp");

        MvcTestResult notMine = get("/api/v1/orders/" + idOfAnotherClient + page, client);
        MvcTestResult unknown = get("/api/v1/orders/" + UUID.randomUUID() + page, client);

        assertThat(notMine).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(unknown).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(bodyOf(notMine)).isEqualTo(bodyOf(unknown));
    }

    @Test
    void anIdThatIsNotAUuidIsRefused() {
        assertThat(get("/api/v1/orders/ORD-1001", users.newClient())).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // ---- who can look

    @Test
    void anOperatorSeesTheOrdersOfAllClients() {
        String first = submit(users.newClient(), "Tea set");
        String second = submit(users.newClient(), "Lamp");
        Cookie operator = users.operator();

        assertThat(idsOf(get("/api/v1/orders?size=2", operator))).containsExactly(second, first);
        assertThat(get("/api/v1/orders/" + first, operator)).hasStatusOk();
    }

    @Test
    void aDriverCannotSeeOrders() {
        String id = submit(users.newClient(), "Tea set");
        Cookie driver = users.newDriver();

        assertThat(get("/api/v1/orders", driver)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get("/api/v1/orders/" + id, driver)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void ordersNeedALogin() {
        Cookie nobody = new Cookie("session", "");

        assertThat(get("/api/v1/orders", nobody)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/v1/orders/" + UUID.randomUUID(), nobody)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // ---- helpers

    private MvcTestResult get(String address, Cookie session) {
        return mvc.get().uri(address).cookie(session).exchange();
    }

    /** Submits an order and returns its id. */
    private String submit(Cookie client, String product) {
        MvcTestResult result = mvc.post().uri("/api/v1/orders").cookie(client)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "%s", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """.formatted(product)).exchange();
        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        return JsonPath.read(bodyOf(result), "$.id");
    }

    private List<String> idsOf(MvcTestResult list) {
        return JsonPath.read(bodyOf(list), "$.items[*].id");
    }

    private int totalOf(MvcTestResult list) {
        return JsonPath.read(bodyOf(list), "$.total");
    }

    private String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
