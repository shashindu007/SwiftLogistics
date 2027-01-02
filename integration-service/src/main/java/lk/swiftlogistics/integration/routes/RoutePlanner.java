package lk.swiftlogistics.integration.routes;

/** A system that can plan routes. Any exception other than {@link PlanRefusedException} means: try again later. */
public interface RoutePlanner {

    PlannedRoutes plan(PlanRequest request);
}
