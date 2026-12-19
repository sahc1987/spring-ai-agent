# Code Style: Store Ops Agent

Status: Complete

## Language and strictness

- **Backend:** Java 25. Use records for DTOs and tool results, `var` only when the type is obvious, no Lombok. Compiler flags `-Xlint:all -Werror` in the Maven compiler plugin.
- **Frontend:** TypeScript `strict: true` plus `noUncheckedIndexedAccess`; no `any` (use `unknown` and narrow).
- Code, identifiers, comments, commits and docs in English. UI strings live in the i18n files.

## Lint and format tools

| Area | Tool | Command |
| --- | --- | --- |
| Java format | Spotless with palantir-java-format | `./mvnw spotless:apply` (check: `spotless:check`) |
| Java checks | Compiler warnings as errors | `./mvnw verify` |
| TS lint | ESLint (typescript-eslint strict, react-hooks, jsx-a11y) | `npm run lint` |
| TS format | Prettier (default config, 100 cols) | `npm run format` |
| Docs | Prettier for Markdown | `npm run format` |

## Naming conventions

| Thing | Convention | Example |
| --- | --- | --- |
| Java classes / records | PascalCase | `RefundService`, `OrderStatusView` |
| Java methods / fields | camelCase | `findLateOrders` |
| Java constants | UPPER_SNAKE_CASE | `MAX_LATE_RESULTS` |
| Java packages | lowercase, feature name | `dev.saul.agent.refund` |
| `@Tool` methods | verb + noun, camelCase | `getOrderStatus`, `requestRefund` |
| REST paths | kebab-case, plural nouns, versioned | `/api/v1/refunds/{id}/approve` |
| DB tables / columns | snake_case, plural tables | `refund_events.created_at` |
| Flyway files | `V<n>__<verb>_<what>.sql` | `V3__create_refunds.sql` |
| React components | PascalCase file per feature component; small shared pieces together in `components/ui.tsx` | `ApprovalsView.tsx` |
| Other TS files | lowercase | `api.ts`, `index.ts` |
| TS variables / functions | camelCase; hooks start with `use` | `useSessions` |

## Folder structure

- **Backend:** by feature (`order/`, `refund/`, `chat/`, `user/`), each holding its controller, service and records (`JdbcClient` + SQL, no repositories or entities); cross-cutting code in `config/`, `tools/`, `rag/`, `common/` (see ARCHITECTURE.md).
- **Frontend:** `src/features/<feature>/` (chat, approvals, auth) for components and hooks; `src/components/` for shared UI; `src/lib/` for the API client; `src/i18n/` for translations and number/date formats; `src/styles/` for tokens.
- Controllers and `@Tool` methods stay thin: validate, call one service method, map the result. Business rules live only in services.

## Error handling pattern

- Services throw `ResponseStatusException` with the HTTP status and a message the user can read.
- `ApiErrors` (`@RestControllerAdvice`, extends `ResponseEntityExceptionHandler`) maps every error to one body shape: `{ "error": "<code>", "message": "<text>" }`, keeping Spring's own 4xx statuses.
- `@Tool` methods throw `IllegalArgumentException` with a short message ("Order ORD-9999 not found."); Spring AI sends only the message back to the model, never a stack trace.
- Unexpected errors are logged once and return 500 with a generic message.
- Frontend: `api()` throws `ApiError(status, code, message)`; each view shows `ErrorBanner` or an inline error with Retry; a 401 after login fires `unauthorized` and the app shows the login form.

## Commit convention

Conventional Commits, in English: `feat(refund): add approve endpoint`, `fix(chat): keep session id on retry`, `docs(readme): add demo steps`, `test(tools): cover late orders limit`, `chore(deps): bump spring-ai`. One logical change per commit.

## Branching and PR rules

- `main` is always runnable. One branch per feature: `feat/<short-name>`, `fix/<short-name>`.
- Merge through a PR (self-review is fine) after: Spotless and ESLint clean, all tests pass, eval set at or above 90% for changes that touch prompts or tools, and tested by hand in the browser.
- No CI for now; the checklist above is run locally.

## Comments and docs rules

- Comments explain why, not what. No commented-out code.
- Every `@Tool` `description` and `@ToolParam` description is written for the model and reviewed like code.
- Javadoc only on public service methods whose behavior is not obvious from the name.
- README keeps: setup, demo users, the architecture diagram, the endpoint list (`/api/v1/...`), and how to run the eval set.
- Update the matching foundation doc in the same PR when a decision changes.
