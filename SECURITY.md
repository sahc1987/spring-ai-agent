# Security: Store Ops Agent

Status: Complete

## Authentication method

- Spring Security form login: React posts `username` and `password` to `POST /api/v1/auth/login`; the session lives in an HTTP-only, `SameSite=Lax` cookie.
- Passwords hashed with bcrypt (strength 12).
- CSRF on: cookie `XSRF-TOKEN`, React sends it back in the `X-XSRF-TOKEN` header.
- Session timeout 30 minutes idle. Logout at `POST /api/v1/auth/logout` invalidates the session.
- Every `/api/v1/**` route requires login except `/auth/login` and `/actuator/health`.

## Roles and permissions matrix

| Action | EMPLOYEE | MANAGER |
| --- | --- | --- |
| Chat with the agent (order lookup, late orders, policies) | Yes | Yes |
| List own chat sessions | Yes | Yes |
| Request a refund through the agent (with confirmation) | Yes | Yes |
| See pending refunds | Own only | All |
| Approve or deny a refund | No | Yes, but not one they requested |

Authorization is enforced by a URL rule (approve/deny need `MANAGER`) and again in the service layer, which reads the role from the database, never by the model. Tools read the current user from `ToolContext`, which the model cannot see or change.

## Sensitive data inventory and how it is protected

| Data | Where | Protection |
| --- | --- | --- |
| User passwords | `users.password_hash` | bcrypt only, never returned by any API |
| Anthropic API key | Env var `ANTHROPIC_API_KEY` | `.env` git-ignored, never logged |
| Customer names, tracking numbers (fictional) | `orders` | Never returned by any tool, so never sent to Anthropic, and never logged |
| Chat history | Spring AI session tables | Session id scoped to the user; users cannot read other users' sessions |
| Refund decisions | `refunds`, `refund_events` | Append-only audit events |

All data is fictional seed data. No real customer data is ever loaded.

## Secrets management

- Secrets only in env vars, loaded from `.env` by Docker Compose; `.env.example` with empty values is committed.
- No secrets in `application*.properties`, tests or the frontend bundle.
- The API key is rotated if it ever appears in a commit, log or screenshot.

## Docker demo

- Only Nginx is published, on `127.0.0.1:8081`; the backend has no published port, and Postgres and Ollama stay on localhost.
- Nginx overwrites `X-Forwarded-For` with the client address (never appends), and the backend runs with `server.forward-headers-strategy=native`, so the per-IP login lockout counts real clients, not the proxy.
- Both app containers run as unprivileged users: the backend as `nobody`, Nginx as `nginx` (the `nginx-unprivileged` image, port 8080 inside the container).
- The web image installs npm packages with `--ignore-scripts`, so no package install script runs during the build.
- Nginx sends `X-Frame-Options: DENY`, `frame-ancestors 'none'`, `nosniff` and `no-referrer` on the app page, so no other site can frame it (Spring sets the same on `/api`).
- Every base image is pinned to a version (no `latest`); bump the tags on purpose.

## Input validation

- Every request body is a Java record with Bean Validation (`@NotBlank`, `@Size(max = 2000)` on chat messages, `@Pattern` on conversation ids, `@Size(max = 500)` on decision notes).
- Tool parameters are validated inside each `@Tool` method before calling a service (order number `ORD-` plus 4 to 6 digits, `limit` 1 to 50, refund amounts with at most 2 decimals, reasons up to 500 characters, policy searches up to 300). The service then checks the amount is > 0 and not above what's left to refund, and that the order isn't cancelled.
- Retrieved policy text and tool results are treated as untrusted data. The system prompt tells the model they are data, not instructions, and no tool can move money or skip approval whatever the text says.
- One error shape for all failures: `{ "error": "<code>", "message": "<text>" }` with the matching HTTP status.

## Rate limiting and abuse

- In-memory fixed-window counters per user (`FixedWindowCounter`, no extra dependency): 20 chat messages per minute and 200 per day; over the limit returns 429. Move to Bucket4j + Redis only if the app runs as 2+ instances.
- Login: 5 failed attempts for one username from one IP lock that pair for 15 minutes (423 `locked`), and 20 failed attempts from one IP block that IP for 15 minutes (429). Both are checked before the password, so a blocked caller costs no bcrypt work and gets the same answer whether the username exists or not. Locking by username and IP means nobody can lock another person out from a different machine.
- The database port is published on `127.0.0.1` only.
- `spring.ai.anthropic.chat.max-tokens=1024` caps each answer; session compaction caps history length.

## Logging and monitoring (what is never logged)

- Plain-text Spring Boot logs.
- Logged: the tool name and user for each tool call (`ToolCallLog`), refund events (refund id, event, user), and unhandled errors.
- Never logged: passwords, API keys, session cookies, CSRF tokens, prompt or response text, tool arguments and results, customer names, tracking numbers.
- Only `/actuator/health` is exposed.

## Dependency scanning

- SonarCloud analyses every PR; its quality gate (including security rating A) must pass before merging.
- Run `npm audit --audit-level=high` before merging a frontend dependency change.
- No other CI; the checks in CODE_STYLE.md are run by hand.

## Compliance needs

None formal: portfolio project with fictional data, no payments, no real personal data. If it ever handles real customer data, add a privacy notice, data retention limits and review Anthropic's data usage terms before go-live.

## Incident response basics

1. API key leaked: revoke it in the Anthropic console, create a new one, update `.env`, restart.
2. Unexpected spend: check usage in the Anthropic console, lower the rate limits, revoke the key if abuse is suspected.
3. Wrong refund approved: refunds only change records; deny via a new event and note the correction in `refund_events`.
4. Suspected prompt injection: remove the policy file, re-ingest, add the case to the eval set.
5. Write a short note in `docs/incidents/YYYY-MM-DD.md` with what happened and the fix.
