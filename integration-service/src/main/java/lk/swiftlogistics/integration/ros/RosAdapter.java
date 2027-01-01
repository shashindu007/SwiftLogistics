package lk.swiftlogistics.integration.ros;

import java.util.Arrays;
import java.util.Optional;
import lk.swiftlogistics.integration.saga.DeliveryOrder;
import lk.swiftlogistics.integration.saga.SagaStep;
import lk.swiftlogistics.integration.saga.StepRefusedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Translates an order into REST for the ROS. The contract is contracts/ros/openapi.yaml. */
@Component
@Order(3)
class RosAdapter implements SagaStep {

    private record Position(double latitude, double longitude) {
    }

    private record NewStop(String orderNumber, String address, Position position, int weightGrams) {
    }

    private record Stop(String stopId) {
    }

    private final RestClient ros;

    RosAdapter(RestClient.Builder builder, @Value("${ros.url}") String url, @Value("${ros.api-key}") String apiKey) {
        this.ros = builder.baseUrl(url).defaultHeader("X-Api-Key", apiKey).build();
    }

    @Override
    public String name() {
        return "ROS";
    }

    @Override
    public String execute(DeliveryOrder order) {
        NewStop stop = new NewStop(order.orderNumber(), order.address(),
                new Position(order.latitude(), order.longitude()), order.weightGrams());
        try {
            return ros.post().uri("/v1/stops")
                    .header("Idempotency-Key", order.requestKey(name()))
                    .body(stop)
                    .retrieve()
                    .body(Stop.class)
                    .stopId();
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict
                 | HttpClientErrorException.UnprocessableContent refused) {
            // Only these three say that the order is wrong. A 401, for example, is a mistake in our settings.
            throw new StepRefusedException(refused.getResponseBodyAs(ProblemDetail.class).getDetail());
        }
    }

    @Override
    public void undo(DeliveryOrder order) {
        find(order.orderNumber()).ifPresent(
                stopId -> ros.delete().uri("/v1/stops/{stopId}", stopId).retrieve().toBodilessEntity());
    }

    /** The ROS answers with one stop, or with an empty list when it does not know the order. */
    @Override
    public Optional<String> find(String orderNumber) {
        Stop[] stops = ros.get().uri("/v1/stops?orderNumber={orderNumber}", orderNumber)
                .retrieve().body(Stop[].class);
        return Arrays.stream(stops).map(Stop::stopId).findFirst();
    }
}
