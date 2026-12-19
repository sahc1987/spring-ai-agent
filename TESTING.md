# Testing: Store Ops Agent

Status: Complete

## Test levels

| Level | Scope | Calls the LLM? |
| --- | --- | --- |
| Unit (backend) | Services, `@Tool` methods, validators, error mapping | No (mocks/fakes) |
| Slice (backend) | Controllers with `@WebMvcTest`, security rules, mocked `ChatClient` | No |
| Integration (backend) | Repositories, Flyway migrations, session memory, pgvector, full Spring context | No (stub `ChatModel`) |
| Unit (frontend) | The app's screens and flows, rendered with a stubbed `fetch` | No |
| E2E | Key flows in a real browser against the real backend and a fresh database | No (scripted `ChatModel`) |
| Eval | Agent behavior on a fixed question set | Yes (real Claude Haiku) |

## Tools per level

- **Backend unit and slice:** JUnit 5, Mockito, AssertJ, Spring Boot Test, `spring-security-test`.
- **Backend integration:** Testcontainers with `pgvector/pgvector:pg17`; a stub `ChatModel` bean that returns scripted replies and tool calls; a fake `EmbeddingModel` returning fixed vectors.
- **Frontend unit:** Vitest, React Testing Library, `@testing-library/user-event`, `vitest-axe` for accessibility checks (asserting `violations` is empty). API calls use a small `fetch` stub keyed by "METHOD path" in `App.test.tsx`; move to MSW if the handlers outgrow that file.
- **E2E:** Playwright (Chromium) with `@axe-core/playwright`, in `frontend/e2e/`. `playwright.config.ts` starts its own servers:
  - the backend through `E2eApplication`, a launcher in the backend test sources run with `spring-boot:test-run` on port 8091 and the `e2e` profile. It starts a fresh Testcontainers Postgres with the demo seed, a scripted `ChatModel` and fake embeddings, so runs never call Anthropic or Ollama and always start from the same data;
  - Vite on port 5174, proxying to the backend on 8091.

  The scripted model calls `requestRefund` when the message says "refund" and `getOrderStatus` otherwise, using the latest order number in the user's messages; its reply echoes the tool result. The backend is never reused between runs, because a reused one already holds the refund. Vitest only picks up `src/**/*.test.*`.
- **Eval:** `eval/questions.json` (37 cases with expected tool calls or facts) and `AgentEvalTest`, tagged `eval`, which runs them against the real model on a fresh Testcontainers database with the demo seed. A case passes when the expected tools were called, forbidden tools were not, and the answer contains every `mustContain` fact (`a|b` means either) and no `mustNotContain` text. Tool calls are recorded from Spring AI's tool-calling observations. The test prints one line per case and fails below 90%. Plain `./mvnw test` excludes the `eval` tag (Surefire `excludedGroups`); `-Dgroups=eval` turns on a Maven profile that runs only the eval.

## What must always be tested

- **Authorization:** an employee cannot approve a refund; a manager cannot approve their own refund; users cannot read other users' sessions; every `/api/v1` route rejects anonymous calls.
- **Refund safety:** `requestRefund` creates nothing until confirmed; amount must be > 0 and not above what's left after approved refunds; only one pending refund per order; cancelled orders can't be refunded; approve/deny write a `refund_events` row.
- **Tools:** input validation (order number format, `limit` 1 to 50), not-found messages, `ToolContext` user id is used instead of any id the model passes.
- **Late orders query:** the late rule (not delivered or cancelled, expected date before today) with fixed clock (`Clock` bean).
- **Session memory:** a follow-up in the same session sees the earlier turn; a different user's session id is rejected.
- **Rate limits:** the 21st message in a minute returns 429 with the standard error body.
- **Migrations:** Flyway runs clean on an empty database (integration tests run every migration in `db/migration`).
- **Frontend:** login errors, an expired session returns to the login form, chat send/retry, a reply after switching chats stays out of the new chat, ConfirmCard confirm/cancel, approvals approve/deny and an already-decided refund, language and theme toggles, no axe violations.
- **E2E flows:** (1) employee logs in, asks about an order, asks a follow-up; (2) employee requests and confirms a refund; (3) manager approves it and the status updates.

## Coverage target

No numeric target. The list above is the bar: a PR that touches one of those areas must include or update the matching tests.

## Test data and fixtures

- Integration tests: Flyway migrations (V1 adds the 2 demo users) plus a few rows each test class inserts itself, with known statuses and dates. The demo seed is not used in tests.
- Fixed `Clock` at 2026-12-15T12:00:00Z so "late" is stable.
- Each test class inserts its own rows; no shared mutable state.
- Frontend: the `mockApi` fetch stub in `App.test.tsx`, one handler per "METHOD path".
- Eval questions use the demo seed; expected answers reference seeded order numbers.

## CI pipeline and when tests run

No CI besides the SonarCloud analysis on each PR. Run locally:

| When | Command |
| --- | --- |
| While coding | `./mvnw test` and `npm test` |
| Before every merge | `./mvnw verify` (unit + integration), `npm run test -- --run`, `npm run lint`, `npx playwright test` |
| Before merging a change to prompts, tool descriptions or RAG | `./mvnw test -Dgroups=eval` (costs a few cents) and record the score in the PR |

## Definition of done for tests

- New or changed behavior has a test at the lowest level that can catch it.
- Every item in "What must always be tested" that the change touches is covered.
- All suites pass locally; no `@Disabled` or `.skip` without a linked issue.
- Eval score is 90% or higher when prompts, tools or RAG changed.
- No test calls the real Anthropic API except the `eval` tag.
