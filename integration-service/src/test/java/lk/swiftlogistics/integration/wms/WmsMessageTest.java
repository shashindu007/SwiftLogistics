package lk.swiftlogistics.integration.wms;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

class WmsMessageTest {

    /** The examples are part of the contract. The tests of the simulator use the same file. */
    record Example(String name, String type, Map<String, String> fields, String bytes) {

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
        WmsMessage message = new WmsMessage(example.type(), example.fields());
        byte[] bytes = HexFormat.of().parseHex(example.bytes());

        ByteArrayOutputStream written = new ByteArrayOutputStream();
        new WmsMessageWriter(written).write(message);

        assertThat(written.toByteArray()).isEqualTo(bytes);
        assertThat(new WmsMessageReader(new ByteArrayInputStream(bytes)).read()).contains(message);
    }
}
