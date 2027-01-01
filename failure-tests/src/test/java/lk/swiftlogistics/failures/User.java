package lk.swiftlogistics.failures;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** A client or an operator who is logged in. It uses only the public API, like the website. */
class User {

    /** Every status is an answer here, also 503. */
    record Answer(int status, String body) {

        /** Reads one value, for example $.status. Only a good answer has values. */
        <T> T read(String path) {
            assertThat(status).as(body).isBetween(200, 299);
            return JsonPath.read(body, path);
        }
    }

    private final RestClient api;
    private final String cookie;

    private User(RestClient api, String cookie) {
        this.api = api;
        this.cookie = cookie;
    }

    static User newClient(int port) {
        String email = "client-" + UUID.randomUUID() + "@test.lk";
        String password = "a-good-password";
        ResponseEntity<String> created = send(api(port).post().uri("/auth/register"), """
                {"email": "%s", "name": "Test Client", "password": "%s"}
                """.formatted(email, password));
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        return login(port, email, password);
    }

    static User login(int port, String email, String password) {
        ResponseEntity<String> answer = send(api(port).post().uri("/auth/login"), """
                {"email": "%s", "password": "%s"}
                """.formatted(email, password));
        assertThat(answer.getStatusCode().value()).isEqualTo(200);
        // The cookie is only for HTTPS, so an HTTP client would not send it back. We do it by hand.
        String cookie = answer.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";")[0];
        return new User(api(port), cookie);
    }

    Answer get(String path) {
        return toAnswer(api.get().uri(path).header(HttpHeaders.COOKIE, cookie).retrieve().toEntity(String.class));
    }

    Answer post(String path) {
        return toAnswer(api.post().uri(path).header(HttpHeaders.COOKIE, cookie).retrieve().toEntity(String.class));
    }

    /** The same key again means: this is the same order, and not a second one. */
    Answer submit(String key, double latitude, double longitude) {
        return toAnswer(send(api.post().uri("/orders")
                .header(HttpHeaders.COOKIE, cookie).header("Idempotency-Key", key), """
                {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                 "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                 "latitude": %s, "longitude": %s, "priority": "NORMAL"}
                """.formatted(latitude, longitude)));
    }

    private static RestClient api(int port) {
        return RestClient.builder().baseUrl("http://localhost:" + port + "/api/v1")
                // Without this, a 503 would be an exception.
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    private static ResponseEntity<String> send(RestClient.RequestBodySpec request, String json) {
        return request.contentType(MediaType.APPLICATION_JSON).body(json).retrieve().toEntity(String.class);
    }

    private static Answer toAnswer(ResponseEntity<String> answer) {
        return new Answer(answer.getStatusCode().value(), answer.getBody());
    }
}
