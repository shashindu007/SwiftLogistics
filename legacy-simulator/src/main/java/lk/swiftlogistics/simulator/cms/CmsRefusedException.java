package lk.swiftlogistics.simulator.cms;

import lk.swiftlogistics.simulator.cms.xml.ErrorCode;
import org.springframework.ws.soap.server.endpoint.annotation.FaultCode;
import org.springframework.ws.soap.server.endpoint.annotation.SoapFault;

/** The request is wrong and will never work. CLIENT tells the sender not to try again. */
@SoapFault(faultCode = FaultCode.CLIENT)
class CmsRefusedException extends RuntimeException {

    private final ErrorCode code;

    CmsRefusedException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    ErrorCode code() {
        return code;
    }
}
