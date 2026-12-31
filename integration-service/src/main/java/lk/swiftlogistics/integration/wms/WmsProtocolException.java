package lk.swiftlogistics.integration.wms;

import java.io.IOException;

/** The other side sent something that is not in the protocol. */
class WmsProtocolException extends IOException {

    WmsProtocolException(String message) {
        super(message);
    }
}
