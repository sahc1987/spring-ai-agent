import { ArrowDown, CornerDownLeft, Menu, X } from "lucide-react";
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

// A transcript row: time | who | text. No bubbles, so it reads like a work log, not a chat app.
const ROW = "grid grid-cols-[4.5rem_4rem_minmax(0,1fr)] gap-x-3 py-2";
const CODE = "rounded bg-surface-muted px-1 font-mono";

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

export function ChatView() {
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
    setDrawerOpen(false);
    setConversationId(id);
    setMessages([]);
    setLoadError(false);
    api<ChatMessage[]>(`/api/v1/chat/sessions/${id}/messages`).then(setMessages, () =>
      setLoadError(true),
    );
  }

  function newChat() {
    setDrawerOpen(false);
    setConversationId(crypto.randomUUID());
    setMessages([]);
    setLoadError(false);
  }

  async function send(message: string, retryIndex?: number) {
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
        json: { conversationId, message },
      });
      setMessages((m) => [...m, { role: "agent", text: res.answer, at: new Date().toISOString() }]);
      setPending(res.pendingRefund);
      setAnnouncement(res.answer); // read once, when the reply is complete
      if (!atBottom.current) setShowNewMessages(true);
      if (messages.length === 0) loadSessions(); // a new chat now has a title
    } catch (err) {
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
                className="w-8 px-0"
                onClick={() => setDrawerOpen(false)}
              >
                <X size={20} aria-hidden />
              </Button>
            </div>
            {sidebar}
          </aside>
        </div>
      )}

      <section className="flex min-w-0 flex-1 flex-col bg-surface">
        <div className="flex items-center border-b border-border p-2 lg:hidden">
          <Button
            variant="ghost"
            aria-label={t("sessions.openMenu")}
            aria-expanded={drawerOpen}
            aria-controls="session-drawer"
            className="w-8 px-0"
            onClick={() => setDrawerOpen(true)}
          >
            <Menu size={20} aria-hidden />
          </Button>
        </div>

        <div
          ref={logRef}
          role="log"
          aria-label={t("chat.thread")}
          className="relative flex-1 overflow-y-auto p-4"
          onScroll={(e) => {
            const el = e.currentTarget;
            atBottom.current = el.scrollHeight - el.scrollTop - el.clientHeight < 40;
            if (atBottom.current) setShowNewMessages(false);
          }}
        >
          {loadError && (
            <ErrorBanner onRetry={() => open(conversationId)}>{t("chat.loadError")}</ErrorBanner>
          )}
          <ol className="mx-auto flex max-w-4xl flex-col">
            {messages.length === 0 && !loadError && (
              <li className={`${ROW} text-sm text-muted`}>
                <span className="col-start-3">{t("chat.empty")}</span>
              </li>
            )}
            {messages.map((m, i) => (
              <li
                key={`${m.at}-${i}`}
                className={`${ROW} ${m.role === "user" && i > 0 ? "mt-2 border-t border-border pt-4" : ""}`}
              >
                <time dateTime={m.at} className="font-mono text-xs leading-5 text-muted">
                  {time(m.at)}
                </time>
                <span
                  className={`text-xs leading-5 font-medium tracking-wide uppercase ${
                    m.role === "user" ? "text-muted" : "text-accent"
                  }`}
                >
                  {m.role === "user" ? t("chat.you") : t("chat.agent")}
                </span>
                <div className="min-w-0 text-sm">
                  {m.role === "user" ? (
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
                  {m.failed && (
                    <p className="mt-1 flex items-center gap-2 text-xs text-danger">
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
            ))}
            {sending && (
              <li className={ROW}>
                <span />
                <span className="text-xs leading-5 font-medium tracking-wide text-accent uppercase">
                  {t("chat.agent")}
                </span>
                <span className="flex items-center gap-2 text-sm text-muted">
                  {t("chat.thinking")}
                  <span aria-hidden className="flex gap-1">
                    {[0, 150, 300].map((delay) => (
                      <span
                        key={delay}
                        className="size-1 rounded-full bg-muted motion-safe:animate-pulse"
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
            <p role="status" className="mx-auto mb-2 max-w-4xl text-sm text-success">
              {t(notice.key, { order: notice.order })}
            </p>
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

        <form onSubmit={submit} className="border-t border-border px-4 py-3">
          <label htmlFor="chat-input" className="sr-only">
            {t("chat.inputLabel")}
          </label>
          {/* One command-style bar; the outline on the bar is the focus ring for the textarea. */}
          <div className="mx-auto flex max-w-4xl items-end gap-2 rounded-md border border-border-strong bg-surface pl-3 focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-accent">
            <span aria-hidden className="py-2 font-mono text-sm leading-5 text-accent">
              &gt;
            </span>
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
              variant="ghost"
              disabled={sending || !text.trim()}
              aria-label={t("chat.send")}
              className="w-9 px-0 text-accent"
            >
              <CornerDownLeft size={16} aria-hidden />
            </Button>
          </div>
          {text.length >= COUNTER_FROM && (
            <p id="chat-counter" className="mx-auto mt-1 max-w-4xl text-right text-xs text-muted">
              {t("chat.counter", { count: text.length, max: MAX })}
            </p>
          )}
        </form>
      </section>
    </div>
  );
}
