package lk.swiftlogistics.integration.wms;

import java.util.LinkedHashMap;
import java.util.Map;

/** One message of the WMS protocol, for example REGISTER|id=7f3a|order=ORD-1042. See contracts/wms/protocol.md. */
record WmsMessage(String type, Map<String, String> fields) {

    static WmsMessage of(String type) {
        return new WmsMessage(type, Map.of());
    }

    /** Returns a new message with one more field. */
    WmsMessage with(String name, Object value) {
        Map<String, String> more = new LinkedHashMap<>(fields);
        more.put(name, value.toString());
        return new WmsMessage(type, more);
    }

    String get(String name) throws WmsProtocolException {
        String value = fields.get(name);
        if (value == null) {
            throw new WmsProtocolException(type + " has no field " + name);
        }
        return value;
    }

    String toText() {
        StringBuilder text = new StringBuilder(type);
        fields.forEach((name, value) -> text.append('|').append(name).append('=').append(encode(value)));
        return text.toString();
    }

    static WmsMessage parse(String text) throws WmsProtocolException {
        String[] parts = text.split("\\|", -1);
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 1; i < parts.length; i++) {
            int equalSign = parts[i].indexOf('=');
            if (equalSign < 1) {
                throw new WmsProtocolException("This is not a field: " + parts[i]);
            }
            fields.put(parts[i].substring(0, equalSign), decode(parts[i].substring(equalSign + 1)));
        }
        return new WmsMessage(parts[0], fields);
    }

    /** The percent sign must be first here and last in decode. Otherwise a real "%7C" in a value becomes "|". */
    private static String encode(String value) {
        return value.replace("%", "%25").replace("|", "%7C").replace("=", "%3D")
                .replace("\n", "%0A").replace("\r", "%0D");
    }

    private static String decode(String value) {
        return value.replace("%7C", "|").replace("%3D", "=").replace("%0A", "\n").replace("%0D", "\r")
                .replace("%25", "%");
    }
}
