package lk.swiftlogistics.integration.wms;

import lk.swiftlogistics.integration.saga.Sagas;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Handles each event of the WMS exactly once and remembers its number. */
@Component
class WmsEvents {

    private final JdbcClient jdbc;
    private final Sagas sagas;

    WmsEvents(JdbcClient jdbc, Sagas sagas) {
        this.jdbc = jdbc;
        this.sagas = sagas;
    }

    long lastSeq() {
        return jdbc.sql("SELECT last_seq FROM wms_cursor").query(Long.class).single();
    }

    /**
     * The new number and the result of the event are saved together, or not at all.
     * Two copies of this service get the same events. The UPDATE makes the second copy wait for the first one,
     * and then the number is not smaller any more, so the second copy does nothing.
     */
    @Transactional
    void handle(WmsEvent event) {
        boolean isNew = jdbc.sql("UPDATE wms_cursor SET last_seq = :seq WHERE last_seq < :seq")
                .param("seq", event.seq())
                .update() == 1;
        if (isNew) {
            sagas.packageChanged(event.orderNumber(), event.packageNumber(), event.status());
        }
    }
}
