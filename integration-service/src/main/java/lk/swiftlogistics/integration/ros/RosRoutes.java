package lk.swiftlogistics.integration.ros;

import java.util.List;
import lk.swiftlogistics.integration.routes.PlanRefusedException;
import lk.swiftlogistics.integration.routes.PlanRequest;
import lk.swiftlogistics.integration.routes.PlannedRoutes;
import lk.swiftlogistics.integration.routes.RoutePlanner;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Lets the ROS plan routes. The contract is contracts/ros/openapi.yaml. */
@Component
class RosRoutes implements RoutePlanner {

    private record Question(PlanRequest.Position start, List<PlanRequest.Vehicle> vehicles, List<String> stopIds) {
    }

    private record Answer(List<PlannedRoutes.Route> routes, List<String> notPlanned) {
    }

    private record UnknownStops(List<String> unknownStops) {
    }

    private final RestClient ros;

    RosRoutes(RestClient rosClient) {
        this.ros = rosClient;
    }

    /** One stop that the ROS does not know must not stop the others. So we ask a second time without such stops. */
    @Override
    public PlannedRoutes plan(PlanRequest request) {
        try {
            return ask(request, request.stopIds(), List.of());
        } catch (HttpClientErrorException.NotFound notFound) {
            List<String> unknown = unknownStops(notFound);
            List<String> known = request.stopIds().stream().filter(stopId -> !unknown.contains(stopId)).toList();
            if (known.isEmpty()) {
                return new PlannedRoutes(List.of(), List.of(), unknown);
            }
            return ask(request, known, unknown);
        }
    }

    private PlannedRoutes ask(PlanRequest request, List<String> stopIds, List<String> unknown) {
        try {
            Answer answer = ros.post().uri("/v1/routes/optimise")
                    .body(new Question(request.start(), request.vehicles(), stopIds))
                    .retrieve()
                    .body(Answer.class);
            return new PlannedRoutes(answer.routes(), answer.notPlanned(), unknown);
        } catch (HttpClientErrorException.BadRequest refused) {
            throw new PlanRefusedException(refused.getResponseBodyAs(ProblemDetail.class).getDetail());
        }
    }

    /** A 404 without this list is another problem, for example a wrong address in our settings. */
    private List<String> unknownStops(HttpClientErrorException.NotFound notFound) {
        UnknownStops body = notFound.getResponseBodyAs(UnknownStops.class);
        if (body == null || body.unknownStops() == null) {
            throw notFound;
        }
        return body.unknownStops();
    }
}
