package lk.swiftlogistics.order.orders;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class OrderStatusTest {

    private static final Set<OrderStatus> FINAL =
            Set.of(OrderStatus.DELIVERED, OrderStatus.DELIVERY_FAILED, OrderStatus.REJECTED);

    /** With every other status, so all pairs are tested. */
    @ParameterizedTest
    @EnumSource
    void anOrderOnlyMovesForwardAndAFinalStatusNeverChanges(OrderStatus now) {
        for (OrderStatus next : OrderStatus.values()) {
            boolean isLater = next.ordinal() > now.ordinal();
            assertThat(now.canMoveTo(next)).as("%s to %s", now, next).isEqualTo(isLater && !FINAL.contains(now));
        }
    }
}
