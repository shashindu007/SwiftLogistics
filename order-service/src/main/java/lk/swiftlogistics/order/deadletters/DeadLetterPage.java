package lk.swiftlogistics.order.deadletters;

import java.util.List;

/** One page of the open dead letters. The total counts the messages on all pages. */
record DeadLetterPage(List<DeadLetter> items, int page, int size, long total) {
}
