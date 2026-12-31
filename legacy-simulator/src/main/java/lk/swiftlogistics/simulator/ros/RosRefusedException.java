package lk.swiftlogistics.simulator.ros;

import org.springframework.http.HttpStatus;

/** The request is wrong and will never work. */
class RosRefusedException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    RosRefusedException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status() {
        return status;
    }

    String code() {
        return code;
    }
}
