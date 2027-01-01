package lk.swiftlogistics.integration.comparison;

import java.time.OffsetDateTime;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.stereotype.Component;

/**
 * GET /actuator/comparison?since=2027-01-04T08:00:00Z, a tool for the people who run the platform.
 * The time is required: an old order can be deleted in another system, and this is not a difference.
 */
@Component
@Endpoint(id = "comparison")
class ComparisonEndpoint {

    private final Comparison comparison;

    ComparisonEndpoint(Comparison comparison) {
        this.comparison = comparison;
    }

    @ReadOperation
    ComparisonResult compare(OffsetDateTime since) {
        return comparison.compare(since);
    }
}
