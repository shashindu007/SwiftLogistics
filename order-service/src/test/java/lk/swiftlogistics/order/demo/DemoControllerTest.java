package lk.swiftlogistics.order.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.client.RestClient;

/** Without the whole service. The simulator is played. */
class DemoControllerTest {

    private static final String SWITCHES = "http://simulator/simulator/switches";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer simulator = MockRestServiceServer.bindTo(builder).build();
    private final MockMvcTester mvc = MockMvcTester.of(new DemoController(builder, "http://simulator"));

    @Test
    void aClickGoesToTheSimulatorAndItsAnswerComesBack() {
        String answer = "{\"CMS\": \"NORMAL\", \"WMS\": \"DOWN\", \"ROS\": \"NORMAL\"}";
        simulator.expect(requestTo(SWITCHES + "/WMS/DOWN")).andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess(answer, MediaType.APPLICATION_JSON));

        assertThat(mvc.put().uri("/api/v1/demo/switches/WMS/DOWN")).hasStatusOk().bodyJson().isStrictlyEqualTo(answer);
    }

    @Test
    void anUnknownSystemOrModeNeverReachesTheSimulator() {
        assertThat(mvc.put().uri("/api/v1/demo/switches/BANK/DOWN")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.put().uri("/api/v1/demo/switches/WMS/EXPLODE")).hasStatus(HttpStatus.BAD_REQUEST);
        simulator.verify();
    }

    @Test
    void aStoppedSimulatorGives503() {
        simulator.expect(requestTo(SWITCHES)).andRespond(withException(new IOException("Connection refused")));

        assertThat(mvc.get().uri("/api/v1/demo/switches")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void theControllerExistsOnlyInDemoMode() {
        ApplicationContextRunner service = new ApplicationContextRunner()
                .withBean(RestClient.Builder.class, RestClient::builder)
                .withUserConfiguration(DemoController.class)
                .withPropertyValues("demo.simulator-url=http://simulator");

        service.run(context -> assertThat(context).doesNotHaveBean(DemoController.class));
        service.withPropertyValues("demo.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(DemoController.class));
        service.withPropertyValues("demo.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(DemoController.class));
    }
}
