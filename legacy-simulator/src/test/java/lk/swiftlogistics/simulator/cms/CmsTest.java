package lk.swiftlogistics.simulator.cms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import lk.swiftlogistics.simulator.SimulatorTest;
import lk.swiftlogistics.simulator.cms.xml.CancelOrderRequest;
import lk.swiftlogistics.simulator.cms.xml.CancelOrderResponse;
import lk.swiftlogistics.simulator.cms.xml.CmsError;
import lk.swiftlogistics.simulator.cms.xml.CreateOrderRequest;
import lk.swiftlogistics.simulator.cms.xml.CreateOrderResponse;
import lk.swiftlogistics.simulator.cms.xml.ErrorCode;
import lk.swiftlogistics.simulator.cms.xml.GetOrderRequest;
import lk.swiftlogistics.simulator.cms.xml.GetOrderResponse;
import lk.swiftlogistics.simulator.cms.xml.OrderStatus;
import lk.swiftlogistics.simulator.control.FailureMode;
import lk.swiftlogistics.simulator.control.LegacySystem;
import lk.swiftlogistics.simulator.control.Switches;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.ws.client.WebServiceTransportException;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.soap.client.SoapFaultClientException;

/** Sends real SOAP messages over HTTP, like integration-service does later. */
@SimulatorTest
class CmsTest {

    private static final AtomicInteger LAST_NUMBER = new AtomicInteger(1000);

    @LocalServerPort
    int port;
    @Autowired
    Switches switches;
    @Autowired
    MockMvcTester mvc;

    private final Jaxb2Marshaller xml = new Jaxb2Marshaller();
    private final WebServiceTemplate cms = new WebServiceTemplate(xml);

    @BeforeEach
    void connect() {
        xml.setPackagesToScan("lk.swiftlogistics.simulator.cms.xml");
        cms.setDefaultUri(address());
    }

    @AfterEach
    void repair() {
        switches.set(LegacySystem.CMS, FailureMode.NORMAL);
        switches.set(LegacySystem.ROS, FailureMode.NORMAL);
    }

    // ---- the three operations

