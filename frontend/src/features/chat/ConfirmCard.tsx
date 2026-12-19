import { useState } from "react";
import { useTranslation } from "react-i18next";
import { Button } from "../../components/ui";
import { money } from "../../i18n";
import { api, ApiError, type Notice, type Proposal } from "../../lib/api";

/** The refund the agent proposed. Nothing is stored until the employee confirms here. */
export function ConfirmCard({
  proposal,
  onDone,
}: Readonly<{
  proposal: Proposal;
  onDone: (notice: Notice) => void;
}>) {
  const { t } = useTranslation();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);

  async function act(confirm: boolean) {
    setBusy(true);
    setError(false);
    try {
      if (confirm) {
        await api("/api/v1/refunds/confirm", { json: { proposalId: proposal.id } });
        onDone({ key: "refund.sent", order: proposal.orderNumber });
      } else {
        await api("/api/v1/refunds/proposal", { method: "DELETE" });
        onDone({ key: "refund.cancelled" });
      }
    } catch (err) {
      // 404: the proposal was replaced or lost on a restart; 409: the order got a pending refund meanwhile.
      // Either way this card can never be confirmed, so drop it and say why.
      if (err instanceof ApiError && (err.status === 404 || err.status === 409)) {
        onDone({ key: "refund.stale", failed: true });
        return;
      }
      setError(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section
      aria-labelledby="confirm-title"
      className="mx-auto mb-3 max-w-3xl rounded-2xl border border-accent bg-surface px-4 py-3 text-sm shadow-sm"
    >
      {/* One line in the same log style: label | order | amount | reason | actions. */}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <h2
          id="confirm-title"
          className="text-xs leading-5 font-medium tracking-wide text-accent uppercase"
        >
          {t("refund.pending")}
        </h2>
        <dl className="flex min-w-0 flex-1 flex-wrap items-baseline gap-x-4 gap-y-1">
          <dt className="sr-only">{t("refund.order")}</dt>
          <dd className="font-mono">{proposal.orderNumber}</dd>
          <dt className="sr-only">{t("refund.amount")}</dt>
          <dd className="font-mono font-medium">{money(proposal.amountCents)}</dd>
          <dt className="sr-only">{t("refund.reason")}</dt>
          <dd className="min-w-0 text-muted">{proposal.reason}</dd>
        </dl>
        <div className="flex gap-2">
          <Button variant="primary" disabled={busy} onClick={() => void act(true)}>
            {t("refund.confirm")}
          </Button>
          <Button disabled={busy} onClick={() => void act(false)}>
            {t("refund.cancel")}
          </Button>
        </div>
      </div>
      {error && (
        <p role="alert" className="mt-2 text-danger">
          {t("refund.error")}
        </p>
      )}
    </section>
  );
}
