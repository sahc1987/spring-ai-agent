import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { axe } from "vitest-axe";
import { App } from "./App";
import i18n from "./i18n";

type Reply = [number, unknown?];
type Handler = (body: unknown) => Reply | Promise<Reply>;

// ponytail: a fetch stub keyed by "METHOD path" instead of MSW; add MSW if handlers grow past this file.
function mockApi(routes: Record<string, Handler | Handler[]>) {
  const calls: { key: string; body: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init: RequestInit = {}) => {
      const key = `${init.method ?? "GET"} ${path}`;
      const body = typeof init.body === "string" ? JSON.parse(init.body) : init.body;
      calls.push({ key, body });
      const route = routes[key];
      const handler = Array.isArray(route) ? route.shift() : route;
      const [status, json] = handler
        ? await handler(body)
        : [404, { error: "not_found", message: "Not found." }];
      return new Response(status === 204 ? null : JSON.stringify(json ?? {}), { status });
    }),
  );
  return calls;
}

const EMPLOYEE = { username: "employee", displayName: "Demo Employee", role: "EMPLOYEE" };
const MANAGER = { username: "manager", displayName: "Demo Manager", role: "MANAGER" };
const loggedInAs = (me: unknown) => ({
  "GET /api/v1/auth/me": () => [200, me] as [number, unknown],
  "GET /api/v1/chat/sessions": () => [200, []] as [number, unknown],
});

beforeEach(() => void i18n.changeLanguage("en"));

test("a failed login shows the error, focuses it and passes axe", async () => {
  mockApi({
    "GET /api/v1/auth/me": () => [401, { error: "unauthorized" }],
    "POST /api/v1/auth/login": () => [401, { error: "bad_credentials", message: "x" }],
  });
  const { container } = render(<App />);
  await userEvent.type(await screen.findByLabelText("Username"), "employee");
  await userEvent.type(screen.getByLabelText("Password"), "wrong");
  await userEvent.click(screen.getByRole("button", { name: "Log in" }));

  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent("Wrong username or password.");
  await waitFor(() => expect(alert).toHaveFocus());
  expect((await axe(container)).violations).toEqual([]);
});

test("Enter sends, a failed message can be retried, and the reply shows", async () => {
  mockApi({
    ...loggedInAs(EMPLOYEE),
    "POST /api/v1/chat": [
      () => [500, { error: "internal_error" }],
      () => [200, { answer: "**In transit** with DHL", pendingRefund: null }],
    ],
  });
  const { container } = render(<App />);
  await userEvent.type(await screen.findByLabelText("Message"), "Where is ORD-1042?{Enter}");

  expect(await screen.findByText("The message wasn't sent.")).toBeInTheDocument();
  await userEvent.click(screen.getByRole("button", { name: "Retry" }));
  expect(await screen.findByText("In transit")).toContainHTML("strong"); // Markdown rendered
  expect(screen.queryByText("The message wasn't sent.")).not.toBeInTheDocument();
  expect((await axe(container)).violations).toEqual([]);
});

test("a 429 shows the message-limit text", async () => {
  mockApi({
    ...loggedInAs(EMPLOYEE),
    "POST /api/v1/chat": () => [429, { error: "too_many_requests" }],
  });
  render(<App />);
  await userEvent.type(await screen.findByLabelText("Message"), "hi{Enter}");
  expect(
    await screen.findByText("You've hit the message limit. Try again later."),
  ).toBeInTheDocument();
});

test("the confirm card sends only the proposal id, and cancel deletes the proposal", async () => {
  const proposal = { id: "p-1", orderNumber: "ORD-1042", amountCents: 2499, reason: "Damaged" };
  const calls = mockApi({
    ...loggedInAs(EMPLOYEE),
    "GET /api/v1/chat/pending-refund": [() => [200, proposal], () => [200, proposal]],
    "POST /api/v1/refunds/confirm": () => [201, {}],
    "DELETE /api/v1/refunds/proposal": () => [204],
  });
  const first = render(<App />);
  expect(await screen.findByText("$24.99")).toBeInTheDocument();
  await userEvent.click(screen.getByRole("button", { name: "Confirm refund request" }));
  expect(await screen.findByRole("status")).toHaveTextContent("ORD-1042 sent for manager approval");
  expect(calls.find((c) => c.key === "POST /api/v1/refunds/confirm")?.body).toEqual({
    proposalId: "p-1",
  });
  first.unmount();

  render(<App />);
  await userEvent.click(await screen.findByRole("button", { name: "Cancel" }));
  expect(await screen.findByRole("status")).toHaveTextContent("Refund request cancelled.");
  expect(calls.some((c) => c.key === "DELETE /api/v1/refunds/proposal")).toBe(true);
});

test("a manager approves a refund with a note, and the row leaves the table", async () => {
  const calls = mockApi({
    ...loggedInAs(MANAGER),
    "GET /api/v1/refunds/pending": () => [
      200,
      [
        {
          id: 7,
          orderNumber: "ORD-1010",
          amountCents: 1000,
          reason: "Damaged",
          status: "PENDING",
          requestedBy: "employee",
          createdAt: "2026-12-12T10:00:00Z",
        },
      ],
    ],
    "POST /api/v1/refunds/7/approve": () => [200, {}],
  });
  const { container } = render(<App />);
  await userEvent.click(await screen.findByRole("button", { name: "Approvals" }));
  await userEvent.type(await screen.findByLabelText("Note for order ORD-1010"), "Photos checked");
  expect((await axe(container)).violations).toEqual([]);
  await userEvent.click(screen.getByRole("button", { name: "Approve refund" }));

  expect(await screen.findByRole("status")).toHaveTextContent("Refund for ORD-1010 approved.");
  expect(screen.queryByText("ORD-1010")).not.toBeInTheDocument();
  expect(calls.find((c) => c.key === "POST /api/v1/refunds/7/approve")?.body).toEqual({
    note: "Photos checked",
  });
});

