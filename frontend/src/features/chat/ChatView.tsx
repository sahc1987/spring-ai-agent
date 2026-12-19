import { ArrowDown, Bot, Menu, SendHorizontal, X } from "lucide-react";
import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type FormEvent,
  type KeyboardEvent,
} from "react";
import { useTranslation } from "react-i18next";
import Markdown from "react-markdown";
import remarkGfm from "remark-gfm";
import { Button, ErrorBanner } from "../../components/ui";
import { time } from "../../i18n";
import {
  api,
  ApiError,
  type ChatMessage,
  type Notice,
  type Proposal,
  type SessionSummary,
} from "../../lib/api";
import { ConfirmCard } from "./ConfirmCard";
import { SessionList } from "./SessionList";

const MAX = 2000;
const COUNTER_FROM = 1800;

interface Turn extends ChatMessage {
  failed?: "error" | "rateLimited";
}

// Agent on the left in a white bubble, the user on the right in a yellow one, each with an avatar.
const AVATAR =
  "flex size-8 shrink-0 items-center justify-center rounded-full text-xs font-medium shadow-sm";
const BUBBLE = "min-w-0 rounded-2xl px-4 py-2.5 text-sm wrap-anywhere shadow-sm";
const AGENT_BUBBLE = `${BUBBLE} rounded-bl-sm border border-border bg-surface`;
const USER_BUBBLE = `${BUBBLE} rounded-br-sm bg-user-bubble text-on-user-bubble`;
const CODE = "rounded bg-surface-muted px-1 font-mono text-text";

function AgentAvatar() {
  return (
    <span aria-hidden className={`${AVATAR} bg-accent-bg text-accent ring-1 ring-border`}>
      <Bot size={18} />
    </span>
  );
}

/** "Demo Employee" → "DE". */
const initials = (name: string) =>
  name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((word) => word[0]?.toUpperCase())
    .join("");

// Agent replies are Markdown: lists, tables, bold. react-markdown never renders raw HTML (skipHtml drops it).
const MARKDOWN = `[&_p]:my-1 [&_p:first-child]:mt-0 [&_ul]:list-disc [&_ul]:pl-5 [&_ol]:list-decimal [&_ol]:pl-5 [&_table]:my-2 [&_th]:border [&_th]:border-border [&_th]:px-2 [&_th]:text-left [&_td]:border [&_td]:border-border [&_td]:px-2 [&_a]:text-accent [&_a]:underline [&_code]:rounded [&_code]:bg-surface-muted [&_code]:px-1 [&_code]:font-mono`;

/** Order numbers stand out in monospace, in the agent's Markdown and in the user's plain text. */
const ORDER = /\b(ORD-\d{4,6})\b/gi;
const markOrders = (text: string) => text.replace(ORDER, "`$1`");
function OrderNumbers({ text }: { text: string }) {
  // split() with a capture group puts the matches at the odd indexes
  return text.split(ORDER).map((part, i) =>
    i % 2 ? (
      <code key={i} className={CODE}>
        {part}
      </code>
    ) : (
      part
    ),
  );
}

