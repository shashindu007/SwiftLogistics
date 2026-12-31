package lk.swiftlogistics.simulator.cms;

import lk.swiftlogistics.simulator.cms.xml.CancelOrderRequest;
import lk.swiftlogistics.simulator.cms.xml.CancelOrderResponse;
import lk.swiftlogistics.simulator.cms.xml.CreateOrderRequest;
import lk.swiftlogistics.simulator.cms.xml.CreateOrderResponse;
import lk.swiftlogistics.simulator.cms.xml.GetOrderRequest;
import lk.swiftlogistics.simulator.cms.xml.GetOrderResponse;
import lk.swiftlogistics.simulator.cms.xml.OrderStatus;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

/** Speaks SOAP: turns a message into a call of {@link CmsOrders} and the result into a message. No rules here. */
@Endpoint
class CmsEndpoint {

    static final String NAMESPACE = "http://swiftlogistics.lk/cms/v1";

    private final CmsOrders orders;

    CmsEndpoint(CmsOrders orders) {
        this.orders = orders;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "CreateOrderRequest")
    @ResponsePayload
    public CreateOrderResponse create(@RequestPayload CreateOrderRequest request) {
        CmsOrder.Content content = new CmsOrder.Content(request.getOrderNumber(), request.getClientId(),
                request.getProduct(), request.getQuantity(), request.getWeightGrams(),
                request.getRecipientName(), request.getAddress());
        CreateOrderResponse response = new CreateOrderResponse();
        response.setCmsReference(orders.create(request.getRequestKey(), content).reference());
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "CancelOrderRequest")
    @ResponsePayload
    public CancelOrderResponse cancel(@RequestPayload CancelOrderRequest request) {
        CancelOrderResponse response = new CancelOrderResponse();
        response.setStatus(statusOf(orders.cancel(request.getCmsReference())));
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "GetOrderRequest")
    @ResponsePayload
    public GetOrderResponse get(@RequestPayload GetOrderRequest request) {
        CmsOrder order = orders.get(request.getOrderNumber());
        GetOrderResponse response = new GetOrderResponse();
        response.setCmsReference(order.reference());
        response.setOrderNumber(order.content().orderNumber());
        response.setStatus(statusOf(order));
        return response;
    }

    private OrderStatus statusOf(CmsOrder order) {
        return order.cancelled() ? OrderStatus.CANCELLED : OrderStatus.ACTIVE;
    }
}