    @Test
    void anOrderIsCreatedAndCanBeRead() {
        CreateOrderRequest request = newOrder();

        String reference = create(request);
        GetOrderResponse order = get(request.getOrderNumber());

        assertThat(reference).matches("CMS-\\d+");
        assertThat(order.getCmsReference()).isEqualTo(reference);
        assertThat(order.getOrderNumber()).isEqualTo(request.getOrderNumber());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ACTIVE);
    }

    @Test
    void anOrderCanBeCancelledTwice() {
        CreateOrderRequest request = newOrder();
        String reference = create(request);

        assertThat(cancel(reference)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancel(reference)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(get(request.getOrderNumber()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void theComparisonSeesOnlyActiveOrdersAlsoWhileTheCmsIsDown() {
        CreateOrderRequest active = newOrder();
        CreateOrderRequest cancelled = newOrder();
        create(active);
        cancel(create(cancelled));
        switches.set(LegacySystem.CMS, FailureMode.DOWN);

        assertThat(mvc.get().uri("/simulator/orders/CMS")).hasStatusOk().bodyJson().extractingPath("$").asArray()
                .containsOnlyOnce(active.getOrderNumber()).doesNotContain(cancelled.getOrderNumber());
    }

    @Test
    void theWsdlDescribesTheThreeOperations() throws Exception {
        HttpResponse<String> wsdl = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(address() + "/cms.wsdl")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(wsdl.statusCode()).isEqualTo(200);
        assertThat(wsdl.body()).contains("operation name=\"CreateOrder\"", "operation name=\"CancelOrder\"",
                "operation name=\"GetOrder\"");
    }

    // ---- the same request more than once

    @Test
    void theSameKeyTwiceGivesTheSameReference() {
        CreateOrderRequest request = newOrder();

        assertThat(create(request)).isEqualTo(create(request));
    }

    @Test
    void tenEqualRequestsAtTheSameMomentCreateOneOrder() throws Exception {
        CreateOrderRequest request = newOrder();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> answers = new ArrayList<>();

        try (ExecutorService threads = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                answers.add(threads.submit(() -> {
                    start.await();
                    return create(request);
                }));
            }
            start.countDown();
        }

        Set<String> references = new HashSet<>();
        for (Future<String> answer : answers) {
            references.add(answer.get());
        }
        assertThat(references).hasSize(1);
    }

    @Test
    void theSameKeyWithAnotherOrderIsRefused() {
        CreateOrderRequest request = newOrder();
        create(request);
        request.setQuantity(99);

        assertRefused(ErrorCode.KEY_USED_FOR_ANOTHER_ORDER, request);
    }

    @Test
    void theSameOrderWithAnotherKeyIsRefused() {
        CreateOrderRequest request = newOrder();
        create(request);
        request.setRequestKey("another-key-" + UUID.randomUUID());

        assertRefused(ErrorCode.ORDER_ALREADY_EXISTS, request);
    }

    // ---- wrong requests

    @Test
    void anUnknownOrderIsRefused() {
        GetOrderRequest get = new GetOrderRequest();
        get.setOrderNumber("ORD-1");
        CancelOrderRequest cancel = new CancelOrderRequest();
        cancel.setCmsReference("CMS-1");

        assertRefused(ErrorCode.UNKNOWN_ORDER, get);
        assertRefused(ErrorCode.UNKNOWN_ORDER, cancel);
    }

    @Test
    void aRequestThatBreaksTheContractIsRefused() {
        CreateOrderRequest withoutAddress = newOrder();
        withoutAddress.setAddress(null);
        CreateOrderRequest withoutWeight = newOrder();
        withoutWeight.setWeightGrams(0);

        assertRefused(ErrorCode.INVALID_REQUEST, withoutAddress);
        assertRefused(ErrorCode.INVALID_REQUEST, withoutWeight);
    }

    /** An attack: the XML asks the server to put one of its own files into the order. */
    @Test
    void aRequestCannotReadFilesOfTheServer(@TempDir Path folder) throws Exception {
        Path secret = Files.writeString(folder.resolve("secret.txt"), "TOP-SECRET");
        String attack = "<!DOCTYPE x [<!ENTITY file SYSTEM \"%s\">]>".formatted(secret.toUri());

        HttpResponse<String> normal = sendXml("", "ORD-1");
        HttpResponse<String> attacked = sendXml(attack, "&file;");

        assertThat(normal.body()).contains("The CMS does not know ORD-1");
        assertThat(attacked.statusCode()).isGreaterThanOrEqualTo(400);
        assertThat(attacked.body()).doesNotContain("TOP-SECRET").doesNotContain("The CMS does not know");
    }

    // ---- switches

    @Test
    void onlyTheCmsSwitchStopsTheCms() {
        switches.set(LegacySystem.ROS, FailureMode.DOWN);
        create(newOrder());

        switches.set(LegacySystem.CMS, FailureMode.DOWN);
        assertThatThrownBy(() -> create(newOrder())).isInstanceOf(WebServiceTransportException.class)
                .hasMessageContaining("503");
    }

    @Test
    void aCmsThatRefusesSaysNoOnlyToNewOrders() {
        String known = create(newOrder());
        switches.set(LegacySystem.CMS, FailureMode.REFUSE);

        assertRefused(ErrorCode.NOT_ACCEPTED, newOrder());
        assertThat(cancel(known)).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void whenTheAnswerIsLostTheOrderIsStillCreated() {
        CreateOrderRequest request = newOrder();
        switches.set(LegacySystem.CMS, FailureMode.LOSE_ANSWER);
        assertThatThrownBy(() -> create(request)).isInstanceOf(WebServiceTransportException.class)
                .hasMessageContaining("504");

        switches.set(LegacySystem.CMS, FailureMode.NORMAL);
        assertThat(get(request.getOrderNumber()).getStatus()).isEqualTo(OrderStatus.ACTIVE);
    }

    // ---- helpers

    private String address() {
        return "http://localhost:" + port + "/cms";
    }

    private HttpResponse<String> sendXml(String beforeTheEnvelope, String orderNumber) throws Exception {
        String body = """
                <?xml version="1.0"?>
                %s
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
                  <GetOrderRequest xmlns="http://swiftlogistics.lk/cms/v1"><orderNumber>%s</orderNumber></GetOrderRequest>
                </s:Body></s:Envelope>
                """.formatted(beforeTheEnvelope, orderNumber);
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(address())).header("Content-Type", "text/xml")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private CreateOrderRequest newOrder() {
        CreateOrderRequest request = new CreateOrderRequest();
        request.setOrderNumber("ORD-" + LAST_NUMBER.incrementAndGet());
        request.setRequestKey(request.getOrderNumber() + "-CMS");
        request.setClientId(UUID.randomUUID().toString());
        request.setProduct("Tea set");
        request.setQuantity(2);
        request.setWeightGrams(1200);
        request.setRecipientName("Nimal Perera");
        request.setAddress("12 Galle Road, Colombo 03");
        return request;
    }

    private String create(CreateOrderRequest request) {
        return ((CreateOrderResponse) cms.marshalSendAndReceive(request)).getCmsReference();
    }

    private OrderStatus cancel(String reference) {
        CancelOrderRequest request = new CancelOrderRequest();
        request.setCmsReference(reference);
        return ((CancelOrderResponse) cms.marshalSendAndReceive(request)).getStatus();
    }

    private GetOrderResponse get(String orderNumber) {
        GetOrderRequest request = new GetOrderRequest();
        request.setOrderNumber(orderNumber);
        return (GetOrderResponse) cms.marshalSendAndReceive(request);
    }

    /** A Client fault says: do not try again. The code inside says why. */
    private void assertRefused(ErrorCode code, Object request) {
        SoapFaultClientException fault = catchThrowableOfType(SoapFaultClientException.class,
                () -> cms.marshalSendAndReceive(request));

        assertThat(fault).as("a SOAP fault").isNotNull();
        assertThat(fault.getFaultCode().getLocalPart()).isEqualTo("Client");
        CmsError error = (CmsError) xml.unmarshal(
                fault.getSoapFault().getFaultDetail().getDetailEntries().next().getSource());
        assertThat(error.getCode()).isEqualTo(code);
        assertThat(error.getMessage()).isNotBlank();
    }
}
