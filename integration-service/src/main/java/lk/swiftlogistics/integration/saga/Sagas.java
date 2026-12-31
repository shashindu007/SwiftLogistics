package lk.swiftlogistics.integration.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** A saga is the way of one order through the CMS, the WMS and the ROS. */
@Service
public class Sagas {

    private static final Logger log = LoggerFactory.getLogger(Sagas.class);

    private final SagaRepository sagas;

    Sagas(SagaRepository sagas) {
        this.sagas = sagas;
    }

    /** The same order can come more than once. Only the first time creates a saga. */
    public void start(DeliveryOrder order) {
        if (sagas.insert(order)) {
            log.info("Saved a saga for {}", order.orderNumber());
        } else {
            log.info("{} already has a saga", order.orderNumber());
        }
    }
}
