package lk.swiftlogistics.simulator.cms;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.swiftlogistics.simulator.cms.xml.ErrorCode;
import lk.swiftlogistics.simulator.control.ActiveOrders;
import lk.swiftlogistics.simulator.control.FailureMode;
import lk.swiftlogistics.simulator.control.LegacySystem;
import lk.swiftlogistics.simulator.control.Switches;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The data and the rules of the CMS. This class knows nothing about SOAP.
 * Everything is in memory, so a restart deletes it. The methods are synchronized: one request at a time.
 */
@Component
class CmsOrders implements ActiveOrders {

    private static final Logger log = LoggerFactory.getLogger(CmsOrders.class);

    private final Map<String, CmsOrder> byReference = new HashMap<>();
    private final Map<String, String> referenceByKey = new HashMap<>();
    private final Map<String, String> referenceByNumber = new HashMap<>();
    private final Switches switches;
    private int lastNumber = 5000;

    CmsOrders(Switches switches) {
        this.switches = switches;
    }

    /** The same key gives the same order. So a request can be sent again when its answer was lost. */
    synchronized CmsOrder create(String requestKey, CmsOrder.Content content) {
        if (switches.is(LegacySystem.CMS, FailureMode.REFUSE)) {
            throw new CmsRefusedException(ErrorCode.NOT_ACCEPTED, "The contract of this client has ended");
        }
        String knownReference = referenceByKey.get(requestKey);
        if (knownReference != null) {
            return sameOrder(byReference.get(knownReference), content);
        }
        if (referenceByNumber.containsKey(content.orderNumber())) {
            throw new CmsRefusedException(ErrorCode.ORDER_ALREADY_EXISTS,
                    content.orderNumber() + " was already created with another key");
        }

        lastNumber++;
        CmsOrder order = new CmsOrder("CMS-" + lastNumber, content, false);
        byReference.put(order.reference(), order);
        referenceByKey.put(requestKey, order.reference());
        referenceByNumber.put(content.orderNumber(), order.reference());
        log.info("Created {} for {}", order.reference(), content.orderNumber());
        return order;
    }

    synchronized CmsOrder cancel(String reference) {
        CmsOrder cancelled = known(byReference.get(reference), reference).cancel();
        byReference.put(reference, cancelled);
        log.info("Cancelled {}", reference);
        return cancelled;
    }

    synchronized CmsOrder get(String orderNumber) {
        return known(byReference.get(referenceByNumber.get(orderNumber)), orderNumber);
    }

    @Override
    public LegacySystem system() {
        return LegacySystem.CMS;
    }

    @Override
    public synchronized List<String> activeOrderNumbers() {
        return byReference.values().stream()
                .filter(order -> !order.cancelled())
                .map(order -> order.content().orderNumber())
                .toList();
    }

    private CmsOrder sameOrder(CmsOrder order, CmsOrder.Content content) {
        if (!order.content().equals(content)) {
            throw new CmsRefusedException(ErrorCode.KEY_USED_FOR_ANOTHER_ORDER,
                    "This key was already used for " + order.reference() + " with other content");
        }
        return order;
    }

    private CmsOrder known(CmsOrder order, String name) {
        if (order == null) {
            throw new CmsRefusedException(ErrorCode.UNKNOWN_ORDER, "The CMS does not know " + name);
        }
        return order;
    }
}
