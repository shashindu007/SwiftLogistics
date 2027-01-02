package lk.swiftlogistics.integration.saga;

/** The other system refuses the order, for example because the address is outside the delivery area. */
public class StepRefusedException extends RuntimeException {

    public StepRefusedException(String reason) {
        super(reason == null ? "No reason was given" : reason);
    }
}
