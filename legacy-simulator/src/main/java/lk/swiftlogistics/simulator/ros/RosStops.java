package lk.swiftlogistics.simulator.ros;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lk.swiftlogistics.simulator.control.ActiveOrders;
import lk.swiftlogistics.simulator.control.FailureMode;
import lk.swiftlogistics.simulator.control.LegacySystem;
import lk.swiftlogistics.simulator.control.Switches;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The stops and their rules. This class knows nothing about HTTP requests.
 * Everything is in memory, so a restart deletes it. The methods are synchronized: one request at a time.
 */
@Component
class RosStops implements ActiveOrders {

    private static final Logger log = LoggerFactory.getLogger(RosStops.class);

    private final Map<String, Stop> byKey = new HashMap<>();
    private final Map<String, Stop> byId = new HashMap<>();
    private final Switches switches;
    /** Starts with the time. So after a restart, no new stop gets the number of a stop from before. */
    private long lastNumber = System.currentTimeMillis();

    RosStops(Switches switches) {
        this.switches = switches;
    }

    /** The same key gives the same stop. So a request can be sent again when its answer was lost. */
    synchronized Stop add(String key, Stop.Content content) {
        if (switches.is(LegacySystem.ROS, FailureMode.REFUSE)) {
            throw new RosRefusedException(HttpStatus.UNPROCESSABLE_CONTENT, "NOT_ACCEPTED",
                    "No vehicle can drive to this address");
        }
        Stop known = byKey.get(key);
        if (known != null) {
            if (!known.content().equals(content)) {
                throw new RosRefusedException(HttpStatus.CONFLICT, "KEY_USED_FOR_ANOTHER_STOP",
                        "This key was already used for " + known.stopId());
            }
            return known;
        }
        if (!content.position().isInDeliveryArea()) {
            throw new RosRefusedException(HttpStatus.UNPROCESSABLE_CONTENT, "OUTSIDE_DELIVERY_AREA",
                    "The address is outside the delivery area");
        }
        if (find(content.orderNumber()).isPresent()) {
            throw new RosRefusedException(HttpStatus.CONFLICT, "ORDER_ALREADY_ADDED",
                    content.orderNumber() + " was added with another key");
        }

        lastNumber++;
        Stop stop = new Stop("STOP-" + lastNumber, content);
        byKey.put(key, stop);
        byId.put(stop.stopId(), stop);
        log.info("Added {} for {}", stop.stopId(), content.orderNumber());
        return stop;
    }

    synchronized void remove(String stopId) {
        byId.remove(stopId);
        log.info("Removed {}", stopId);
    }

    synchronized Optional<Stop> find(String orderNumber) {
        return byId.values().stream().filter(stop -> stop.content().orderNumber().equals(orderNumber)).findFirst();
    }

    /** When some stops do not exist, the answer names all of them. So the client can ask again without them. */
    synchronized List<Stop> getAll(List<String> stopIds) {
        List<String> unknown = stopIds.stream().distinct().filter(stopId -> !byId.containsKey(stopId)).toList();
        if (!unknown.isEmpty()) {
            throw new UnknownStopsException(unknown);
        }
        return stopIds.stream().distinct().map(byId::get).toList();
    }

    @Override
    public LegacySystem system() {
        return LegacySystem.ROS;
    }

    @Override
    public synchronized List<String> activeOrderNumbers() {
        return byId.values().stream().map(stop -> stop.content().orderNumber()).toList();
    }
}
