package lk.swiftlogistics.simulator.control;

/** What is wrong with a system at the moment. */
public enum FailureMode {

    NORMAL,
    /** It does not work at all. */
    DOWN,
    /** It works, but the answer comes too late. */
    SLOW,
    /** It says no to every new order. Cancelling still works. */
    REFUSE,
    /** It does its work, but the answer never arrives. */
    LOSE_ANSWER
}
