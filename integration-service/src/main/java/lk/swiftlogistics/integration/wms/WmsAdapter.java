package lk.swiftlogistics.integration.wms;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.SagaStep;
import lk.swiftlogistics.integration.saga.StepRefusedException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Translates an order into the protocol of the WMS. The contract is contracts/wms/protocol.md. */
@Component
@Order(2)
class WmsAdapter implements SagaStep {

    private final WmsClient wms;

    WmsAdapter(WmsClient wms) {
        this.wms = wms;
    }

    @Override
    public String name() {
        return "WMS";
    }

    @Override
    public String execute(DeliveryOrder order) {
        WmsMessage question = WmsMessage.of("REGISTER")
                .with("key", order.requestKey(name()))
                .with("order", order.orderNumber())
                .with("weightGrams", order.weightGrams());
        try {
            WmsMessage answer = wms.ask(question);
            return switch (answer.type()) {
                case "OK" -> answer.get("package");
                case "REFUSED" -> throw new StepRefusedException(answer.get("reason"));
                default -> throw new IOException("The WMS answered " + answer.toText());
            };
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    @Override
    public void undo(DeliveryOrder order) {
        find(order.orderNumber()).ifPresent(this::cancel);
    }

    private void cancel(String packageNumber) {
        try {
            WmsMessage answer = wms.ask(WmsMessage.of("CANCEL").with("package", packageNumber));
            if (!answer.type().equals("OK")) {
                throw new IOException("The WMS answered " + answer.toText());
            }
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    @Override
    public Optional<String> find(String orderNumber) {
        try {
            WmsMessage answer = wms.ask(WmsMessage.of("QUERY").with("order", orderNumber));
            if (answer.type().equals("REFUSED") && answer.get("code").equals("UNKNOWN_PACKAGE")) {
                return Optional.empty();
            }
            if (!answer.type().equals("OK")) {
                throw new IOException("The WMS answered " + answer.toText());
            }
            return answer.get("status").equals("CANCELLED") ? Optional.empty() : Optional.of(answer.get("package"));
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }
}
