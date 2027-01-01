package lk.swiftlogistics.integration.comparison;

import java.util.Collection;
import java.util.List;

/** The numbers are orders. This answer has no names and no addresses, because its port has no login. */
record ComparisonResult(
        Verdict verdict,
        long confirmed,
        long rejected,
        long notFinished,
        List<Difference> differences,
        Collection<String> couldNotAsk) {

    enum Verdict {
        /** Every order is finished, and every system says the same as we do. */
        NO_DIFFERENCES,
        DIFFERENCES,
        /** We found nothing wrong, but we could not check everything. This must never look like "all fine". */
        UNKNOWN
    }

    record Difference(String orderNumber, String system, String problem) {
    }

    static ComparisonResult of(long confirmed, long rejected, long notFinished, List<Difference> differences,
                               Collection<String> couldNotAsk) {
        Verdict verdict = Verdict.NO_DIFFERENCES;
        if (!differences.isEmpty()) {
            verdict = Verdict.DIFFERENCES;
        } else if (notFinished > 0 || !couldNotAsk.isEmpty()) {
            verdict = Verdict.UNKNOWN;
        }
        return new ComparisonResult(verdict, confirmed, rejected, notFinished, differences, couldNotAsk);
    }
}
