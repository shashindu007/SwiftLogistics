package lk.swiftlogistics.integration.wms;

/** The WMS tells us that a package changed. The seq always grows. */
record WmsEvent(long seq, String packageNumber, String orderNumber, String status) {

    static WmsEvent from(WmsMessage message) throws WmsProtocolException {
        try {
            return new WmsEvent(Long.parseLong(message.get("seq")), message.get("package"), message.get("order"),
                    message.get("status"));
        } catch (NumberFormatException e) {
            throw new WmsProtocolException("seq is not a number: " + message.get("seq"));
        }
    }
}