export function ChatView({ userName }: Readonly<{ userName: string }>) {
  const { t } = useTranslation();
  const [sessions, setSessions] = useState<SessionSummary[]>();
  const [sessionsError, setSessionsError] = useState(false);
  const [conversationId, setConversationId] = useState<string>(() => crypto.randomUUID());
  const [messages, setMessages] = useState<Turn[]>([]);
  const [loadError, setLoadError] = useState(false);
  const [text, setText] = useState("");
  const [sending, setSending] = useState(false);
  const [pending, setPending] = useState<Proposal | null>(null);
  const [notice, setNotice] = useState<Notice>();
  const [announcement, setAnnouncement] = useState("");
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [showNewMessages, setShowNewMessages] = useState(false);
  const logRef = useRef<HTMLDivElement>(null);
  const atBottom = useRef(true);
  // The chat on screen. A reply or history that arrives after the user switched chats belongs to another one.
  const shown = useRef(conversationId);

  function show(id: string) {
    shown.current = id;
    setDrawerOpen(false);
    setConversationId(id);
    setMessages([]);
    setLoadError(false);
  }

  const loadSessions = useCallback(() => {
    api<SessionSummary[]>("/api/v1/chat/sessions").then(
      (list) => {
        setSessions(list);
        setSessionsError(false);
      },
      () => setSessionsError(true),
    );
  }, []);

  useEffect(() => {
    loadSessions();
    // The open proposal survives a reload, so show its card again (404 = none).
    api<Proposal>("/api/v1/chat/pending-refund").then(setPending, () => setPending(null));
  }, [loadSessions]);

  // Escape closes the drawer.
  useEffect(() => {
    if (!drawerOpen) return;
    const close = (e: globalThis.KeyboardEvent) => e.key === "Escape" && setDrawerOpen(false);
    document.addEventListener("keydown", close);
    return () => document.removeEventListener("keydown", close);
  }, [drawerOpen]);

  // Follow new messages only when the user is already at the bottom.
  useLayoutEffect(() => {
    const log = logRef.current;
    if (log && atBottom.current) log.scrollTop = log.scrollHeight;
  }, [messages, sending]);

  function scrollToEnd() {
    const log = logRef.current;
    if (log) log.scrollTop = log.scrollHeight;
    atBottom.current = true;
    setShowNewMessages(false);
  }

  function open(id: string) {
    show(id);
    api<ChatMessage[]>(`/api/v1/chat/sessions/${id}/messages`).then(
      (list) => shown.current === id && setMessages(list),
      () => shown.current === id && setLoadError(true),
    );
  }

  const newChat = () => show(crypto.randomUUID());

  async function send(message: string, retryIndex?: number) {
    const id = conversationId;
    setSending(true);
    if (retryIndex === undefined) {
      setMessages((m) => [...m, { role: "user", text: message, at: new Date().toISOString() }]);
    } else {
      setMessages((m) =>
        m.map((turn, i) => (i === retryIndex ? { ...turn, failed: undefined } : turn)),
      );
    }
    try {
      const res = await api<{ answer: string; pendingRefund: Proposal | null }>("/api/v1/chat", {
        json: { conversationId: id, message },
      });
      setPending(res.pendingRefund); // per user, not per chat
      if (shown.current !== id) {
        loadSessions(); // the server kept the reply in its own chat; the list may have a new title
        return;
      }
      setMessages((m) => [...m, { role: "agent", text: res.answer, at: new Date().toISOString() }]);
      setAnnouncement(res.answer); // read once, when the reply is complete
      if (!atBottom.current) setShowNewMessages(true);
      if (messages.length === 0) loadSessions(); // a new chat now has a title
    } catch (err) {
      if (shown.current !== id) return; // the failed message isn't on screen any more
      const failed = err instanceof ApiError && err.status === 429 ? "rateLimited" : "error";
      setMessages((m) => {
        const index = retryIndex ?? m.length - 1;
        return m.map((turn, i) => (i === index ? { ...turn, failed } : turn));
      });
    } finally {
      setSending(false);
    }
  }

  function submit(e?: FormEvent) {
    e?.preventDefault();
    const message = text.trim();
    if (!message || sending) return; // the box stays editable, but one message at a time
    setText("");
    void send(message);
  }

  function onKeyDown(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      submit();
    }
  }

  const sidebar = (
    <SessionList
      sessions={sessions}
      error={sessionsError}
      current={conversationId}
      onOpen={open}
      onNew={newChat}
      onRetry={loadSessions}
    />
  );

  return (
    <div className="flex min-h-0 flex-1">
      <aside className="hidden w-72 shrink-0 border-r border-border bg-surface lg:block">
        {sidebar}
      </aside>
      {drawerOpen && (
        <div className="fixed inset-0 z-20 lg:hidden">
          <button
            type="button"
            aria-label={t("sessions.closeMenu")}
            className="absolute inset-0 bg-black/40"
            onClick={() => setDrawerOpen(false)}
          />
          <aside
            id="session-drawer"
            className="absolute inset-y-0 left-0 w-72 border-r border-border bg-surface"
          >
            <div className="flex justify-end p-2">
              <Button
                variant="ghost"
                aria-label={t("sessions.closeMenu")}
                className="w-8 px-0!"
                onClick={() => setDrawerOpen(false)}
              >
                <X size={20} aria-hidden />
              </Button>
            </div>
            {sidebar}
          </aside>
        </div>
      )}

      <main className="flex min-w-0 flex-1 flex-col bg-accent-bg/40">
        <div className="px-4 pt-4">
          <div className="mx-auto flex max-w-3xl items-center gap-3 rounded-2xl border border-border bg-surface px-3 py-2.5 shadow-sm">
            <Button
              variant="ghost"
              aria-label={t("sessions.openMenu")}
              aria-expanded={drawerOpen}
              aria-controls="session-drawer"
              className="w-8 shrink-0 px-0! lg:hidden"
              onClick={() => setDrawerOpen(true)}
            >
              <Menu size={20} aria-hidden />
            </Button>
            <span className="relative">
              <span aria-hidden className={`${AVATAR} size-10 bg-accent-bg text-accent`}>
                <Bot size={22} />
              </span>
              <span
                aria-hidden
                className="absolute right-0 bottom-0 size-2.5 rounded-full bg-success ring-2 ring-surface"
              />
            </span>
            <div className="min-w-0">
              <h1 className="font-medium">{t("app.title")}</h1>
              <p className="truncate text-xs text-muted">{t("chat.subtitle")}</p>
            </div>
          </div>
        </div>

        <div
          ref={logRef}
          role="log"
          aria-label={t("chat.thread")}
          className="relative flex-1 overflow-y-auto px-4 py-5"
          onScroll={(e) => {
            const el = e.currentTarget;
            atBottom.current = el.scrollHeight - el.scrollTop - el.clientHeight < 40;
            if (atBottom.current) setShowNewMessages(false);
          }}
        >
          {loadError && (
            <ErrorBanner onRetry={() => open(conversationId)}>{t("chat.loadError")}</ErrorBanner>
          )}
          <ol className="mx-auto flex max-w-3xl flex-col gap-4">
            {messages.length === 0 && !loadError && (
              <li className="flex items-start gap-2">
                <AgentAvatar />
                <p className={`${AGENT_BUBBLE} text-muted`}>{t("chat.empty")}</p>
              </li>
            )}
            {messages.map((m, i) => {
              const user = m.role === "user";
              return (
                <li
                  key={`${m.at}-${i}`}
                  className={`flex items-start gap-2 ${user ? "flex-row-reverse" : ""}`}
                >
                  {user ? (
                    <span aria-hidden className={`${AVATAR} bg-user-bubble text-on-user-bubble`}>
                      {initials(userName)}
                    </span>
                  ) : (
                    <AgentAvatar />
                  )}
                  <div
                    className={`flex max-w-[85%] min-w-0 flex-col gap-1 ${user ? "items-end" : "items-start"}`}
                  >
                    <div className={user ? USER_BUBBLE : AGENT_BUBBLE}>
                      {/* Avatars are decorative, so screen readers get who said it here. */}
                      <span className="sr-only">{user ? t("chat.you") : t("chat.agent")}</span>
                      {user ? (
                        <p className="whitespace-pre-wrap">
                          <OrderNumbers text={m.text} />
                        </p>
                      ) : (
                        <div className={MARKDOWN}>
                          <Markdown remarkPlugins={[remarkGfm]} skipHtml>
                            {markOrders(m.text)}
                          </Markdown>
                        </div>
                      )}
                    </div>
                    <time dateTime={m.at} className="px-1 text-xs text-muted">
                      {time(m.at)}
                    </time>
                    {m.failed && (
                      <p className="flex items-center gap-2 text-xs text-danger">
                        {t(m.failed === "rateLimited" ? "chat.rateLimited" : "chat.error")}
                        {!sending && (
                          <Button className="h-8" onClick={() => void send(m.text, i)}>
                            {t("chat.retry")}
                          </Button>
                        )}
                      </p>
                    )}
                  </div>
                </li>
              );
            })}
            {sending && (
              <li className="flex items-start gap-2">
                <AgentAvatar />
                <span className={`${AGENT_BUBBLE} flex items-center gap-2 text-muted`}>
                  <span className="sr-only">{t("chat.thinking")}</span>
                  <span aria-hidden className="flex gap-1 py-1.5">
                    {[0, 150, 300].map((delay) => (
                      <span
                        key={delay}
                        className="size-1.5 rounded-full bg-muted motion-safe:animate-bounce"
                        style={{ animationDelay: `${delay}ms` }}
                      />
                    ))}
                  </span>
                </span>
              </li>
            )}
          </ol>
        </div>
        <div aria-live="polite" className="sr-only">
          {announcement}
        </div>

        {showNewMessages && (
          <div className="flex justify-center p-2">
            <Button onClick={scrollToEnd}>
              <ArrowDown size={16} aria-hidden />
              {t("chat.newMessages")}
            </Button>
          </div>
        )}
        <div className="px-4">
          {notice && (
            <output
              className={`block mx-auto mb-2 max-w-3xl text-sm ${notice.failed ? "text-danger" : "text-success"}`}
            >
              {t(notice.key, { order: notice.order })}
            </output>
          )}
          {pending && (
            <ConfirmCard
              proposal={pending}
              onDone={(done) => {
                setPending(null);
                setNotice(done);
              }}
            />
          )}
        </div>

        <form onSubmit={submit} className="px-4 pt-1 pb-4">
          <label htmlFor="chat-input" className="sr-only">
            {t("chat.inputLabel")}
          </label>
          {/* A rounded bar with a round send button; the outline on the bar is the textarea's focus ring. */}
          <div className="mx-auto flex max-w-3xl items-end gap-2 rounded-3xl border border-border-strong bg-surface py-1.5 pr-1.5 pl-4 shadow-sm focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-accent">
            <textarea
              id="chat-input"
              value={text}
              onChange={(e) => setText(e.target.value)}
              onKeyDown={onKeyDown}
              maxLength={MAX}
              rows={1}
              placeholder={t("chat.placeholder")}
              aria-describedby={text.length >= COUNTER_FROM ? "chat-counter" : undefined}
              className="max-h-40 min-h-9 flex-1 resize-none bg-transparent py-2 text-base field-sizing-content focus-visible:outline-none"
            />
            <Button
              type="submit"
              variant="primary"
              disabled={sending || !text.trim()}
              aria-label={t("chat.send")}
              className="size-9 shrink-0 rounded-full! px-0!"
            >
              <SendHorizontal size={18} aria-hidden />
            </Button>
          </div>
          {text.length >= COUNTER_FROM && (
            <p id="chat-counter" className="mx-auto mt-1 max-w-3xl text-right text-xs text-muted">
              {t("chat.counter", { count: text.length, max: MAX })}
            </p>
          )}
        </form>
      </main>
    </div>
  );
}
