package org.alien;

import io.smallrye.mutiny.Uni;
import io.vertx.mutiny.pgclient.PgPool;
import io.vertx.mutiny.sqlclient.Row;
import io.vertx.mutiny.sqlclient.Tuple;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * REST endpoints for the {@code users} table.
 *
 * <p>Uses the Quarkus reactive {@link PgPool} — every operation returns a
 * {@link Uni} and never blocks a thread.  When a row is inserted the DB
 * trigger fires {@code pg_notify('user_events', …)} which wakes up
 * {@link PgNotificationService} and is pushed to all SSE clients.
 */
@Path("/users")
@ApplicationScoped
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class UserResource {

    private static final Logger LOG = Logger.getLogger(UserResource.class);

    @Inject
    PgPool pool;

    // ── DTOs ────────────────────────────────────────────────────────────────

    public record CreateUserRequest(String name, String email) {}
    public record UpdateUserRequest(String name, String email) {}

    // ── POST /users ─────────────────────────────────────────────────────────

    @POST
    public Uni<Response> create(CreateUserRequest req) {
        if (req == null || req.name() == null || req.name().isBlank()) {
            return Uni.createFrom().item(
                    Response.status(Response.Status.BAD_REQUEST)
                            .entity(Map.of("error", "name is required"))
                            .build()
            );
        }

        return pool
                .preparedQuery(
                        "INSERT INTO users(name, email) VALUES($1, $2) RETURNING id, name, email")
                .execute(Tuple.of(req.name(), req.email()))
                .map(rows -> {
                    Row row = rows.iterator().next();
                    LOG.infof("Inserted user id=%d", row.getLong("id"));
                    return Response.ok(rowToMap(row)).build();
                })
                .onFailure().recoverWithItem(e -> {
                    LOG.error("Insert failed", e);
                    return Response.serverError()
                            .entity(Map.of("error", e.getMessage()))
                            .build();
                });
    }

    // ── GET /users ──────────────────────────────────────────────────────────

    @GET
    public Uni<Response> list() {
        return pool
                .query("SELECT id, name, email FROM users ORDER BY id DESC")
                .execute()
                .map(rows -> {
                    List<Map<String, Object>> list = new ArrayList<>();
                    for (Row row : rows) list.add(rowToMap(row));
                    return Response.ok(list).build();
                });
    }

    // ── GET /users/latest ─────────────────────────────────────────────────

    @GET
    @Path("/latest")
    public Uni<Response> latest() {
        return pool
                .query("SELECT id, name, email FROM users ORDER BY id DESC LIMIT 1")
                .execute()
                .map(rows -> {
                    if (!rows.iterator().hasNext()) {
                        return Response.status(Response.Status.NOT_FOUND)
                                .entity(Map.of("error", "no users"))
                                .build();
                    }
                    Row row = rows.iterator().next();
                    return Response.ok(rowToMap(row)).build();
                });
    }

    // ── POST /users/bulk?count=100&prefix=user ────────────────────────────

    @POST
    @Path("/bulk")
    public Uni<Response> bulkInsert(@QueryParam("count") Integer count, @QueryParam("prefix") String prefix) {
        int total = count == null ? 100 : Math.max(1, Math.min(count, 5000));
        String namePrefix = (prefix == null || prefix.isBlank()) ? "user" : prefix;
        return pool
                .preparedQuery(
                        "INSERT INTO users(name, email) " +
                        "SELECT $2 || '_' || g, $2 || g || '@example.com' " +
                        "FROM generate_series(1, $1) g")
                .execute(Tuple.of(total, namePrefix))
                .map(rows -> Response.ok(Map.of("inserted", rows.rowCount())).build())
                .onFailure().recoverWithItem(e -> Response.serverError()
                        .entity(Map.of("error", e.getMessage()))
                        .build());
    }

    // ── PUT /users/{id} ───────────────────────────────────────────────────

    @PUT
    @Path("/{id}")
    public Uni<Response> update(@PathParam("id") Long id, UpdateUserRequest req) {
        if (id == null) {
            return Uni.createFrom().item(
                    Response.status(Response.Status.BAD_REQUEST)
                            .entity(Map.of("error", "id is required"))
                            .build()
            );
        }

        String name = req != null && req.name() != null && !req.name().isBlank() ? req.name() : null;
        String email = req != null && req.email() != null && !req.email().isBlank() ? req.email() : null;

        if (name == null && email == null) {
            return Uni.createFrom().item(
                Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "name or email required"))
                    .build()
            );
        }

        return pool
            .preparedQuery(
                "UPDATE users " +
                "SET name = COALESCE($1, name), email = COALESCE($2, email) " +
                "WHERE id = $3 RETURNING id, name, email")
            .execute(Tuple.of(name, email, id))
                .map(rows -> {
                    if (!rows.iterator().hasNext()) {
                        return Response.status(Response.Status.NOT_FOUND)
                                .entity(Map.of("error", "user not found"))
                                .build();
                    }
                    Row row = rows.iterator().next();
                    return Response.ok(rowToMap(row)).build();
                })
                .onFailure().recoverWithItem(e -> Response.serverError()
                        .entity(Map.of("error", e.getMessage()))
                        .build());
    }

    // ── PUT /users/by-email?email=... ─────────────────────────────────────

    @PUT
    @Path("/by-email")
    public Uni<Response> updateByEmail(@QueryParam("email") String email, UpdateUserRequest req) {
        if (email == null || email.isBlank()) {
            return Uni.createFrom().item(
                    Response.status(Response.Status.BAD_REQUEST)
                            .entity(Map.of("error", "email is required"))
                            .build()
            );
        }

        String name = req != null && req.name() != null && !req.name().isBlank() ? req.name() : null;
        String newEmail = req != null && req.email() != null && !req.email().isBlank() ? req.email() : null;

        if (name == null && newEmail == null) {
            return Uni.createFrom().item(
                Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "name or email required"))
                    .build()
            );
        }

        return pool
            .preparedQuery(
                "UPDATE users " +
                "SET name = COALESCE($1, name), email = COALESCE($2, email) " +
                "WHERE email = $3 RETURNING id, name, email")
            .execute(Tuple.of(name, newEmail, email))
                .map(rows -> {
                    if (!rows.iterator().hasNext()) {
                        return Response.status(Response.Status.NOT_FOUND)
                                .entity(Map.of("error", "user not found"))
                                .build();
                    }
                    Row row = rows.iterator().next();
                    return Response.ok(rowToMap(row)).build();
                })
                .onFailure().recoverWithItem(e -> Response.serverError()
                        .entity(Map.of("error", e.getMessage()))
                        .build());
    }

    // ── DELETE /users/{id} ────────────────────────────────────────────────

    @DELETE
    @Path("/{id}")
    public Uni<Response> deleteById(@PathParam("id") Long id) {
        if (id == null) {
            return Uni.createFrom().item(
                    Response.status(Response.Status.BAD_REQUEST)
                            .entity(Map.of("error", "id is required"))
                            .build()
            );
        }

        return pool
                .preparedQuery("DELETE FROM users WHERE id = $1 RETURNING id, name, email")
                .execute(Tuple.of(id))
                .map(rows -> {
                    if (!rows.iterator().hasNext()) {
                        return Response.status(Response.Status.NOT_FOUND)
                                .entity(Map.of("error", "user not found"))
                                .build();
                    }
                    Row row = rows.iterator().next();
                    return Response.ok(rowToMap(row)).build();
                })
                .onFailure().recoverWithItem(e -> Response.serverError()
                        .entity(Map.of("error", e.getMessage()))
                        .build());
    }

    // ── DELETE /users/by-email?email=... ──────────────────────────────────

    @DELETE
    @Path("/by-email")
    public Uni<Response> deleteByEmail(@QueryParam("email") String email) {
        if (email == null || email.isBlank()) {
            return Uni.createFrom().item(
                    Response.status(Response.Status.BAD_REQUEST)
                            .entity(Map.of("error", "email is required"))
                            .build()
            );
        }

        return pool
                .preparedQuery("DELETE FROM users WHERE email = $1 RETURNING id, name, email")
                .execute(Tuple.of(email))
                .map(rows -> {
                    if (!rows.iterator().hasNext()) {
                        return Response.status(Response.Status.NOT_FOUND)
                                .entity(Map.of("error", "user not found"))
                                .build();
                    }
                    Row row = rows.iterator().next();
                    return Response.ok(rowToMap(row)).build();
                })
                .onFailure().recoverWithItem(e -> Response.serverError()
                        .entity(Map.of("error", e.getMessage()))
                        .build());
    }

    // ── DELETE /users (all) ───────────────────────────────────────────────

    @DELETE
    public Uni<Response> deleteAll() {
        return pool
                .preparedQuery("DELETE FROM users")
                .execute()
                .map(rows -> Response.ok(Map.of("deleted", rows.rowCount())).build())
                .onFailure().recoverWithItem(e -> Response.serverError()
                        .entity(Map.of("error", e.getMessage()))
                        .build());
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private static Map<String, Object> rowToMap(Row row) {
        return Map.of(
                "id",    row.getLong("id"),
                "name",  row.getString("name"),
                "email", row.getString("email") != null ? row.getString("email") : ""
        );
    }
}
