package lk.swiftlogistics.simulator.control;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/** Breaks the CMS and the ROS in front of their own code. The WMS has its own protocol, so WmsServer breaks it. */
@Component
class HttpFailures extends OncePerRequestFilter {

    private final Switches switches;

    HttpFailures(Switches switches) {
        this.switches = switches;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isFor("/cms", request) && !isFor("/ros", request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain next)
            throws ServletException, IOException {
        LegacySystem system = isFor("/cms", request) ? LegacySystem.CMS : LegacySystem.ROS;
        if (switches.is(system, FailureMode.DOWN)) {
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        } else if (switches.is(system, FailureMode.LOSE_ANSWER)) {
            // The real answer is written into the wrapper, and nobody ever reads it from there.
            next.doFilter(request, new ContentCachingResponseWrapper(response));
            response.reset();
            response.setStatus(HttpStatus.GATEWAY_TIMEOUT.value());
        } else {
            if (switches.is(system, FailureMode.SLOW)) {
                switches.waitLikeASlowSystem();
            }
            next.doFilter(request, response);
        }
    }

    private boolean isFor(String path, HttpServletRequest request) {
        return request.getRequestURI().equals(path) || request.getRequestURI().startsWith(path + "/");
    }
}
