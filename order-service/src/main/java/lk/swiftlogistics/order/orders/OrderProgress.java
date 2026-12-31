package lk.swiftlogistics.order.orders;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Changes the status of an order when integration-service reports something new. */
@Service
class OrderProgress {

    private static final Logger log = LoggerFactory.getLogger(OrderProgress.class);

    private final OrderRepository orders;

    OrderProgress(OrderRepository orders) {
        this.orders = orders;
    }

    /** The event and the new status are saved together. An event that we already know changes nothing. */
    @Transactional
    void apply(IntegrationEvent event, String payload) {
        if (!orders.saveEvent(event, payload)) {
            return;
        }
        if (event.type().equals(IntegrationEvent.ORDER_CONFIRMED)) {
            orders.saveReferences(event.orderId(), event.data().references());
        }
        if (event.type().equals(IntegrationEvent.ORDER_REJECTED)) {
            orders.saveRejectionReason(event.orderId(), event.data().reason());
        }
        OrderStatus next = event.orderStatus();
        if (orders.lockStatus(event.orderId()).canMoveTo(next)) {
            orders.saveStatus(event.orderId(), next);
            log.info("Order {} is now {}", event.orderId(), next);
        }
    }
}
