package lk.swiftlogistics.order.orders;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import lk.swiftlogistics.order.outbox.Outbox;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
class OrderService {

    private final OrderRepository orders;
    private final Outbox outbox;
    private final JsonMapper json;

    OrderService(OrderRepository orders, Outbox outbox, JsonMapper json) {
        this.orders = orders;
        this.outbox = outbox;
        this.json = json;
    }

    /** The key, the order and its event are saved together. If one of them fails, nothing is saved. */
    @Transactional
    Order submit(UUID ownerId, String idempotencyKey, NewOrderRequest request) {
        String requestHash = hash(request);
        Optional<UUID> newOrderId = orders.saveKey(ownerId, idempotencyKey, requestHash);
        if (newOrderId.isPresent()) {
            Order order = orders.insert(newOrderId.get(), ownerId, request);
            outbox.add(OrderReceived.TYPE, order.id(), OrderReceived.SEQUENCE, OrderReceived.from(order, ownerId));
            return order;
        }

        OrderRepository.UsedKey usedKey = orders.findKey(ownerId, idempotencyKey);
        if (!usedKey.requestHash().equals(requestHash)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "This Idempotency-Key was already used for another order");
        }
        return orders.get(usedKey.orderId());
    }

    /** Another client's order gives the same answer as an unknown order. So nobody can find out which orders exist. */
    Order get(UUID id, UUID userId, boolean isOperator) {
        return orders.findVisible(id, userId, isOperator)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such order"));
    }

    /** The first page has the number 0. */
    OrderPage list(UUID userId, boolean isOperator, int page, int size) {
        // long, because a very high page number times the size does not fit into an int.
        long offset = (long) page * size;
        return new OrderPage(
                orders.listVisible(userId, isOperator, size, offset),
                page, size,
                orders.countVisible(userId, isOperator));
    }

    /** Equal requests have equal hashes. So we can compare requests without saving all their content again. */
    private String hash(NewOrderRequest request) {
        try {
            byte[] content = json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java version has SHA-256", e);
        }
    }
}
