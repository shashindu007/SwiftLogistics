package lk.swiftlogistics.order.limits;

import java.util.concurrent.TimeUnit;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Counts requests and stops somebody who sends too many. The counters are in the database, so all copies of this
 * service count together.
 */
@Component
@EnableConfigurationProperties(LimitSettings.class)
public class RequestLimits {

    private record Counter(int requests, long secondsLeft) {
    }

    private final JdbcClient jdbc;
    private final LimitSettings settings;

    RequestLimits(JdbcClient jdbc, LimitSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /**
     * Counts one request. Call it before the real work and outside of its transaction. Otherwise the rollback of a
     * failed request would also remove the count.
     *
     * @param key who sends the request, for example the id of a client
     */
    public void check(Limit limit, String key) {
        LimitSettings.Rule rule = settings.of(limit);
        Counter counter = count(limit + " " + key, rule.period().toSeconds());
        if (counter.requests() > rule.requests()) {
            throw new TooManyRequestsException(counter.secondsLeft());
        }
    }

    /**
     * One statement adds 1 and returns the new number. So two requests at the same moment never get the same number.
     * date_bin finds the start of the period: with 15 minutes, 10:22 belongs to 10:15.
     */
    private Counter count(String key, long periodSeconds) {
        return jdbc.sql("""
                        INSERT INTO request_limit (key_hash, period_start)
                        VALUES (encode(sha256(convert_to(:key, 'UTF8')), 'hex'),
                                date_bin(make_interval(secs => :period), now(), timestamptz '2000-01-01 00:00Z'))
                        ON CONFLICT (key_hash, period_start) DO UPDATE SET requests = request_limit.requests + 1
                        RETURNING requests,
                            ceil(extract(epoch FROM period_start - now()) + :period)::bigint AS seconds_left
                        """)
                .param("key", key)
                .param("period", periodSeconds)
                .query(Counter.class).single();
    }

    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteOldCounters() {
        jdbc.sql("DELETE FROM request_limit WHERE period_start < now() - interval '1 day'").update();
    }
}
