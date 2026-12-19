/** Shapes the backend returns. */
export type Role = "EMPLOYEE" | "MANAGER";
export interface Me {
  username: string;
  displayName: string;
  role: Role;
}
export interface SessionSummary {
  conversationId: string;
  title: string;
  createdAt: string;
}
export interface ChatMessage {
  role: "user" | "agent";
  text: string;
  at: string;
}
export interface Proposal {
  id: string;
  orderNumber: string;
  amountCents: number;
  reason: string;
}
export interface Refund {
  id: number;
  orderNumber: string;
  amountCents: number;
  reason: string;
  status: "PENDING" | "APPROVED" | "DENIED";
  requestedBy: string;
  createdAt: string;
}

/** A status message kept as an i18n key, so it follows a language switch. `failed` shows it as an error. */
export interface Notice {
  key: string;
  order?: string;
  failed?: boolean;
}

/** Fired on a 401 from anything but the login call: the session expired, so the app shows the login form. */
export const UNAUTHORIZED = "unauthorized";
const LOGIN = "/api/v1/auth/login";

/** Every backend error has the shape { error, message }; `code` is the error field. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
  ) {
    super(message);
  }
}

function csrfToken(): string | undefined {
  const cookie = document.cookie.split("; ").find((c) => c.startsWith("XSRF-TOKEN="));
  return cookie ? decodeURIComponent(cookie.slice("XSRF-TOKEN=".length)) : undefined;
}

/** Same-origin fetch with the session cookie and, on writes, the CSRF header Spring Security expects. */
export async function api<T>(
  path: string,
  options: { method?: string; json?: unknown; form?: Record<string, string> } = {},
): Promise<T> {
  const headers: Record<string, string> = {};
  let body: BodyInit | undefined;
  if (options.json !== undefined) {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify(options.json);
  } else if (options.form) {
    body = new URLSearchParams(options.form);
  }
  const method = options.method ?? (body ? "POST" : "GET");
  let token = csrfToken();
  if (method !== "GET" && !token) {
    // Logout deletes the CSRF cookie; any GET hands out a new one.
    await fetch("/actuator/health", { credentials: "same-origin" });
    token = csrfToken();
  }
  if (method !== "GET" && token) {
    headers["X-XSRF-TOKEN"] = token;
  }
  const res = await fetch(path, { method, headers, body, credentials: "same-origin" });
  if (!res.ok) {
    if (res.status === 401 && path !== LOGIN) window.dispatchEvent(new Event(UNAUTHORIZED));
    const error = (await res.json().catch(() => ({}))) as { error?: string; message?: string };
    throw new ApiError(res.status, error.error ?? "error", error.message ?? res.statusText);
  }
  return (res.status === 204 ? undefined : await res.json()) as T;
}
