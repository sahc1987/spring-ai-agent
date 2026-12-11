# PRD: Store Ops Agent

Status: Complete

## Problem

Store staff answer the same operational questions all day: where is this order, which shipments are late, what does the policy say about refunds. They dig through screens and binders to find out. Refunds also need a manager's sign-off, which today happens informally.

This project is a portfolio and learning piece: a Spring AI agent that answers those questions from store data and documents, and routes refunds to a manager for approval. It follows the guide "Build an AI Agent with Java and Spring Boot".

## Target users and roles

| Role | What they do |
| --- | --- |
| Employee | Asks about orders, late shipments and store policies. Can request a refund, which waits for approval. |
| Manager | Everything an employee can do, plus approves or denies pending refunds. |

Customers never talk to the agent directly.

## Goals and success metrics

- Eval set of 30 questions passes at 90% or higher: the agent calls the expected tool or states the expected fact.
- Public GitHub repo with README, diagrams and a demo a recruiter can run locally.
- Covers every step of the guide: ChatClient, tools, session memory, RAG, human approval, tests, deploy.

## MVP features (prioritized)

1. **Order lookup and late orders.** Tools `getOrderStatus` and `listLateOrders` over the orders table, with session memory so follow-up questions work.
2. **Refund with approval.** Tool `requestRefund` only proposes a refund; the employee confirms the details on a card in the app (`POST /api/v1/refunds/confirm`) and a pending refund is created. Only a manager can approve or deny it, from the approvals screen.
3. **Policy Q&A (RAG).** Answers from store policy documents stored in pgvector.
4. **Web chat (React).** Login, chat box, session list, and an approve/deny card for pending refunds.

## Out of scope

- Daily summary and MCP server (planned for v2).
- Customer-facing chat.
- Integration with CentralDesk or any real store system.
- Real payments: refunds only change a record in the database.
- Mobile app.

## Key user stories / flows

- As an employee, I ask "Where is order ORD-1042?" and get its status, carrier and expected date.
- As an employee, I ask "Is it late?" in the same session and the agent knows which order I mean.
- As an employee, I ask "Which orders are late this week?" and get a list, newest first.
- As an employee, I ask "Can we refund a damaged package?" and get the answer from the policy docs.
- As an employee, I ask to refund ORD-1042; the agent shows the refund details and waits for me to confirm, then records it as pending.
- As a manager, I see pending refunds on the approvals screen and approve or deny them.

## Constraints

- **Platform:** REST API plus a React web chat, desktop browser first.
- **Stack:** Java 25, Spring Boot 4.2, Spring AI 2.1.0, PostgreSQL with pgvector; React + TypeScript frontend.
- **LLM:** Anthropic Claude Haiku for chat, Ollama (local) for embeddings.
- **Deadline:** MVP in 2 weeks, starting 2026-12-11.
- **Budget:** API spend at most $10 per month.
- **Languages:** the agent replies in the user's language (Spanish or English). Code, docs and commits in English.
- **Data:** own tables with about 200 fictional seeded orders.

## Risks

| Risk | Mitigation |
| --- | --- |
| The model calls the wrong tool or invents order data | Strict tool descriptions, system prompt forbids invented numbers, eval set run before each merge |
| A refund runs without approval | No tool can create or decide a refund: the person confirms over REST, and the service checks the manager role from the database; tests prove it |
| Prompt injection through policy documents | Treat retrieved text as data; refund tool is never callable without approval |
| API cost goes over budget | Haiku model, `max-tokens` cap, per-user rate limit |
| Spring AI 2.1 APIs change or have gaps (new session memory) | Pin versions; check the v2.1.0 source when docs are unclear |
