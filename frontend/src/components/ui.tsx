import { CircleAlert, Loader2 } from "lucide-react";
import type { ButtonHTMLAttributes, ReactNode } from "react";
import { useTranslation } from "react-i18next";

const VARIANTS = {
  primary: "bg-accent text-on-accent border border-accent",
  secondary: "bg-surface text-text border border-border-strong",
  ghost: "text-text border border-transparent hover:bg-surface-muted",
};

/** Primary: accent fill; secondary: outlined; ghost: text only. 36 px tall (24 px minimum target). */
export function Button({
  variant = "secondary",
  className = "",
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: keyof typeof VARIANTS }) {
  return (
    <button
      type="button"
      className={`inline-flex h-9 items-center aria-[current=page]:bg-surface-muted justify-center gap-2 rounded-md px-3 text-sm font-medium transition-colors duration-150 ease-out disabled:cursor-not-allowed disabled:opacity-60 ${VARIANTS[variant]} ${className}`}
      {...props}
    />
  );
}

export function Spinner({ label }: { label: string }) {
  return (
    <p role="status" className="flex items-center gap-2 p-4 text-sm text-muted">
      <Loader2 size={16} aria-hidden className="motion-safe:animate-spin" />
      {label}
    </p>
  );
}

export function ErrorBanner({ children, onRetry }: { children: ReactNode; onRetry?: () => void }) {
  const { t } = useTranslation();
  return (
    <div
      role="alert"
      className="m-4 flex items-center gap-3 rounded-lg border border-danger p-3 text-sm text-danger"
    >
      <CircleAlert size={16} aria-hidden />
      <span className="flex-1">{children}</span>
      {onRetry && <Button onClick={onRetry}>{t("common.retry")}</Button>}
    </div>
  );
}

export function EmptyState({ icon, children }: { icon: ReactNode; children: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 p-8 text-center text-sm text-muted">
      {icon}
      {children}
    </div>
  );
}

const TONES = {
  PENDING: "text-warning border-warning",
  APPROVED: "text-success border-success",
  DENIED: "text-danger border-danger",
};

/** Status is text plus color, never color alone. */
export function StatusBadge({ status }: { status: keyof typeof TONES }) {
  const { t } = useTranslation();
  return (
    <span className={`inline-block rounded-full border px-2 text-xs leading-5 ${TONES[status]}`}>
      {t(`status.${status}`)}
    </span>
  );
}
