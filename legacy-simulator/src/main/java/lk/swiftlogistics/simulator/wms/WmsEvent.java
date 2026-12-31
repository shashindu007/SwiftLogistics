package lk.swiftlogistics.simulator.wms;

/** Tells the clients that a package changed. The seq always grows, so a client knows which events it has missed. */
record WmsEvent(long seq, WmsPackage changed) {

    WmsMessage toMessage() {
        return WmsMessage.of("EVENT")
                .with("seq", seq)
                .with("package", changed.number())
                .with("order", changed.order())
                .with("status", changed.status());
    }
}
