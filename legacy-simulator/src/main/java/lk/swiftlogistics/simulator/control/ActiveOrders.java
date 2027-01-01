package lk.swiftlogistics.simulator.control;

import java.util.List;

/** Looks directly into the memory of one system. So a comparison does not need the protocol of this system. */
public interface ActiveOrders {

    LegacySystem system();

    /** Without the cancelled orders. If a system had an order twice, its number would be in the list twice. */
    List<String> activeOrderNumbers();
}
