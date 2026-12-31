package lk.swiftlogistics.simulator.cms;

import jakarta.xml.bind.JAXB;
import lk.swiftlogistics.simulator.cms.xml.CmsError;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.server.endpoint.SoapFaultAnnotationExceptionResolver;

/** Puts a CmsError with a code into the SOAP fault, so a program can read the reason and not only a person. */
@Component
class CmsFaults extends SoapFaultAnnotationExceptionResolver {

    CmsFaults() {
        // Spring has its own class for faults. Ours must be asked first.
        setOrder(Ordered.HIGHEST_PRECEDENCE);
    }

    @Override
    protected void customizeFault(Object endpoint, Exception exception, SoapFault fault) {
        if (exception instanceof CmsRefusedException refused) {
            CmsError error = new CmsError();
            error.setCode(refused.code());
            error.setMessage(refused.getMessage());
            JAXB.marshal(error, fault.addFaultDetail().getResult());
        }
    }
}
