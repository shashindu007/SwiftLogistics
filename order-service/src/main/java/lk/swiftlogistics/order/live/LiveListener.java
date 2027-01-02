package lk.swiftlogistics.order.live;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Gives each live message to the browsers that are connected to this copy of the service. */
@Component
class LiveListener {

    private final LiveConnections connections;
    private final JsonMapper json;

    LiveListener(LiveConnections connections, JsonMapper json) {
        this.connections = connections;
        this.json = json;
    }

    /** NONE: RabbitMQ does not wait for our "ok" and never sends a message again. For a hint, this is enough. */
    @RabbitListener(queues = "#{liveMessages.name}", ackMode = "NONE")
    void receive(Message message) {
        connections.send(json.readValue(message.getBody(), LiveMessage.class));
    }
}
