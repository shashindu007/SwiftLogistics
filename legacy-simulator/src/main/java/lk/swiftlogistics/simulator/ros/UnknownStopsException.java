package lk.swiftlogistics.simulator.ros;

import java.util.List;
import org.springframework.http.HttpStatus;

/** The request has stops that do not exist. */
class UnknownStopsException extends RosRefusedException {

    private final List<String> stopIds;

    UnknownStopsException(List<String> stopIds) {
        super(HttpStatus.NOT_FOUND, "UNKNOWN_STOP", "The ROS does not know " + stopIds.size() + " of the stops");
        this.stopIds = stopIds;
    }

    List<String> stopIds() {
        return stopIds;
    }
}
