package lk.swiftlogistics.integration.cms;

import java.util.Optional;
import lk.swiftlogistics.integration.cms.xml.CancelOrderRequest;
import lk.swiftlogistics.integration.cms.xml.CmsError;
import lk.swiftlogistics.integration.cms.xml.CreateOrderRequest;
import lk.swiftlogistics.integration.cms.xml.CreateOrderResponse;
import lk.swiftlogistics.integration.cms.xml.ErrorCode;
import lk.swiftlogistics.integration.cms.xml.GetOrderRequest;
import lk.swiftlogistics.integration.cms.xml.GetOrderResponse;
import lk.swiftlogistics.integration.cms.xml.OrderStatus;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.SagaStep;
import lk.swiftlogistics.integration.saga.StepRefusedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.webservices.client.WebServiceTemplateBuilder;
import org.springframework.core.annotation.Order;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.stereotype.Component;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.SoapVersion;
import org.springframework.ws.soap.client.SoapFaultClientException;

/** Translates an order into SOAP for the CMS. The contract is contracts/cms/cms.xsd. */
@Component
@Order(1)
class CmsAdapter implements SagaStep {

    private final Jaxb2Marshaller xml = new Jaxb2Marshaller();
    private final WebServiceTemplate cms;

    CmsAdapter(WebServiceTemplateBuilder builder, @Value("${cms.url}") String url) {
        xml.setContextPath(CreateOrderRequest.class.getPackageName());
        this.cms = builder.setDefaultUri(url).setMarshaller(xml).setUnmarshaller(xml).build();
    }

    @Override
    public String name() {
        return "CMS";
    }

    @Override
    public String execute(DeliveryOrder order) {
        CreateOrderRequest request = new CreateOrderRequest();
        request.setRequestKey(order.requestKey(name()));
        request.setOrderNumber(order.orderNumber());
        request.setClientId(order.clientId().toString());
        request.setProduct(order.product());
        request.setQuantity(order.quantity());
        request.setWeightGrams(order.weightGrams());
        request.setRecipientName(order.recipientName());
        request.setAddress(order.address());
        try {
            CreateOrderResponse answer = (CreateOrderResponse) cms.marshalSendAndReceive(request);
            return answer.getCmsReference();
        } catch (SoapFaultClientException fault) {
            // A Client fault means: the request is wrong. A Server fault means: the CMS has a problem.
            if (SoapVersion.SOAP_11.getClientOrSenderFaultName().equals(fault.getFaultCode())) {
                throw new StepRefusedException(fault.getMessage());
            }
            throw fault;
        }
    }

    @Override
    public void undo(DeliveryOrder order) {
        find(order.orderNumber()).ifPresent(reference -> {
            CancelOrderRequest cancel = new CancelOrderRequest();
            cancel.setCmsReference(reference);
            cms.marshalSendAndReceive(cancel);
        });
    }

    @Override
    public Optional<String> find(String orderNumber) {
        GetOrderRequest question = new GetOrderRequest();
        question.setOrderNumber(orderNumber);
        try {
            GetOrderResponse found = (GetOrderResponse) cms.marshalSendAndReceive(question);
            return found.getStatus() == OrderStatus.ACTIVE ? Optional.of(found.getCmsReference()) : Optional.empty();
        } catch (SoapFaultClientException fault) {
            if (saysUnknownOrder(fault)) {
                return Optional.empty();
            }
            throw fault;
        }
    }

    private boolean saysUnknownOrder(SoapFaultClientException fault) {
        SoapFaultDetail detail = fault.getSoapFault().getFaultDetail();
        return detail != null
                && xml.unmarshal(detail.getDetailEntries().next().getSource()) instanceof CmsError error
                && error.getCode() == ErrorCode.UNKNOWN_ORDER;
    }
}
