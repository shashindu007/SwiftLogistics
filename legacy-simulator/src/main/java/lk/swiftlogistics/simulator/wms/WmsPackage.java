package lk.swiftlogistics.simulator.wms;

import java.time.Instant;

/** One package in the warehouse. */
record WmsPackage(String number, String order, int weightGrams, Status status, Instant registeredAt) {

    enum Status {
        REGISTERED, READY, LOADED, CANCELLED
    }

    WmsPackage with(Status newStatus) {
        return new WmsPackage(number, order, weightGrams, newStatus, registeredAt);
    }
}
