package lk.swiftlogistics.integration.routes;

/** The ROS says no to this plan. The same request would get the same answer again. */
public class PlanRefusedException extends RuntimeException {

    public PlanRefusedException(String reason) {
        super(reason);
    }
}
