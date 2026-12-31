package lk.swiftlogistics.simulator.cms;

/** One order in the CMS. */
record CmsOrder(String reference, Content content, boolean cancelled) {

    /** What the client ordered. Two requests with equal content are the same order. */
    record Content(
            String orderNumber,
            String clientId,
            String product,
            int quantity,
            int weightGrams,
            String recipientName,
            String address) {
    }

    CmsOrder cancel() {
        return new CmsOrder(reference, content, true);
    }
}
