package org.alien;

import io.smallrye.mutiny.Multi;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.RestStreamElementType;

/**
 * Exposes the PostgreSQL NOTIFY stream as Server-Sent Events (SSE) to web clients.
 */
@Path("/notifications")
@ApplicationScoped
public class NotificationResource {

    @Inject
    PgNotificationService notificationService;

    @GET
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<String> stream() {
        // SSE clients connect here and receive the multicast stream from PgNotificationService.
        // We add a buffer so that if a sudden burst of 100s of records comes in,
        // the server doesn't drop the connection due to backpressure.
        return notificationService.stream()
            .onOverflow().buffer(5000);
    }
}
