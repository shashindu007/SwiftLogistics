package lk.swiftlogistics.order.routes;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Every route starts here. */
@Component
class Warehouse {

    private final Position position;

    Warehouse(@Value("${routes.start.latitude}") double latitude, @Value("${routes.start.longitude}") double longitude) {
        this.position = new Position(latitude, longitude);
    }

    Position position() {
        return position;
    }
}
