# AGENTS.md: Store Ops Agent

Status: Complete

## Project summary

Store Ops Agent is a portfolio Spring AI agent for store staff: it answers order and late-shipment questions, answers policy questions from documents (RAG), and creates refund requests that a manager approves.
Backend: Java 25, Spring Boot 4.2, Spring AI 2.1.0, PostgreSQL + pgvector. Frontend: Vite + React + TypeScript + Tailwind.
Chat runs on Anthropic Claude Haiku; embeddings on local Ollama. Everything runs locally with Docker Compose.

## Commands

| Task | Command |
| --- | --- |
| Install | `cp .env.example .env` (add `ANTHROPIC_API_KEY`), `cd frontend && npm install` |
| Start services | `docker compose up -d postgres ollama` then `docker compose exec ollama ollama pull nomic-embed-text` |
| Dev backend | `cd backend && ./mvnw spring-boot:run` |
| Dev frontend | `cd frontend && npm run dev` (proxies `/api` to `:8090`) |
| Full demo | `docker compose up --build` then open `http://localhost:8081` |
| Build | `cd backend && ./mvnw package` · `cd frontend && npm run build` |
| Test | `cd backend && ./mvnw verify` · `cd frontend && npm run test -- --run` · `npx playwright test` |
| Eval (real model) | `cd backend && ./mvnw test -Dgroups=eval` |
| Lint / format | `./mvnw spotless:apply` · `npm run lint` · `npm run format` |

## Project map

```
backend/src/main/java/dev/saul/agent/
  config/   ChatClient, Security, AI config      chat/    chat controller, sessions
  tools/    OrderTools, RefundTools              order/   orders feature
  refund/   refunds + approvals                  rag/     policy ingestion
  user/     users, roles, auth                   common/  errors, rate limits, logging
backend/src/main/resources/db/migration/        Flyway migrations
backend/src/main/resources/db/seed/             R__seed_demo.sql (demo data, not used in tests)
frontend/src/features/{chat,approvals,auth}/    feature UI
frontend/src/components/  frontend/src/lib/  frontend/src/i18n/  frontend/src/styles/
docs/policies/   policy markdown for RAG         eval/    eval questions
```

## Rules pulled from the other docs

- Scope: build only the MVP in [PRD.md](PRD.md); daily summary, MCP and CentralDesk are out of scope.
- Stack, structure and env vars: [ARCHITECTURE.md](ARCHITECTURE.md). Keep `spring.ai.model.chat=anthropic` and `spring.ai.model.embedding=ollama`.
- Use session memory (`SessionAdvisors`), never the deprecated `ChatMemory` / `MessageChatMemoryAdvisor`.
- Schema changes only through new Flyway migrations; never edit an applied one ([DATABASE.md](DATABASE.md)).
- Authorization lives in services, never in prompts; tools get the user from `ToolContext` ([SECURITY.md](SECURITY.md)).
- Never log passwords, keys, prompt text, customer names or tracking numbers ([SECURITY.md](SECURITY.md)).
- UI uses tokens and components from [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md); no raw hex, no hard-coded UI strings, WCAG 2.2 AA.
- Formatting, naming, error shape and commits: [CODE_STYLE.md](CODE_STYLE.md).
- Tests required per area and the eval gate: [TESTING.md](TESTING.md).

## Do / Don't

**Do**
- Keep controllers and `@Tool` methods thin; put rules in services.
- Write tool descriptions for the model and validate every tool input.
- Check the Spring AI v2.1.0 source when the docs are unclear about an API.
- Update the matching foundation doc in the same PR when a decision changes.

**Don't**
- Add dependencies without a reason written in the PR.
- Call the real Anthropic API in tests outside the `eval` tag.
- Let any tool move money or skip the refund approval flow.
- Commit `.env`, keys, or real customer data.
- Push code Saúl has not reviewed and understood.

## Definition of done for any change

- Feature works by hand in the browser (both languages, light and dark).
- Spotless, ESLint and Prettier clean; compiler has no warnings.
- `./mvnw verify`, frontend tests and Playwright pass; eval at 90% or more if prompts, tools or RAG changed.
- Required tests from TESTING.md added or updated.
- README and affected foundation docs updated.
- Conventional Commit on a feature branch, merged through a PR.
