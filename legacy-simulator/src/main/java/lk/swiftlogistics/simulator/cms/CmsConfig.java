package lk.swiftlogistics.simulator.cms;

import java.util.List;
import lk.swiftlogistics.simulator.cms.xml.ErrorCode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.WsConfigurer;
import org.springframework.ws.context.MessageContext;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.soap.server.endpoint.interceptor.PayloadValidatingInterceptor;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;
import org.xml.sax.SAXParseException;

/** Connects the contract cms.xsd with the service. */
@Configuration
class CmsConfig implements WsConfigurer {

    private static final ClassPathResource CONTRACT = new ClassPathResource("contracts/cms/cms.xsd");

    @Bean
    XsdSchema cmsSchema() {
        return new SimpleXsdSchema(CONTRACT);
    }

    /** The name of this method is the name of the file: http://localhost:8082/cms/cms.wsdl */
    @Bean
    DefaultWsdl11Definition cms(XsdSchema cmsSchema) {
        DefaultWsdl11Definition wsdl = new DefaultWsdl11Definition();
        wsdl.setSchema(cmsSchema);
        wsdl.setTargetNamespace(CmsEndpoint.NAMESPACE);
        wsdl.setPortTypeName("Cms");
        wsdl.setLocationUri("/cms");
        return wsdl;
    }

    /** Checks every request and every answer against the contract. */
    @Bean
    PayloadValidatingInterceptor contractCheck() {
        PayloadValidatingInterceptor contractCheck = new ContractCheck();
        contractCheck.setSchema(CONTRACT);
        contractCheck.setValidateRequest(true);
        contractCheck.setValidateResponse(true);
        return contractCheck;
    }

    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        interceptors.add(contractCheck());
    }

    /** A request that breaks the contract gets the same kind of error as every other refused request. */
    private static class ContractCheck extends PayloadValidatingInterceptor {

        @Override
        protected boolean handleRequestValidationErrors(MessageContext messageContext, SAXParseException[] errors) {
            throw new CmsRefusedException(ErrorCode.INVALID_REQUEST, errors[0].getMessage());
        }
    }
}
