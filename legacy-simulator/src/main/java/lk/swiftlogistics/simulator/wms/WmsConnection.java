package lk.swiftlogistics.simulator.wms;

import java.io.IOException;
import java.net.Socket;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;
import lk.swiftlogistics.simulator.control.FailureMode;
import lk.swiftlogistics.simulator.control.LegacySystem;
import lk.swiftlogistics.simulator.control.Switches;

/** Speaks the WMS protocol with one client: answers its questions and sends it the events. No rules here. */
class WmsConnection {

    private static final int SILENCE_LIMIT_MILLIS = 60_000;

    private final Socket socket;
    private final WmsPackages packages;
    private final Switches switches;
    private final WmsMessageReader reader;
    private final WmsMessageWriter writer;
    /** Events wait here for the network. So a slow client does not block the warehouse. */
    private final BlockingQueue<WmsEvent> waitingEvents = new LinkedBlockingQueue<>();

    WmsConnection(Socket socket, WmsPackages packages, Switches switches) throws IOException {
        this.socket = socket;
        this.packages = packages;
        this.switches = switches;
        this.reader = new WmsMessageReader(socket.getInputStream());
        this.writer = new WmsMessageWriter(socket.getOutputStream());
    }

    /** Works until the client closes the connection. */
    void serve() throws IOException {
        socket.setSoTimeout(SILENCE_LIMIT_MILLIS);
        WmsMessage hello = reader.read().orElseThrow(() -> new WmsProtocolException("There was no HELLO"));
        if (!hello.type().equals("HELLO")) {
            throw new WmsProtocolException("The first message must be HELLO, not " + hello.type());
        }
        long after = number(hello, "after");
        writer.write(answerTo(hello, "OK"));

        Consumer<WmsEvent> listener = waitingEvents::add;
        Thread eventSender = Thread.startVirtualThread(this::sendEvents);
        packages.subscribe(after, listener);
        try {
            answerQuestions();
        } finally {
            packages.unsubscribe(listener);
            eventSender.interrupt();
        }
    }

    private void answerQuestions() throws IOException {
        Optional<WmsMessage> question = reader.read();
        while (question.isPresent()) {
            handle(question.get());
            question = reader.read();
        }
    }

    /** The switches never touch a PING: a system that is slow or loses answers is still alive. */
    private void handle(WmsMessage question) throws IOException {
        boolean isPing = question.type().equals("PING");
        if (!isPing && switches.is(LegacySystem.WMS, FailureMode.SLOW)) {
            // In another thread, so that this one can still answer a PING.
            Thread.startVirtualThread(() -> answerSlowly(question));
            return;
        }
        WmsMessage answer = answer(question);
        if (!isPing && switches.is(LegacySystem.WMS, FailureMode.LOSE_ANSWER)) {
            throw new IOException("The switch says: the connection breaks before the answer");
        }
        writer.write(answer);
    }

    private void answerSlowly(WmsMessage question) {
        try {
            switches.waitLikeASlowSystem();
            writer.write(answer(question));
        } catch (IOException finished) {
            // The client did not wait and closed the connection.
        }
    }

    private WmsMessage answer(WmsMessage question) throws IOException {
        // Without an id we cannot answer. This is outside of the try, so the connection is closed.
        question.get("id");
        try {
            return switch (question.type()) {
                case "REGISTER" -> {
                    WmsPackage added = packages.register(question.get("key"), question.get("order"),
                            (int) number(question, "weightGrams"));
                    yield answerTo(question, "OK").with("package", added.number());
                }
                case "CANCEL" -> {
                    packages.cancel(question.get("package"));
                    yield answerTo(question, "OK");
                }
                case "QUERY" -> {
                    WmsPackage found = packages.find(question.get("order"));
                    yield answerTo(question, "OK").with("package", found.number()).with("status", found.status());
                }
                case "PING" -> answerTo(question, "PONG");
                default -> throw new WmsProtocolException("Unknown type " + question.type());
            };
        } catch (WmsRefusedException refused) {
            return answerTo(question, "REFUSED").with("code", refused.code()).with("reason", refused.getMessage());
        } catch (WmsProtocolException wrong) {
            return answerTo(question, "REFUSED").with("code", "INVALID_MESSAGE").with("reason", wrong.getMessage());
        }
    }

    private WmsMessage answerTo(WmsMessage question, String type) throws WmsProtocolException {
        return WmsMessage.of(type).with("id", question.get("id"));
    }

    private long number(WmsMessage message, String field) throws WmsProtocolException {
        try {
            return Long.parseLong(message.get(field));
        } catch (NumberFormatException e) {
            throw new WmsProtocolException(field + " is not a number: " + message.get(field));
        }
    }

    private void sendEvents() {
        try {
            while (true) {
                writer.write(waitingEvents.take().toMessage());
            }
        } catch (InterruptedException | IOException finished) {
            // The connection is closed. After a new connection, the client asks for the events it has missed.
        }
    }
}
