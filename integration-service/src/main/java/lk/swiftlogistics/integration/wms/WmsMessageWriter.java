package lk.swiftlogistics.integration.wms;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Writes messages to a stream of bytes. */
class WmsMessageWriter {

    private final OutputStream out;

    WmsMessageWriter(OutputStream out) {
        this.out = out;
    }

    /** Synchronized, because an answer and an event can be sent at the same moment. Their bytes must not mix. */
    synchronized void write(WmsMessage message) throws IOException {
        byte[] text = message.toText().getBytes(StandardCharsets.UTF_8);
        if (text.length > WmsMessageReader.MAX_LENGTH) {
            throw new WmsProtocolException("A message cannot have " + text.length + " bytes");
        }
        out.write(ByteBuffer.allocate(4 + text.length).putInt(text.length).put(text).array());
        out.flush();
    }
}
