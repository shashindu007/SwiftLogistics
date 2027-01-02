package lk.swiftlogistics.order;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

@IntegrationTest
class OrderServiceApplicationTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void isReadyWhenTheDatabaseWorks() {
        assertThat(mvc.get().uri("/actuator/health/readiness"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("UP");
    }

    @Test
    void doesNotForceHttpsOnAllPortsOfThisHost() {
        assertThat(mvc.get().uri("/actuator/health/readiness").secure(true))
                .hasStatusOk()
                .doesNotContainHeader("Strict-Transport-Security");
    }
}
