package lk.swiftlogistics.simulator.control;

/** Tells the other classes that somebody used a switch. */
public record SwitchChanged(LegacySystem system, FailureMode mode) {
}
