package lk.swiftlogistics.order.live;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/stream")
class StreamController {

    private final LiveConnections connections;

    StreamController(LiveConnections connections) {
        this.connections = connections;
    }

    /** The answer stays open until the login ends, so nobody gets messages with an old login. */
    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter open(@AuthenticationPrincipal Jwt session, HttpServletRequest http) {
        return connections.open(
                UUID.fromString(session.getSubject()), http.isUserInRole("OPERATOR"), session.getExpiresAt());
    }
}
