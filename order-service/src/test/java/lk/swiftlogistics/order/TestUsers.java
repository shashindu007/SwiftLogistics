package lk.swiftlogistics.order;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Creates users for the tests and returns their login cookie. */
@TestComponent
public class TestUsers {

    private static final String PASSWORD = "a-good-password";

    private final MockMvcTester mvc;

    TestUsers(MockMvcTester mvc) {
        this.mvc = mvc;
    }

    public Cookie newClient() {
        return create("/api/v1/auth/register", new Cookie("session", ""));
    }

    public Cookie newDriver() {
        return create("/api/v1/drivers", operator());
    }

    public Cookie operator() {
        return login(IntegrationTest.OPERATOR_EMAIL, IntegrationTest.OPERATOR_PASSWORD);
    }

    private Cookie create(String address, Cookie creator) {
        String email = "user-" + UUID.randomUUID() + "@test.lk";
        assertThat(post(address, creator, """
                {"email": "%s", "name": "Test User", "password": "%s"}
                """.formatted(email, PASSWORD))).hasStatus(HttpStatus.CREATED);
        return login(email, PASSWORD);
    }

    private Cookie login(String email, String password) {
        return post("/api/v1/auth/login", new Cookie("session", ""), """
                {"email": "%s", "password": "%s"}
                """.formatted(email, password)).getResponse().getCookie("session");
    }

    private MvcTestResult post(String address, Cookie session, String body) {
        // Each request comes from another address. So the many logins of the tests never reach a limit.
        return mvc.post().uri(address).cookie(session).remoteAddress(UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }
}
