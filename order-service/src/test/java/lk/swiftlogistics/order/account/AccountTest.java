package lk.swiftlogistics.order.account;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.UUID;
import lk.swiftlogistics.order.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@IntegrationTest
class AccountTest {

    private static final String PASSWORD = "a-good-password";

    @Autowired
    MockMvcTester mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JwtEncoder jwtEncoder;

    // ---- register

    @Test
    void registerCreatesAClientAndDoesNotShowThePassword() {
        MvcTestResult result = register(newEmail(), PASSWORD);

        assertThat(result).hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.role").isEqualTo("CLIENT");
        assertThat(result).bodyText().doesNotContain(PASSWORD).doesNotContainIgnoringCase("hash");
    }

    @Test
    void registerIgnoresARoleInTheRequest() {
        MvcTestResult result = post("/api/v1/auth/register", """
                {"email": "%s", "name": "Shop", "password": "%s", "role": "OPERATOR"}
                """.formatted(newEmail(), PASSWORD), null);

        assertThat(result).hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.role").isEqualTo("CLIENT");
    }

    @Test
    void theSameEmailCannotRegisterTwiceEvenWithCapitalLetters() {
        String email = newEmail();
        register(email, PASSWORD);

        assertThat(register(email.toUpperCase(), PASSWORD)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void anInvalidEmailIsShownAsAFieldProblem() {
        assertThat(register("not-an-email", PASSWORD)).hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("email");
    }

    @Test
    void passwordsThatAreTooShortOrTooLongAreRefused() {
        assertThat(register(newEmail(), "short")).hasStatus(HttpStatus.BAD_REQUEST);
        // 30 Sinhala letters are 90 bytes, and bcrypt reads only 72.
        assertThat(register(newEmail(), "ක".repeat(30))).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void thePasswordIsSavedOnlyAsAHash() {
        String email = newEmail();
        register(email, PASSWORD);

        String saved = jdbc.sql("SELECT password_hash FROM app_user WHERE email = ?")
                .param(email).query(String.class).single();
        assertThat(saved).startsWith("{bcrypt}").doesNotContain(PASSWORD);
    }

    // ---- login and logout

    @Test
    void loginSetsASafeCookie() {
        String email = newEmail();
        register(email, PASSWORD);

        MvcTestResult result = login(email, PASSWORD);

        assertThat(result).hasStatusOk();
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .startsWith("session=")
                .contains("HttpOnly", "Secure", "SameSite=Strict", "Max-Age=3600", "Path=/");
    }

    @Test
    void aWrongPasswordAndAnUnknownEmailGetTheSameAnswer() throws Exception {
        String email = newEmail();
        register(email, PASSWORD);

        MvcTestResult wrongPassword = login(email, "a-wrong-password");
        MvcTestResult unknownEmail = login(newEmail(), PASSWORD);

        assertThat(wrongPassword).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(wrongPassword.getResponse().getContentAsString())
                .isEqualTo(unknownEmail.getResponse().getContentAsString());
    }

    @Test
    void aVeryLongPasswordAtLoginIsJustWrong() {
        assertThat(login(newEmail(), "x".repeat(5000))).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void loginWorksWithAnOldBrokenCookie() {
        String email = newEmail();
        register(email, PASSWORD);

        assertThat(post("/api/v1/auth/login", loginBody(email, PASSWORD), new Cookie("session", "broken")))
                .hasStatusOk();
    }

    @Test
    void logoutDeletesTheCookie() {
        MvcTestResult result = post("/api/v1/auth/logout", "", null);

        assertThat(result).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .startsWith("session=;").contains("Max-Age=0");
    }

    // ---- the logged-in user

    @Test
    void meShowsTheLoggedInUser() {
        String email = newEmail();
        Cookie session = registerAndLogin(email);

        assertThat(mvc.get().uri("/api/v1/auth/me").cookie(session)).hasStatusOk()
                .bodyJson().extractingPath("$.email").isEqualTo(email);
    }

    @Test
    void meNeedsALogin() {
        assertThat(mvc.get().uri("/api/v1/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void aTokenWithAWrongSignatureIsRefused() {
        String token = registerAndLogin(newEmail()).getValue();
        String withoutSignature = token.substring(0, token.lastIndexOf('.') + 1);

        assertThat(mvc.get().uri("/api/v1/auth/me").cookie(new Cookie("session", withoutSignature + "abc")))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void anExpiredTokenIsRefused() {
        Instant twoHoursAgo = Instant.now().minusSeconds(7200);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("swiftlogistics").subject(UUID.randomUUID().toString()).claim("role", "OPERATOR")
                .issuedAt(twoHoursAgo).expiresAt(twoHoursAgo.plusSeconds(3600)).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        assertThat(mvc.get().uri("/api/v1/auth/me").cookie(new Cookie("session", token)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // ---- drivers

    @Test
    void anOperatorCreatesADriverWhoCanLogIn() {
        Cookie operator = sessionOf(login(IntegrationTest.OPERATOR_EMAIL, IntegrationTest.OPERATOR_PASSWORD));
        String email = newEmail();

        assertThat(post("/api/v1/drivers", accountBody(email, PASSWORD), operator))
                .hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.role").isEqualTo("DRIVER");
        assertThat(login(email, PASSWORD)).hasStatusOk();
    }

    @Test
    void aClientCannotCreateADriver() {
        Cookie client = registerAndLogin(newEmail());

        assertThat(post("/api/v1/drivers", accountBody(newEmail(), PASSWORD), client))
                .hasStatus(HttpStatus.FORBIDDEN)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void creatingADriverNeedsALogin() {
        assertThat(post("/api/v1/drivers", accountBody(newEmail(), PASSWORD), null))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // ---- helpers

    private String newEmail() {
        return "shop-" + UUID.randomUUID() + "@test.lk";
    }

    private MvcTestResult register(String email, String password) {
        return post("/api/v1/auth/register", accountBody(email, password), null);
    }

    private MvcTestResult login(String email, String password) {
        return post("/api/v1/auth/login", loginBody(email, password), null);
    }

    private Cookie registerAndLogin(String email) {
        register(email, PASSWORD);
        return sessionOf(login(email, PASSWORD));
    }

    private Cookie sessionOf(MvcTestResult login) {
        return login.getResponse().getCookie("session");
    }

    private String accountBody(String email, String password) {
        return """
                {"email": "%s", "name": "Test Shop", "password": "%s"}
                """.formatted(email, password);
    }

    private String loginBody(String email, String password) {
        return """
                {"email": "%s", "password": "%s"}
                """.formatted(email, password);
    }

    private MvcTestResult post(String address, String body, Cookie session) {
        var request = mvc.post().uri(address).contentType(MediaType.APPLICATION_JSON).content(body);
        return (session == null ? request : request.cookie(session)).exchange();
    }
}
