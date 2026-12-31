package lk.swiftlogistics.simulator.ros;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Plans routes in two parts:
 * 1. The vehicles take turns. Each one takes the nearest stop that still fits.
 * 2. Each route is made shorter by removing crossings (2-opt).
 * The result is good, but not always the best. The best route needs far too much time with many stops.
 */
@Component
class RoutePlanner {

    RoutePlan plan(Position start, List<Vehicle> vehicles, List<Stop> stops) {
        List<Stop> open = new ArrayList<>(stops);
        List<Tour> tours = vehicles.stream().map(vehicle -> new Tour(start, vehicle)).toList();

        boolean someoneTookAStop = true;
        while (someoneTookAStop) {
            someoneTookAStop = false;
            for (Tour tour : tours) {
                Optional<Stop> nearest = tour.nearestThatFits(open);
                if (nearest.isPresent()) {
                    tour.add(nearest.get());
                    open.remove(nearest.get());
                    someoneTookAStop = true;
                }
            }
        }

        tours.forEach(Tour::removeCrossings);
        return new RoutePlan(
                tours.stream().filter(tour -> !tour.stops.isEmpty()).map(Tour::toRoute).toList(),
                open.stream().map(Stop::stopId).toList());
    }

    /** The route of one vehicle while we plan it. It begins at the start and ends at the last stop. */
    static class Tour {

        private final Position start;
        private final Vehicle vehicle;
        final List<Stop> stops = new ArrayList<>();
        private long weight;

        Tour(Position start, Vehicle vehicle) {
            this.start = start;
            this.vehicle = vehicle;
        }

        void add(Stop stop) {
            stops.add(stop);
            weight += stop.content().weightGrams();
        }

        Optional<Stop> nearestThatFits(List<Stop> open) {
            Position last = position(stops.size() - 1);
            return open.stream()
                    .filter(stop -> weight + stop.content().weightGrams() <= vehicle.maxWeightGrams())
                    .min(Comparator.comparingDouble(stop -> last.distanceTo(stop.content().position())));
        }

        /**
         * 2-opt: when two lines of the route cross, driving the part between them backwards is shorter.
         * Tries every part again and again, until nothing gets shorter.
         */
        void removeCrossings() {
            boolean gotShorter = true;
            while (gotShorter) {
                gotShorter = false;
                for (int from = 0; from < stops.size() - 1; from++) {
                    for (int to = from + 1; to < stops.size(); to++) {
                        if (savedByTurning(from, to) > 0.001) {
                            Collections.reverse(stops.subList(from, to + 1));
                            gotShorter = true;
                        }
                    }
                }
            }
        }

        /** Only the line before the part and the line after it change. The last stop has no line after it. */
        private double savedByTurning(int from, int to) {
            double before = position(from - 1).distanceTo(position(from));
            double after = position(from - 1).distanceTo(position(to));
            if (to + 1 < stops.size()) {
                before += position(to).distanceTo(position(to + 1));
                after += position(from).distanceTo(position(to + 1));
            }
            return before - after;
        }

        double distance() {
            double sum = 0;
            for (int i = 0; i < stops.size(); i++) {
                sum += position(i - 1).distanceTo(position(i));
            }
            return sum;
        }

        /** The position before the first stop is the start. */
        private Position position(int index) {
            return index < 0 ? start : stops.get(index).content().position();
        }

        private RoutePlan.Route toRoute() {
            return new RoutePlan.Route(vehicle.id(), stops.stream().map(Stop::stopId).toList(), weight,
                    Math.round(distance()));
        }
    }
}
