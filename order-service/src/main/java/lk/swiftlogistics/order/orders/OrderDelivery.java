package lk.swiftlogistics.order.orders;

import java.time.Instant;
import java.util.UUID;
import lk.swiftlogistics.order.common.OrderChanged;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The last step of an order: the driver was there. MANDATORY: the routes call it in their transaction,
 * so the stop on the route and the order never say different things.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderDelivery {

    private static final Logger log = LoggerFactory.getLogger(OrderDelivery.class);

    private final OrderRepository orders;
    private final JsonMapper json;
    private final ApplicationEventPublisher changes;

    OrderDelivery(OrderRepository orders, JsonMapper json, ApplicationEventPublisher changes) {
        this.orders = orders;
        this.json = json;
        this.changes = changes;
    }

    public void delivered(UUID orderId, Instant at) {
        finish(orderId, at, IntegrationEvent.ORDER_DELIVERED, null);
    }

    public void failed(UUID orderId, Instant at, DeliveryFailure reason) {
        finish(orderId, at, IntegrationEvent.DELIVERY_FAILED, reason.name());
    }

    /** It is saved like an event of the other service, so the history of the order has all its steps in one place. */
    private void finish(UUID orderId, Instant at, String type, String reason) {
        if (orders.lockStatus(orderId) != OrderStatus.OUT_FOR_DELIVERY) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This package is not on the vehicle yet");
        }
        IntegrationEvent event = new IntegrationEvent(UUID.randomUUID(), type, orderId, orders.nextSequence(orderId),
                at, IntegrationEvent.Data.withReason(reason));
        orders.saveEvent(event, json.writeValueAsString(event));
        orders.saveStatus(orderId, event.orderStatus());
        changes.publishEvent(new OrderChanged(orderId));
        log.info("Order {} is now {}", orderId, event.orderStatus());
    }
}
