package lk.swiftlogistics.order.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Starts only a web server with our settings. It answers with the address of the visitor. The test plays Caddy. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class VisitorAddressTest {

    @LocalServerPort
    int port;

    @Test
    void theAddressComesFromCaddy() throws Exception {
        assertThat(addressSeenWith("203.0.113.9")).isEqualTo("203.0.113.9");
    }

    @Test
    void aVisitorCannotSendAFalseAddress() throws Exception {
        // The last address is the one that our side added. Everything before it can be a lie.
        assertThat(addressSeenWith("198.51.100.1, 203.0.113.9")).isEqualTo("203.0.113.9");
    }

    private String addressSeenWith(String forwardedFor) throws IOException, InterruptedException {
        try (HttpClient caddy = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/"))
                    .header("X-Forwarded-For", forwardedFor).build();
            return caddy.send(request, HttpResponse.BodyHandlers.ofString()).body();
        }
    }

    @Configuration
    @ImportAutoConfiguration(TomcatServletWebServerAutoConfiguration.class)
    static class WebServerOnly {

        @Bean
        ServletRegistrationBean<HttpServlet> visitorAddress() {
            return new ServletRegistrationBean<>(new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    response.getWriter().print(request.getRemoteAddr());
                }
            }, "/");
        }
    }
}
