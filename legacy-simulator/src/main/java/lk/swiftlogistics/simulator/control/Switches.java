package lk.swiftlogistics.simulator.control;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Each system has a switch to break it and to repair it. After a restart, all systems work again. */
@Component
public class Switches {

    private static final Logger log = LoggerFactory.getLogger(Switches.class);

    private final Map<LegacySystem, FailureMode> modes = new EnumMap<>(LegacySystem.class);
    private final Duration slowFor;
    private final ApplicationEventPublisher publisher;

    Switches(@Value("${simulator.slow-for}") Duration slowFor, ApplicationEventPublisher publisher) {
        this.slowFor = slowFor;
        this.publisher = publisher;
        for (LegacySystem system : LegacySystem.values()) {
            modes.put(system, FailureMode.NORMAL);
        }
    }

    public synchronized void set(LegacySystem system, FailureMode mode) {
        modes.put(system, mode);
        log.info("Switch: {} is {}", system, mode);
        publisher.publishEvent(new SwitchChanged(system, mode));
    }

    public synchronized boolean is(LegacySystem system, FailureMode mode) {
        return modes.get(system) == mode;
    }

    synchronized Map<LegacySystem, FailureMode> all() {
        return new EnumMap<>(modes);
    }

    /** Not synchronized: a slow system must not stop the others, and the switch must still work. */
    public void waitLikeASlowSystem() {
        try {
            Thread.sleep(slowFor);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
