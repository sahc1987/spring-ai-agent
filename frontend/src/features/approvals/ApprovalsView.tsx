import { CheckCircle2 } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Button, EmptyState, ErrorBanner, Spinner, StatusBadge } from "../../components/ui";
import { dateTime, money } from "../../i18n";
import { api, ApiError, type Notice, type Refund } from "../../lib/api";

// Below md the table becomes stacked cards through CSS, so there is one markup and table semantics stay.
const CELL = "block px-3 py-1 md:table-cell md:py-2 md:align-top";

export function ApprovalsView() {
  const { t } = useTranslation();
  const [refunds, setRefunds] = useState<Refund[]>();
  const [loadError, setLoadError] = useState(false);
  const [notes, setNotes] = useState<Record<number, string>>({});
  const [busy, setBusy] = useState<number>();
  const [notice, setNotice] = useState<Notice>();
  const [error, setError] = useState("");

  const load = useCallback(() => {
    api<Refund[]>("/api/v1/refunds/pending").then(
      (list) => {
        setRefunds(list);
        setLoadError(false);
      },
      () => setLoadError(true),
    );
  }, []);

  useEffect(load, [load]);

  async function decide(refund: Refund, approve: boolean) {
    setBusy(refund.id);
    setError("");
    try {
      const note = notes[refund.id]?.trim();
      await api(`/api/v1/refunds/${refund.id}/${approve ? "approve" : "deny"}`, {
        json: note ? { note } : {},
      });
      setRefunds((list) => list?.filter((r) => r.id !== refund.id));
      setNotice({
        key: approve ? "approvals.approved" : "approvals.denied",
        order: refund.orderNumber,
      });
    } catch (err) {
      if (err instanceof ApiError && (err.status === 404 || err.status === 409)) {
        // Another manager decided it first: the row is out of date, so drop it.
        setRefunds((list) => list?.filter((r) => r.id !== refund.id));
        setError(t("approvals.alreadyDecided", { order: refund.orderNumber }));
        return;
      }
      setError(t("approvals.error"));
    } finally {
      setBusy(undefined);
    }
  }

  return (
    <main className="flex-1 overflow-y-auto p-4">
      <h1 className="mb-4 text-xl font-medium">{t("approvals.title")}</h1>
      {notice && (
        <output className="block mb-3 text-sm text-success">
          {t(notice.key, { order: notice.order })}
        </output>
      )}
      {error && <ErrorBanner>{error}</ErrorBanner>}
      {loadError ? (
        <ErrorBanner onRetry={load}>{t("approvals.loadError")}</ErrorBanner>
      ) : !refunds ? (
        <Spinner label={t("app.loading")} />
      ) : refunds.length === 0 ? (
        <EmptyState icon={<CheckCircle2 size={20} aria-hidden />}>
          {t("approvals.empty")}
        </EmptyState>
      ) : (
        <table className="block w-full text-sm md:table md:border-collapse">
          <thead className="sr-only md:not-sr-only md:table-header-group md:bg-surface-muted">
            <tr>
              <th className="px-3 py-2 text-left font-medium">{t("refund.order")}</th>
              <th className="px-3 py-2 text-left font-medium">{t("refund.amount")}</th>
              <th className="px-3 py-2 text-left font-medium">{t("refund.reason")}</th>
              <th className="px-3 py-2 text-left font-medium">{t("approvals.requestedBy")}</th>
              <th className="px-3 py-2 text-left font-medium">{t("approvals.actions")}</th>
            </tr>
          </thead>
          <tbody className="flex flex-col gap-3 md:table-row-group">
            {refunds.map((r) => (
              <tr
                key={r.id}
                className="block rounded-lg border border-border bg-surface md:table-row md:rounded-none md:border-x-0"
              >
                <td className={CELL}>
                  <span className="font-mono">{r.orderNumber}</span>{" "}
                  <StatusBadge status={r.status} />
                </td>
                <td className={CELL}>{money(r.amountCents)}</td>
                <td className={CELL}>{r.reason}</td>
                <td className={CELL}>
                  {r.requestedBy}
                  <span className="block text-xs text-muted">{dateTime(r.createdAt)}</span>
                </td>
                <td className={CELL}>
                  <label className="sr-only" htmlFor={`note-${r.id}`}>
                    {t("approvals.note", { order: r.orderNumber })}
                  </label>
                  <input
                    id={`note-${r.id}`}
                    value={notes[r.id] ?? ""}
                    onChange={(e) => setNotes((n) => ({ ...n, [r.id]: e.target.value }))}
                    maxLength={500}
                    placeholder={t("approvals.notePlaceholder")}
                    className="mb-2 h-9 w-full rounded-md border border-border-strong bg-surface px-3 text-base md:w-56"
                  />
                  <div className="flex flex-wrap gap-2">
                    <Button
                      variant="primary"
                      disabled={busy === r.id}
                      onClick={() => void decide(r, true)}
                    >
                      {t("approvals.approve")}
                    </Button>
                    <Button disabled={busy === r.id} onClick={() => void decide(r, false)}>
                      {t("approvals.deny")}
                    </Button>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </main>
  );
}
