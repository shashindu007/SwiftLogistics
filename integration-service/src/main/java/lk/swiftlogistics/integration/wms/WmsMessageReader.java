package lk.swiftlogistics.integration.wms;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Finds the messages in a stream of bytes. TCP can split a message into pieces or join two messages. */
class WmsMessageReader {

    static final int MAX_LENGTH = 65_536;

    private final DataInputStream in;

    WmsMessageReader(InputStream in) {
        this.in = new DataInputStream(new BufferedInputStream(in));
    }

    /** Waits for the next message. Returns nothing when the other side closed the connection between two messages. */
    Optional<WmsMessage> read() throws IOException {
        int firstByte = in.read();
        if (firstByte == -1) {
            return Optional.empty();
        }
        byte[] text = new byte[readLength(firstByte)];
        // readFully waits until all bytes are here. A normal read can return only the first piece.
        in.readFully(text);
        return Optional.of(WmsMessage.parse(new String(text, StandardCharsets.UTF_8)));
    }

    /** Without the limit, a wrong length could ask for 2 GB of memory. */
    private int readLength(int firstByte) throws IOException {
        int length = firstByte << 24 | in.readUnsignedByte() << 16 | in.readUnsignedByte() << 8 | in.readUnsignedByte();
        if (length < 1 || length > MAX_LENGTH) {
            throw new WmsProtocolException("A message cannot have " + length + " bytes");
        }
        return length;
    }
}
