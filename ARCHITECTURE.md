# Architecture: Store Ops Agent

Status: Complete

## Platforms

- Web only: a React single-page app in desktop browsers (mobile-friendly layout, not a priority).
- Backend: REST API under `/api/v1`.

## Stack

| Layer | Choice |
| --- | --- |
| Backend | Java 25, Spring Boot 4.2.x, Spring AI 2.1.0, Maven |
| Web | `spring-boot-starter-webmvc`, `spring-boot-starter-validation`, Spring Security |
| AI | `spring-ai-starter-model-anthropic` (chat), `spring-ai-starter-model-ollama` (embeddings only) |
| Memory | `spring-ai-starter-model-session-jdbc` (session memory with compaction) |
| RAG | `spring-ai-starter-vector-store-pgvector`, queried by the `searchPolicies` tool (no advisor) |
| Database | PostgreSQL 17 with pgvector |
| Frontend | Vite + React + TypeScript + Tailwind CSS |
| Ops | Docker Compose, Spring Boot Actuator, Micrometer |

## Repo structure

One repo, two apps:

```
spring-ai-agent/
├── backend/              Spring Boot app (Maven)
│   └── src/main/java/dev/saul/agent/
│       ├── config/       ChatClient, security, AI config
│       ├── chat/         chat controller, session handling, request/response records
│       ├── tools/        @Tool classes (OrderTools, RefundTools)
│       ├── order/        orders feature: service (JdbcClient + SQL) and records
│       ├── refund/       refunds feature: controller (confirm, pending, approve/deny) and service (JdbcClient + SQL)
│       ├── rag/          policy ingestion
│       ├── user/         users, roles, auth
│       └── common/       error handling, rate limiting, logging
├── frontend/             Vite + React app
├── docs/policies/        store policy markdown files for RAG
├── eval/                 eval questions (JSON) and runner
├── docker-compose.yml
├── PRD.md ... AGENTS.md
└── README.md
```

## Hosting and environments

| Env | Where | Notes |
| --- | --- | --- |
| dev | Local: `./mvnw spring-boot:run` + `npm run dev`, Postgres and Ollama in Docker | Vite proxies `/api` to `localhost:8090` |
| demo (prod-like) | Local Docker Compose: `postgres`, `ollama`, `backend`, `web` (Nginx) | Nginx serves the React build and forwards `/api` to the backend, so everything is one origin |

No cloud hosting in the MVP. AWS is a v2 option.

## Auth provider

Spring Security, form login with a session cookie (`JSESSIONID`), users in Postgres with bcrypt hashes, CSRF protection on (cookie-based CSRF token read by React). Roles: `EMPLOYEE`, `MANAGER`.

## External integrations and APIs

| Integration | Use | Notes |
| --- | --- | --- |
| Anthropic API | Chat model `claude-haiku-4-5` | Paid, capped at $10/month |
| Ollama (local container) | Embeddings, `nomic-embed-text` | Free, runs in Docker |

No MCP in the MVP.

## Config and env vars

| Variable | Used for | Default (dev) |
| --- | --- | --- |
| `ANTHROPIC_API_KEY` | Chat model | none, required |
| `DB_URL` | JDBC URL | `jdbc:postgresql://localhost:5434/agent` |
| `DB_USER` / `DB_PASSWORD` | Database login | `agent` / `agent` |
| `OLLAMA_BASE_URL` | Embeddings | `http://localhost:11435` (the compose container; 11434 is left free for an Ollama installed on the host) |
| `STORE_ZONE` | The store's time zone: when an order turns late | `America/New_York` |
| `SPRING_PROFILES_ACTIVE` | `dev` or `demo` | `dev` |

Fixed properties: `spring.ai.model.chat=anthropic`, `spring.ai.model.embedding=ollama`, `spring.ai.anthropic.chat.max-tokens=1024`. Secrets live in `.env` (git-ignored); `.env.example` is committed.

## Diagram

```mermaid
flowchart LR
    U[Employee / Manager browser] --> W[Nginx + React build]
    W -->|/api/v1| C[REST controllers]
    C --> CC[ChatClient]
    subgraph Advisors
        S[Session advisor] --> T[ToolCallingAdvisor]
    end
    CC --> S
    T <--> M[Anthropic Claude Haiku]
    T <--> TL[OrderTools / RefundTools / PolicyTools]
    TL --> SV[Order + Refund services]
    TL -->|searchPolicies| VS[pgvector similarity search]
    S <--> DB[(Postgres + pgvector)]
    SV <--> DB
    VS <--> DB
    VS --> E[Ollama embeddings]
    I[PolicyIngestion on startup] -->|changed docs/policies files| VS
```

## Key decisions with reasons

| Decision | Reason |
| --- | --- |
| Spring AI 2.1.0 on Boot 4.2 | Latest stable line; session memory and tool confirmation only exist in 2.1 |
| Session memory, not `ChatMemory` | `ChatMemory` is deprecated in 2.1 and its JDBC store drops tool calls |
| Policy RAG as a `searchPolicies` tool, not a `QuestionAnswerAdvisor` | The advisor embeds and searches on every message; the tool runs only for policy questions, needs no extra dependency, and the eval can check it was called. Policies are split by `##` section and re-embedded only when a file's SHA-256 changes. Spring AI pulls `nomic-embed-text` itself on first start (`pull-model-strategy=when_missing`); its unused Ollama decision model is excluded |
| Refunds: the tool only proposes, a REST call confirms | Spring AI 2.1's `requiresConfirmation` pauses a tool call, but `ChatClient` can't resume it, and the paused tool call left in session memory breaks the next Anthropic request. So `requestRefund` validates and keeps a proposal in memory (one per user); `POST /api/v1/refunds/confirm` stores it. No tool can create, approve or deny a refund |
| One Postgres for data, sessions and vectors | One container, one backup, simpler demo |
| Same origin (Vite proxy / Nginx) | Cookie login and CSRF work without CORS |
| Monorepo | One clone and one `docker compose up` for recruiters |
| Haiku for chat, Ollama for embeddings | Anthropic has no embedding model; keeps cost under $10/month |
