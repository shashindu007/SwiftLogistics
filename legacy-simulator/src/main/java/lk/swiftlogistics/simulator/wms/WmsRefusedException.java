package lk.swiftlogistics.simulator.wms;

/** The request is wrong and will never work. */
class WmsRefusedException extends RuntimeException {

    private final String code;

    WmsRefusedException(String code, String message) {
        super(message);
        this.code = code;
    }

    String code() {
        return code;
    }
}
