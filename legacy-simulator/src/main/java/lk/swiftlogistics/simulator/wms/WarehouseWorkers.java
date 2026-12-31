package lk.swiftlogistics.simulator.wms;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Plays the people in the warehouse: every package is ready a few seconds after its registration. */
@Component
@EnableScheduling
class WarehouseWorkers {

    private final WmsPackages packages;
    private final Duration readyAfter;

    WarehouseWorkers(WmsPackages packages, @Value("${wms.ready-after}") Duration readyAfter) {
        this.packages = packages;
        this.readyAfter = readyAfter;
    }

    @Scheduled(fixedDelay = 200)
    void pack() {
        packages.packAllRegisteredBefore(Instant.now().minus(readyAfter));
    }
}
