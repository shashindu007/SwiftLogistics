package lk.swiftlogistics.integration.comparison;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Gatherers;
import lk.swiftlogistics.integration.comparison.ComparisonResult.Difference;
import lk.swiftlogistics.integration.saga.SagaStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Asks the other systems about each order and compares the answers with our sagas.
 * It only shows the differences. An automatic repair could cancel good orders when this class has a mistake.
 */
@Service
class Comparison {

    private static final Logger log = LoggerFactory.getLogger(Comparison.class);
    /** The other systems must still have time for new orders. */
    private static final int QUESTIONS_AT_THE_SAME_TIME = 10;

    private final ComparisonRepository expectations;
    private final Map<String, SagaStep> systems;

    Comparison(ComparisonRepository expectations, List<SagaStep> steps) {
        this.expectations = expectations;
        this.systems = steps.stream().collect(Collectors.toMap(SagaStep::name, Function.identity()));
    }

    ComparisonResult compare(OffsetDateTime since) {
        List<Expectation> all = expectations.findSince(since, systems.keySet());
        Set<String> silentSystems = ConcurrentHashMap.newKeySet();
        List<Difference> differences = all.stream()
                .filter(Expectation::isFinished)
                .gather(Gatherers.mapConcurrent(QUESTIONS_AT_THE_SAME_TIME, each -> check(each, silentSystems)))
                .flatMap(Optional::stream)
                .toList();
        if (!differences.isEmpty()) {
            log.error("The comparison found {} differences", differences.size());
        }
        return ComparisonResult.of(count(all, Expectation::isConfirmed), count(all, Expectation::isRejected),
                count(all, each -> !each.isFinished()), differences, silentSystems);
    }

    /** After the first question without an answer, we do not ask this system again. It could take hours. */
    private Optional<Difference> check(Expectation expected, Set<String> silentSystems) {
        String system = expected.system();
        if (silentSystems.contains(system)) {
            return Optional.empty();
        }
        Optional<String> active;
        try {
            active = systems.get(system).find(expected.orderNumber());
        } catch (RuntimeException problem) {
            silentSystems.add(system);
            log.warn("The comparison could not ask the {}: {}", system, problem.getMessage());
            return Optional.empty();
        }
        return expected.problemWith(active).map(problem -> new Difference(expected.orderNumber(), system, problem));
    }

    /** Each order has one row for each system, but it is only one order. */
    private long count(List<Expectation> all, Predicate<Expectation> kind) {
        return all.stream().filter(kind).map(Expectation::orderNumber).distinct().count();
    }
}
