package lk.swiftlogistics.simulator.ros;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The ROS is a cloud service of another company. It answers only requests with our API key. */
@Component
class RosApiKeyCheck implements HandlerInterceptor, WebMvcConfigurer {

    private final byte[] apiKey;

    RosApiKeyCheck(@Value("${ros.api-key}") String apiKey) {
        this.apiKey = apiKey.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/ros/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String sent = request.getHeader("X-Api-Key");
        // isEqual always needs the same time. A normal comparison is faster when the first letter is wrong.
        if (sent == null || !MessageDigest.isEqual(apiKey, sent.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "The API key is missing or wrong");
        }
        return true;
    }
}
