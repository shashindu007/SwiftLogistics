package lk.swiftlogistics.simulator.wms;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import lk.swiftlogistics.simulator.control.ActiveOrders;
import lk.swiftlogistics.simulator.control.FailureMode;
import lk.swiftlogistics.simulator.control.LegacySystem;
import lk.swiftlogistics.simulator.control.Switches;
import lk.swiftlogistics.simulator.wms.WmsPackage.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The data and the rules of the WMS. This class knows nothing about TCP.
 * Everything is in memory, so a restart deletes it. The methods are synchronized: one request at a time.
 */
@Component
class WmsPackages implements ActiveOrders {

    private static final Logger log = LoggerFactory.getLogger(WmsPackages.class);

    private final Map<String, WmsPackage> byNumber = new HashMap<>();
    private final Map<String, String> numberByKey = new HashMap<>();
    private final Map<String, String> numberByOrder = new HashMap<>();
    private final List<WmsEvent> events = new ArrayList<>();
    private final List<Consumer<WmsEvent>> listeners = new ArrayList<>();
    private final Switches switches;
    /** Starts with the time. So after a restart, no new package gets the number of a package from before. */
    private long lastNumber = System.currentTimeMillis();
    /** Also starts with the time, because clients ask for "all events after this number". */
    private long lastSeq = System.currentTimeMillis();

    WmsPackages(Switches switches) {
        this.switches = switches;
    }

    /** The same key gives the same package. So a request can be sent again when its answer was lost. */
    synchronized WmsPackage register(String key, String order, int weightGrams) {
        if (switches.is(LegacySystem.WMS, FailureMode.REFUSE)) {
            throw new WmsRefusedException("NOT_ACCEPTED", "The warehouse does not store this product");
        }
        String knownNumber = numberByKey.get(key);
        if (knownNumber != null) {
            return samePackage(byNumber.get(knownNumber), order, weightGrams);
        }
        if (numberByOrder.containsKey(order)) {
            throw new WmsRefusedException("ORDER_ALREADY_REGISTERED", order + " was registered with another key");
        }

        lastNumber++;
        WmsPackage added = new WmsPackage("PKG-" + lastNumber, order, weightGrams, Status.REGISTERED, Instant.now());
        byNumber.put(added.number(), added);
        numberByKey.put(key, added.number());
        numberByOrder.put(order, added.number());
        log.info("Registered {} for {}", added.number(), order);
        return added;
    }

    synchronized WmsPackage cancel(String number) {
        WmsPackage cancelled = known(byNumber.get(number), number).with(Status.CANCELLED);
        byNumber.put(number, cancelled);
        log.info("Cancelled {}", number);
        return cancelled;
    }

    synchronized WmsPackage find(String order) {
        return known(byNumber.get(numberByOrder.get(order)), order);
    }

    @Override
    public LegacySystem system() {
        return LegacySystem.WMS;
    }

    @Override
    public synchronized List<String> activeOrderNumbers() {
        return byNumber.values().stream()
                .filter(each -> each.status() != Status.CANCELLED)
                .map(WmsPackage::order)
                .toList();
    }

    /** The warehouse workers pack every package that has waited long enough. */
    synchronized void packAllRegisteredBefore(Instant time) {
        List<WmsPackage> waiting = byNumber.values().stream()
                .filter(each -> each.status() == Status.REGISTERED && each.registeredAt().isBefore(time))
                .toList();
        waiting.forEach(each -> change(each, Status.READY));
    }

    /** Only a packed package can be put on a vehicle. */
    synchronized void load(String number) {
        WmsPackage found = known(byNumber.get(number), number);
        if (found.status() != Status.READY) {
            throw new WmsRefusedException("NOT_READY", number + " is " + found.status());
        }
        change(found, Status.LOADED);
    }

    /** Sends all events after this seq, and from now on every new one. The listener must not block. */
    synchronized void subscribe(long after, Consumer<WmsEvent> listener) {
        events.stream().filter(event -> event.seq() > after).forEach(listener);
        listeners.add(listener);
    }

    synchronized void unsubscribe(Consumer<WmsEvent> listener) {
        listeners.remove(listener);
    }

    private void change(WmsPackage old, Status status) {
        WmsPackage changed = old.with(status);
        byNumber.put(changed.number(), changed);
        lastSeq++;
        WmsEvent event = new WmsEvent(lastSeq, changed);
        events.add(event);
        listeners.forEach(listener -> listener.accept(event));
        log.info("{} is {}", changed.number(), status);
    }

    private WmsPackage samePackage(WmsPackage found, String order, int weightGrams) {
        if (!found.order().equals(order) || found.weightGrams() != weightGrams) {
            throw new WmsRefusedException("KEY_USED_FOR_ANOTHER_PACKAGE", "This key was already used for " + found.number());
        }
        return found;
    }

    private WmsPackage known(WmsPackage found, String name) {
        if (found == null) {
            throw new WmsRefusedException("UNKNOWN_PACKAGE", "The WMS does not know " + name);
        }
        return found;
    }
}
