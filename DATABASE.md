# Database: Store Ops Agent

Status: Complete

## Engine and hosting

PostgreSQL 17 with the pgvector extension, image `pgvector/pgvector:pg17`, running in Docker Compose (service `postgres`, volume `pgdata`). One database, `agent`, holds app data, session memory and vectors.

## ORM / query layer

Spring `JdbcClient` with plain SQL for app tables; rows map straight to records (no entities, no JPA). It already comes with the Flyway starter, so there is no ORM dependency. Spring AI owns its own tables (session memory and `vector_store`) and accesses them through its JDBC repositories.

## Entities with key fields

| Entity / table | Key fields |
| --- | --- |
| `users` | `id` bigint PK, `username` unique, `password_hash` (bcrypt), `role` (`EMPLOYEE`, `MANAGER`), `display_name`, `created_at`, `updated_at` |
| `orders` | `id` bigint PK, `order_number` unique (e.g. `ORD-1042`), `customer_name`, `carrier`, `tracking_number`, `status` (`CREATED`, `SHIPPED`, `IN_TRANSIT`, `DELIVERED`, `CANCELLED`), `total_cents` int, `expected_delivery_date` date, `delivered_at` timestamptz null, `created_at`, `updated_at` |
| `refunds` | `id` bigint PK, `order_id` FK, `amount_cents` int, `reason` text, `status` (`PENDING`, `APPROVED`, `DENIED`), `requested_by` FK users, `decided_by` FK users null, `decision_note` text null, `created_at`, `updated_at`, `decided_at` null |
| `refund_events` | `id` bigint PK, `refund_id` FK, `event_type` (`REQUESTED`, `APPROVED`, `DENIED`), `actor_id` FK users, `note` text null, `created_at` |
| Spring AI session tables | Created by `spring-ai-session-jdbc`; session id = `<username>:<conversationId>` |
| `vector_store` | Created by Spring AI pgvector: `id`, `content`, `metadata` jsonb (source file, section), `embedding` vector(768) |

A late order is one where `status` is not `DELIVERED` or `CANCELLED` and `expected_delivery_date < current_date`. It is computed in the query, not stored.

Refund flow in data terms: the tool `requestRefund` only checks the refund and keeps a proposal in memory (nothing is written). The employee confirms it with `POST /api/v1/refunds/confirm`, which inserts a `PENDING` refund and a `REQUESTED` event. A manager approves or denies it from the approvals screen through a plain REST call, which updates the refund and adds an event. No money moves.

## Relationships

```mermaid
erDiagram
    USERS ||--o{ REFUNDS : requests
    USERS ||--o{ REFUNDS : decides
    ORDERS ||--o{ REFUNDS : has
    REFUNDS ||--o{ REFUND_EVENTS : logs
    USERS ||--o{ REFUND_EVENTS : acts
```

## Indexes and constraints

- `users.username` unique.
- `orders.order_number` unique.
- `orders (status, expected_delivery_date)` index for the late-orders query.
- `refunds (status, created_at desc)` index for the pending-approvals list.
- `refunds.order_id`, `refund_events.refund_id` FK indexes.
- Check constraints: `amount_cents > 0`; the order total minus already approved refunds caps each new refund, enforced in the service (cross-table), plus a partial unique index so one order has at most one `PENDING` refund: `unique (order_id) where status = 'PENDING'`.
- `decided_by` and `decided_at` set exactly when status is `APPROVED` or `DENIED`, and `decided_by <> requested_by` (check constraints).
- pgvector index: HNSW with cosine distance (Spring AI default).

## Migrations strategy

- Flyway, SQL files in `backend/src/main/resources/db/migration`, named `V1__create_users.sql`, `V2__create_orders.sql`, and so on. Never edit an applied migration; add a new one.
- Spring AI tables: `spring.ai.session.repository.jdbc.initialize-schema=always` and `spring.ai.vectorstore.pgvector.initialize-schema=true` in `dev` and `demo` profiles only.
- Only Flyway changes the schema; nothing generates DDL from code.

## Seed data

- Flyway repeatable migration `db/seed/R__seed_demo.sql`, kept out of `db/migration` so tests never load it. It re-runs on every start (a `${flyway:timestamp}` placeholder changes its checksum), so dates stay relative to today. It runs in every profile for now; move it to `dev`/`demo` only when a real environment exists:
  - 2 users: `employee` (EMPLOYEE) and `manager` (MANAGER), demo passwords documented in the README.
  - About 200 fictional orders across all statuses, about 25 of them late.
  - 3 refunds in different states (inserted only when the table is empty, so refunds made in the demo survive restarts).
- Policy documents in `docs/policies/*.md` (refunds, damaged or lost packages, shipping delays, returns, what to tell the customer) ingested into `vector_store` at startup, one row per `##` section with metadata `source`, `section` and the file's SHA-256 `hash`. A file is re-embedded only when its hash changed (new rows are added before the old ones are deleted), and rows of removed files are deleted.

## Soft delete / audit trail

- No soft delete: nothing in the MVP is deleted by users.
- Every table has `created_at` and `updated_at`.
- `refund_events` is append-only and records who did what and when for every refund.

## Backups and retention

- Script `scripts/backup.ps1` runs `docker compose exec postgres pg_dump -Fc agent` into `backups/agent-YYYY-MM-DD.dump`.
- Scheduled daily with Windows Task Scheduler; keeps the last 7 dumps and deletes older ones.
- `backups/` is git-ignored. Restore: `pg_restore --clean -d agent <file>` (documented in the README).
