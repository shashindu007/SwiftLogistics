package lk.swiftlogistics.simulator.wms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class WmsMessageTest {

    /** The examples are part of the contract. The tests of the other side use the same file. */
    record Example(String name, String type, Map<String, String> fields, String text, String bytes) {

        WmsMessage message() {
            return new WmsMessage(type, fields);
        }

        byte[] rawBytes() {
            return HexFormat.of().parseHex(bytes);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static List<Example> examples() {
        return List.of(new JsonMapper().readValue(Path.of("../contracts/wms/examples.json"), Example[].class));
    }

    @ParameterizedTest
    @MethodSource("examples")
    void everyExampleOfTheContractIsReadAndWritten(Example example) throws IOException {
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        new WmsMessageWriter(written).write(example.message());

        assertThat(example.message().toText()).isEqualTo(example.text());
        assertThat(written.toByteArray()).isEqualTo(example.rawBytes());
        assertThat(readAll(new ByteArrayInputStream(example.rawBytes()))).containsExactly(example.message());
    }

    // ---- TCP splits and joins

    @Test
    void messagesThatArriveByteByByteAreReadCorrectly() throws IOException {
        byte[] bytes = allExamplesTogether();

        assertThat(readAll(new SlowStream(bytes))).isEqualTo(examples().stream().map(Example::message).toList());
    }

    @Test
    void messagesThatArriveTogetherAreReadCorrectly() throws IOException {
        byte[] bytes = allExamplesTogether();

        assertThat(readAll(new ByteArrayInputStream(bytes)))
                .isEqualTo(examples().stream().map(Example::message).toList());
    }

    @Test
    void aConnectionThatBreaksInsideAMessageIsAnError() {
        byte[] bytes = examples().getFirst().rawBytes();

        for (int length = 1; length < bytes.length; length++) {
            InputStream half = new ByteArrayInputStream(Arrays.copyOf(bytes, length));
            assertThatThrownBy(() -> readAll(half)).isInstanceOf(EOFException.class);
        }
    }

    // ---- wrong messages

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 65_537, Integer.MAX_VALUE})
    void aWrongLengthIsRefused(int length) {
        InputStream in = new ByteArrayInputStream(ByteBuffer.allocate(4).putInt(length).array());

        assertThatThrownBy(() -> readAll(in)).isInstanceOf(WmsProtocolException.class);
    }

    @Test
    void theLongestMessageWorksAndOneByteMoreDoesNot() throws IOException {
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        WmsMessageWriter writer = new WmsMessageWriter(written);
        WmsMessage longest = WmsMessage.of("ERROR").with("reason", "x".repeat(65_536 - "ERROR|reason=".length()));

        writer.write(longest);

        assertThat(readAll(new ByteArrayInputStream(written.toByteArray()))).containsExactly(longest);
        assertThatThrownBy(() -> writer.write(WmsMessage.of("ERROR").with("reason", "x".repeat(65_536))))
                .isInstanceOf(WmsProtocolException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OK|", "OK|id", "OK|=1"})
    void aPartThatIsNotAFieldIsRefused(String text) {
        assertThatThrownBy(() -> WmsMessage.parse(text)).isInstanceOf(WmsProtocolException.class);
    }

    @Test
    void aMissingFieldIsNamed() {
        assertThatThrownBy(() -> WmsMessage.of("REGISTER").with("id", 1).get("order"))
                .isInstanceOf(WmsProtocolException.class).hasMessage("REGISTER has no field order");
    }

    // ---- helpers

    /** Gives only one byte for each read, like a very slow network. */
    private static class SlowStream extends ByteArrayInputStream {

        SlowStream(byte[] bytes) {
            super(bytes);
        }

        @Override
        public synchronized int read(byte[] target, int offset, int length) {
            return super.read(target, offset, Math.min(length, 1));
        }

        @Override
        public synchronized int available() {
            return 0;
        }
    }

    private byte[] allExamplesTogether() throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (Example example : examples()) {
            all.write(example.rawBytes());
        }
        return all.toByteArray();
    }

    private List<WmsMessage> readAll(InputStream in) throws IOException {
        WmsMessageReader reader = new WmsMessageReader(in);
        List<WmsMessage> messages = new ArrayList<>();
        Optional<WmsMessage> message = reader.read();
        while (message.isPresent()) {
            messages.add(message.get());
            message = reader.read();
        }
        return messages;
    }
}
