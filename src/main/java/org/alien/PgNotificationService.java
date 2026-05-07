package org.alien;

import io.quarkus.runtime.StartupEvent;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import io.vertx.mutiny.core.Vertx;
import io.vertx.mutiny.pgclient.pubsub.PgSubscriber;
import io.vertx.pgclient.PgConnectOptions;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Subscribes to a PostgreSQL NOTIFY channel using the Vert.x reactive PG client.
 *
 * <p>How it works:
 * <ol>
 *   <li>A trigger on the {@code users} table calls {@code pg_notify('user_events', payload)}</li>
 *   <li>This service opens ONE persistent connection and issues {@code LISTEN user_events}</li>
 *   <li>Every notification is pushed into a {@link BroadcastProcessor} (hot Mutiny stream)</li>
 *   <li>SSE clients subscribe to that stream via {@link NotificationResource}</li>
 * </ol>
 */
@ApplicationScoped
public class PgNotificationService {

    static final String CHANNEL = "user_events";

    private static final Logger LOG = Logger.getLogger(PgNotificationService.class);

    @Inject
    Vertx vertx;

    @ConfigProperty(name = "db.host")   String host;
    @ConfigProperty(name = "db.port")   int    port;
    @ConfigProperty(name = "db.name")   String database;
    @ConfigProperty(name = "db.user")   String user;
    @ConfigProperty(name = "db.password") String password;

    /** Hot multicast stream — all connected SSE clients share this. */
    private final BroadcastProcessor<String> processor = BroadcastProcessor.create();

    void onStart(@Observes StartupEvent ev) {
        PgConnectOptions options = new PgConnectOptions()
                .setHost(host)
                .setPort(port)
                .setDatabase(database)
                .setUser(user)
                .setPassword(password);

        PgSubscriber subscriber = PgSubscriber.subscriber(vertx, options);

        // Reconnect automatically (3 s back-off) if the DB restarts
        subscriber.reconnectPolicy(retries -> 3_000L);

        subscriber.connect()
                .subscribe().with(
                        ok -> {
                            LOG.infof("PgSubscriber connected → LISTEN %s", CHANNEL);
                            // handler is called on the Vert.x event loop — non-blocking
                            subscriber.channel(CHANNEL).handler(payload -> {
                                LOG.infof("[NOTIFY] %s", payload);
                                processor.onNext(payload);
                            });
                        },
                        err -> LOG.errorf(err, "PgSubscriber failed to connect")
                );
    }

    /** Expose the notification stream to SSE / other consumers. */
    public Multi<String> stream() {
        return processor;
    }
}
