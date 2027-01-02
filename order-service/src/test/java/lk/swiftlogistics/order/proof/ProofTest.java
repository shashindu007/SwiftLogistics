package lk.swiftlogistics.order.proof;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import lk.swiftlogistics.order.IntegrationTest;
import lk.swiftlogistics.order.TestRoutes;
import lk.swiftlogistics.order.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class ProofTest {

    private static final int LIMIT = 500 * 1024;

    @Autowired
    MockMvcTester mvc;
    @Autowired
    TestUsers users;
    @Autowired
    TestRoutes routes;
    @Autowired
    JdbcClient jdbc;

    private Cookie client;
    private Cookie driver;
    private String order;

    /** The driver stands at the door with the package. */
    @BeforeEach
    void startAtTheDoor() {
        client = users.newClient();
        driver = users.newDriver();
        order = JsonPath.read(textOf(mvc.post().uri("/api/v1/orders").cookie(client)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"product": "Tea set", "quantity": 2, "weightGrams": 1200,
                         "recipientName": "Nimal Perera", "address": "12 Galle Road, Colombo 03",
                         "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}
                        """).exchange()), "$.id");
        routes.putOnRoute(order, JsonPath.read(get("/api/v1/auth/me", driver), "$.id"));
        jdbc.sql("UPDATE client_order SET status = 'OUT_FOR_DELIVERY' WHERE id = :id::uuid").param("id", order).update();
    }

    @Test
    void theClientAndTheOperatorCanOpenThePhotoAfterTheDelivery() throws IOException {
        byte[] photo = picture("jpg", 1280, 960);

        assertThat(save(driver, photo)).hasStatus(HttpStatus.NO_CONTENT);

        assertThat(JsonPath.<Boolean>read(get("/api/v1/driver/route", driver), "$.stops[0].hasProof")).isTrue();
        assertThat(open(client)).as("the driver can still replace it").hasStatus(HttpStatus.NOT_FOUND);
        assertThat(clientSeesAProof()).isFalse();

        finish("{\"result\": \"DELIVERED\"}");

        assertThat(clientSeesAProof()).isTrue();
        for (Cookie user : new Cookie[] {client, users.operator()}) {
            assertThat(open(user)).hasStatusOk().hasContentType(MediaType.IMAGE_JPEG)
                    .hasHeader("X-Content-Type-Options", "nosniff").body().isEqualTo(photo);
        }
        assertThat(open(users.newClient())).as("another client").hasStatus(HttpStatus.NOT_FOUND);
        assertThat(open(driver)).as("only for clients and operators").hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void aSecondPictureReplacesTheFirstOneUntilTheStopIsFinished() throws IOException {
        byte[] signature = picture("png", 600, 300);
        save(driver, picture("jpg", 100, 100));

        assertThat(save(driver, signature)).hasStatus(HttpStatus.NO_CONTENT);
        finish("{\"result\": \"FAILED\", \"reason\": \"DAMAGED\"}");
        assertThat(save(driver, picture("jpg", 200, 200))).hasStatus(HttpStatus.CONFLICT);

        assertThat(open(client)).hasStatusOk().hasContentType(MediaType.IMAGE_PNG).body().isEqualTo(signature);
    }

    /** Each of them says that it is a JPEG picture. */
    @Test
    void onlyARealPictureIsSaved() throws IOException {
        byte[] photo = picture("jpg", 100, 100);
        Map<String, byte[]> files = Map.of(
                "nothing", new byte[0],
                "a web page", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8),
                "another format", picture("gif", 100, 100),
                "only the beginning of a picture", Arrays.copyOf(photo, 20),
                "a small file with 100 million pixels", picture("png", 10_000, 10_000));
        assertThat(files.get("a small file with 100 million pixels").length).isLessThan(LIMIT);

        files.forEach((name, file) -> assertThat(save(driver, file)).as(name).hasStatus(HttpStatus.BAD_REQUEST));

        assertThat(JsonPath.<Boolean>read(get("/api/v1/driver/route", driver), "$.stops[0].hasProof")).isFalse();
    }

    @Test
    void aPictureHasAtMost500Kilobytes() throws IOException {
        // Bytes after the end of a picture change nothing.
        byte[] photo = picture("jpg", 100, 100);

        assertThat(save(driver, Arrays.copyOf(photo, LIMIT + 1))).hasStatus(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(save(driver, Arrays.copyOf(photo, LIMIT))).hasStatus(HttpStatus.NO_CONTENT);
    }

    @Test
    void nobodyElseCanSaveAPictureForThisStop() throws IOException {
        byte[] photo = picture("jpg", 100, 100);

        assertThat(save(users.newDriver(), photo)).as("another driver").hasStatus(HttpStatus.NOT_FOUND);
        assertThat(save(client, photo)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(save(users.operator(), photo)).hasStatus(HttpStatus.FORBIDDEN);

        finish("{\"result\": \"DELIVERED\"}");
        assertThat(clientSeesAProof()).isFalse();
        assertThat(open(client)).as("a delivery without a picture").hasStatus(HttpStatus.NOT_FOUND);
    }

    // ---- helpers

    /** One bit for each pixel and only one color, so also a huge picture is a small file. JPEG needs a normal one. */
    private byte[] picture(String format, int width, int height) throws IOException {
        int type = format.equals("jpg") ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_BYTE_BINARY;
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(width, height, type), format, file)).isTrue();
        return file.toByteArray();
    }

    private MvcTestResult save(Cookie user, byte[] file) {
        return mvc.put().uri("/api/v1/driver/stops/" + order + "/proof").cookie(user)
                .contentType(MediaType.IMAGE_JPEG).content(file).exchange();
    }

    private void finish(String result) {
        assertThat(mvc.post().uri("/api/v1/driver/stops/" + order + "/result").cookie(driver)
                .contentType(MediaType.APPLICATION_JSON).content(result)).hasStatusOk();
    }

    private MvcTestResult open(Cookie user) {
        return mvc.get().uri("/api/v1/orders/" + order + "/proof").cookie(user).exchange();
    }

    private boolean clientSeesAProof() {
        return JsonPath.read(get("/api/v1/orders/" + order, client), "$.hasProof");
    }

    private String get(String address, Cookie user) {
        MvcTestResult answer = mvc.get().uri(address).cookie(user).exchange();
        assertThat(answer).hasStatusOk();
        return textOf(answer);
    }

    private String textOf(MvcTestResult answer) {
        return new String(answer.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
