package lk.swiftlogistics.order.limits;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Becomes the answer 429. The header Retry-After is for programs, and the text is for people. */
class TooManyRequestsException extends ErrorResponseException {

    TooManyRequestsException(long secondsToWait) {
        super(HttpStatus.TOO_MANY_REQUESTS,
                ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, text(secondsToWait)), null);
        getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(secondsToWait));
    }

    private static String text(long seconds) {
        long minutes = Math.ceilDiv(seconds, 60);
        return "Too many requests. Please wait " + (minutes == 1 ? "1 minute." : minutes + " minutes.");
    }
}