test("clicking a chat in the list opens its history, with order numbers in monospace", async () => {
  mockApi({
    ...loggedInAs(EMPLOYEE),
    "GET /api/v1/chat/sessions": () => [
      200,
      [{ conversationId: "c-1", title: "Where is ORD-1042?", createdAt: "2026-12-01T10:00:00Z" }],
    ],
    "GET /api/v1/chat/sessions/c-1/messages": () => [
      200,
      [
        { role: "user", text: "Where is ORD-1042?", at: "2026-12-01T10:00:00Z" },
        { role: "agent", text: "ORD-1042 is **late**.", at: "2026-12-01T10:00:05Z" },
      ],
    ],
  });
  render(<App />);
  const chat = await screen.findByRole("button", { name: /Where is ORD-1042\?/ });
  await userEvent.click(chat);

  expect(chat).toHaveAttribute("aria-current", "page");
  const log = screen.getByRole("log");
  expect(await within(log).findByText("late")).toContainHTML("strong");
  expect(
    within(log)
      .getAllByText("ORD-1042")
      .every((el) => el.tagName === "CODE"),
  ).toBe(true);
  expect(within(log).getByText("You")).toBeInTheDocument();
  expect(within(log).getByText("Agent")).toBeInTheDocument();
});

test("employees have no approvals screen", async () => {
  mockApi(loggedInAs(EMPLOYEE));
  render(<App />);
  await screen.findByLabelText("Message");
  expect(screen.queryByRole("button", { name: "Approvals" })).not.toBeInTheDocument();
});

test("language and theme toggles switch the UI and are saved", async () => {
  mockApi(loggedInAs(EMPLOYEE));
  render(<App />);
  await userEvent.selectOptions(await screen.findByLabelText("Language"), "es");
  expect(await screen.findAllByRole("button", { name: "Nuevo chat" })).not.toHaveLength(0);
  expect(document.documentElement.lang).toBe("es");

  await userEvent.selectOptions(screen.getByLabelText("Tema"), "dark");
  expect(document.documentElement.dataset.theme).toBe("dark");
  expect(localStorage.getItem("theme")).toBe("dark");
});

test("an unknown stored theme falls back to system and is overwritten", async () => {
  localStorage.setItem("theme", "<img onerror=x>");
  mockApi(loggedInAs(EMPLOYEE));
  render(<App />);
  expect(await screen.findByLabelText("Theme")).toHaveValue("system");
  expect(document.documentElement.dataset.theme).toBeUndefined();
  expect(localStorage.getItem("theme")).toBe("system");
});

test("an expired session shows the login form instead of a send error", async () => {
  mockApi({
    ...loggedInAs(EMPLOYEE),
    "POST /api/v1/chat": () => [401, { error: "unauthorized", message: "Log in first." }],
  });
  render(<App />);
  await userEvent.type(await screen.findByLabelText("Message"), "hi{Enter}");
  expect(await screen.findByLabelText("Username")).toBeInTheDocument();
  expect(screen.queryByText("The message wasn't sent.")).not.toBeInTheDocument();
});

test("a reply that arrives after switching chats stays out of the new chat", async () => {
  let reply!: (r: Reply) => void;
  mockApi({
    ...loggedInAs(EMPLOYEE),
    "POST /api/v1/chat": () => new Promise<Reply>((resolve) => (reply = resolve)),
  });
  render(<App />);
  await userEvent.type(await screen.findByLabelText("Message"), "Where is ORD-1042?{Enter}");
  const newChat = screen.getAllByRole("button", { name: "New chat" })[0] as HTMLElement;
  await userEvent.click(newChat);
  reply([200, { answer: "Late reply", pendingRefund: null }]);

  const log = screen.getByRole("log");
  await waitFor(() => expect(screen.getByLabelText("Message")).toBeEnabled());
  expect(within(log).queryByText("Late reply")).not.toBeInTheDocument();
  expect(within(log).queryByText("Where is ORD-1042?")).not.toBeInTheDocument();
});

test("a refund another manager already decided leaves the table with a message", async () => {
  mockApi({
    ...loggedInAs(MANAGER),
    "GET /api/v1/refunds/pending": () => [
      200,
      [
        {
          id: 8,
          orderNumber: "ORD-1011",
          amountCents: 1000,
          reason: "Damaged",
          status: "PENDING",
          requestedBy: "employee",
          createdAt: "2026-12-12T10:00:00Z",
        },
      ],
    ],
    "POST /api/v1/refunds/8/deny": () => [409, { error: "conflict", message: "Already decided." }],
  });
  render(<App />);
  await userEvent.click(await screen.findByRole("button", { name: "Approvals" }));
  await userEvent.click(await screen.findByRole("button", { name: "Deny refund" }));
  expect(
    await screen.findByText("The refund for ORD-1011 was already decided by another manager."),
  ).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Deny refund" })).not.toBeInTheDocument();
});
