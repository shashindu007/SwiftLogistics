package lk.swiftlogistics.order.proof;

import java.util.UUID;
import lk.swiftlogistics.order.routes.DriverRoutes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** The photo or the signature for a delivery. */
@Service
class Proofs {

    private static final Logger log = LoggerFactory.getLogger(Proofs.class);

    private final ProofRepository proofs;
    private final DriverRoutes routes;

    Proofs(ProofRepository proofs, DriverRoutes routes) {
        this.proofs = proofs;
        this.routes = routes;
    }

    /** A second picture replaces the first one, but only until the stop is finished. */
    @Transactional
    void save(UUID driverId, UUID orderId, Picture picture) {
        routes.lockOpenStop(driverId, orderId);
        proofs.save(orderId, driverId, picture);
        log.info("Order {} has a proof with {} bytes", orderId, picture.content().length);
    }

    /** The same answer for "no picture" and "not your order". */
    Picture get(UUID orderId, UUID userId, boolean isOperator) {
        return proofs.findVisible(orderId, userId, isOperator)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no picture"));
    }
}
