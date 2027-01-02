package lk.swiftlogistics.order.limits;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The part "limits" of application.yaml. */
@ConfigurationProperties("limits")
record LimitSettings(Rule visitor, Rule login, Rule order) {

    /** For example 10 requests in 15 minutes. */
    record Rule(int requests, Duration period) {
    }

    Rule of(Limit limit) {
        return switch (limit) {
            case VISITOR -> visitor;
            case LOGIN -> login;
            case ORDER -> order;
        };
    }
}
