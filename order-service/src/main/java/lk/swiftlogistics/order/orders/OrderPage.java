package lk.swiftlogistics.order.orders;

import java.util.List;

/** One page of the order list. The total counts the orders on all pages. */
record OrderPage(List<Order> items, int page, int size, long total) {
}
