import { Plus } from "lucide-react";
import { useTranslation } from "react-i18next";
import { Button, ErrorBanner, Spinner } from "../../components/ui";
import { shortDate, time } from "../../i18n";
import type { SessionSummary } from "../../lib/api";

/** Today's chats, then the rest; the list already comes most recent first. */
function groups(sessions: SessionSummary[]): ["today" | "earlier", SessionSummary[]][] {
  const today = new Date().toDateString();
  const isToday = (s: SessionSummary) => new Date(s.createdAt).toDateString() === today;
  return (
    [
      ["today", sessions.filter(isToday)],
      ["earlier", sessions.filter((s) => !isToday(s))],
    ] as ["today" | "earlier", SessionSummary[]][]
  ).filter(([, items]) => items.length > 0);
}

export function SessionList({
  sessions,
  error,
  current,
  onOpen,
  onNew,
  onRetry,
}: {
  sessions: SessionSummary[] | undefined;
  error: boolean;
  current: string;
  onOpen: (conversationId: string) => void;
  onNew: () => void;
  onRetry: () => void;
}) {
  const { t } = useTranslation();
  return (
    <nav aria-label={t("sessions.title")} className="flex h-full flex-col gap-2 p-3">
      <Button onClick={onNew} className="shrink-0">
        <Plus size={16} aria-hidden />
        {t("sessions.new")}
      </Button>
      {error ? (
        <ErrorBanner onRetry={onRetry}>{t("sessions.loadError")}</ErrorBanner>
      ) : !sessions ? (
        <Spinner label={t("app.loading")} />
      ) : sessions.length === 0 ? (
        <p className="px-1 pt-2 text-sm text-muted">{t("sessions.empty")}</p>
      ) : (
        <div className="flex flex-col gap-4 overflow-y-auto pt-2">
          {groups(sessions).map(([group, items]) => (
            <section key={group} aria-labelledby={`sessions-${group}`}>
              <h2
                id={`sessions-${group}`}
                className="px-2 pb-1 text-xs font-medium tracking-wide text-muted uppercase"
              >
                {t(`sessions.${group}`)}
              </h2>
              <ul className="flex flex-col">
                {items.map((s) => (
                  <li key={s.conversationId}>
                    <button
                      type="button"
                      onClick={() => onOpen(s.conversationId)}
                      aria-current={s.conversationId === current ? "page" : undefined}
                      className="flex w-full items-baseline gap-2 border-l-2 border-transparent px-2 py-2 text-left text-sm hover:bg-surface-muted aria-[current=page]:border-accent aria-[current=page]:bg-surface-muted aria-[current=page]:font-medium"
                    >
                      <span className="min-w-0 flex-1 truncate">
                        {s.title || t("sessions.untitled")}
                      </span>
                      <span className="shrink-0 font-mono text-xs text-muted">
                        {group === "today" ? time(s.createdAt) : shortDate(s.createdAt)}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          ))}
        </div>
      )}
    </nav>
  );
}
