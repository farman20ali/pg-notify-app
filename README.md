# PostgreSQL NOTIFY Live Stream

Portfolio project that demonstrates real-time database events using PostgreSQL `LISTEN/NOTIFY`, Quarkus (reactive), and a small HTML dashboard.

## What It Shows

- **Reactive DB access** with `quarkus-reactive-pg-client` (non-blocking).
- **PostgreSQL triggers** that emit JSON payloads on insert/update.
- **Server-Sent Events (SSE)** stream for instant updates in the browser.
- **UI dashboard** for inserting users and live event logs.

## Architecture

1. **Database**
   - `users` table.
   - Trigger calls `pg_notify('user_events', payload)` on insert/update.

2. **Backend (Quarkus / Java)**
   - `PgNotificationService`: persistent LISTEN connection, publishes events to a hot stream.
   - `NotificationResource`: exposes SSE at `/notifications`.
   - `UserResource`: reactive REST endpoints to insert and list users.

3. **Frontend (HTML/JS)**
   - Connects to SSE, updates logs and users list.
   - Falls back to polling if SSE disconnects under heavy load.

## Quick Start

1. **Start PostgreSQL**

```bash
docker run --rm -e POSTGRES_PASSWORD='admin123/?' -p 5432:5432 --name pg postgres:15
```

2. **Initialize Schema**

```bash
psql -h localhost -U postgres -d postgres -f db/scripts/init.sql
```

3. **Run the App**

```bash
./mvnw quarkus:dev
```

4. **Open the UI**

http://localhost:8080

## Endpoints

- `GET /users` – list users.
- `POST /users` – insert user (JSON body: `name`, `email`).
- `GET /notifications` – SSE stream of `pg_notify` payloads.

## Troubleshooting

### Users not updating instantly

If inserts happen outside the UI (e.g., `psql`), the list updates via SSE. If the UI lags:

- Ensure the trigger channel matches `user_events` in both DB and backend.
- The UI now polls every 5s if SSE disconnects and also refreshes on insert.

### SSE disconnects on large bursts

- The SSE stream buffers a larger batch to survive bursts.
- UI falls back to polling when EventSource disconnects.
- For strict reliability, use the Outbox pattern and replay events from an `outbox` table.

## Suggested Portfolio Enhancements

- Add an **Outbox consumer** that guarantees delivery and supports retries.
- Add **metrics** (Micrometer) + a small chart in the UI.
- Add **Auth** (API key or JWT) for `/users` writes.
- Add **Docker Compose** for Postgres + app, one-command demo.
- Add **load test** script to demonstrate backpressure handling.
