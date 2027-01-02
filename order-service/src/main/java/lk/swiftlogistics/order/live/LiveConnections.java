package lk.swiftlogistics.order.live;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** All browser pages that are connected to this copy of the service. */
@Component
class LiveConnections {

    /** A browser without HTTP/2 opens only 6 connections to one server. So one stays free for the normal requests. */
    private static final int MAX_FOR_ONE_USER = 5;

    private final Set<LiveConnection> connections = ConcurrentHashMap.newKeySet();
    private boolean stopping;

    /** Synchronized, so two requests at the same moment cannot both become the last allowed connection. */
    synchronized SseEmitter open(UUID userId, boolean isOperator, Instant loginEnd) {
        if (stopping) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Please try again later");
        }
        List<LiveConnection> sameUser = connections.stream().filter(each -> each.belongsTo(userId)).toList();
        // A page that was loaded again left an old connection here. This check finds it soon.
        sameUser.forEach(LiveConnection::checkBrowser);
        if (sameUser.size() >= MAX_FOR_ONE_USER) {
            // Not closing the oldest one: it would connect again and push out the next one, without an end.
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "You have too many open pages");
        }
        LiveConnection connection = new LiveConnection(userId, isOperator, loginEnd, connections::remove);
        connections.add(connection);
        return connection.start();
    }

    void send(LiveMessage message) {
        connections.forEach(connection -> connection.send(message));
    }

    /** Without this, the service waits up to 30 seconds for the open connections when it stops. */
    @EventListener(ContextClosedEvent.class)
    synchronized void closeAll() {
        stopping = true;
        connections.forEach(LiveConnection::close);
    }
}
