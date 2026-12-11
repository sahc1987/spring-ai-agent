# Store Ops Agent

A Spring AI agent for store staff: order lookups, late shipments, policy answers (RAG) and refund requests approved by a manager. Portfolio project built from the guide "Build an AI Agent with Java and Spring Boot".

Status: backend skeleton (login + chat endpoint with session memory). See [PRD.md](PRD.md) for the full MVP.

## Stack

Java 21 · Spring Boot 4.2 · Spring AI 2.1.0 · PostgreSQL 17 + pgvector · Anthropic Claude Haiku

```mermaid
flowchart LR
    C[Client] -->|/api/v1| S[Spring Security]
    S --> CH[ChatController]
    CH --> CC[ChatClient + session advisor]
    CC <--> M[Claude Haiku]
    CC <--> DB[(Postgres: users, sessions)]
```

## Run locally

Needs JDK 21 and Docker.

```bash
cp .env.example .env            # add your ANTHROPIC_API_KEY
docker compose up -d postgres
cd backend
./mvnw spring-boot:run          # Windows: mvnw.cmd spring-boot:run
```

Demo users: `employee` / `employee123`, `manager` / `manager123` (local demo only).

## API

| Method | Path | Auth | Body |
| --- | --- | --- | --- |
| POST | `/api/v1/auth/login` | none | form: `username`, `password` → 204, 401, 423 |
| POST | `/api/v1/auth/logout` | user | → 204 |
| POST | `/api/v1/chat` | user | `{ "conversationId": "c-1", "message": "..." }` → `{ "answer": "..." }` |
| GET | `/actuator/health` | none | |

Every POST needs the `X-XSRF-TOKEN` header with the value of the `XSRF-TOKEN` cookie. Errors: `{ "error": "<code>", "message": "<text>" }`.

Try it with curl:

```bash
curl -c jar -b jar -s localhost:8080/actuator/health > /dev/null   # gets the XSRF-TOKEN cookie
TOKEN=$(grep XSRF-TOKEN jar | awk '{print $7}')
curl -c jar -b jar -H "X-XSRF-TOKEN: $TOKEN" -d "username=employee&password=employee123" localhost:8080/api/v1/auth/login
TOKEN=$(grep XSRF-TOKEN jar | awk '{print $7}')
curl -c jar -b jar -H "X-XSRF-TOKEN: $TOKEN" -H "Content-Type: application/json" \
  -d '{"conversationId":"c-1","message":"Hola, ¿qué puedes hacer?"}' localhost:8080/api/v1/chat
```

## Test

```bash
cd backend
./mvnw verify        # format check: ./mvnw spotless:check
```

Project rules for humans and agents: [AGENTS.md](AGENTS.md).
