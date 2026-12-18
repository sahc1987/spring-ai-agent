import { useRef, useState, type FormEvent } from "react";
import { useTranslation } from "react-i18next";
import { Button } from "../../components/ui";
import { api, ApiError, type Me } from "../../lib/api";

const KNOWN_ERRORS = ["bad_credentials", "locked", "too_many_requests"];

export function LoginForm({ onLogin }: { onLogin: (me: Me) => void }) {
  const { t } = useTranslation();
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);
  const errorRef = useRef<HTMLParagraphElement>(null);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    setBusy(true);
    try {
      await api("/api/v1/auth/login", {
        form: { username: String(data.get("username")), password: String(data.get("password")) },
      });
      onLogin(await api<Me>("/api/v1/auth/me"));
    } catch (err) {
      const code = err instanceof ApiError && KNOWN_ERRORS.includes(err.code) ? err.code : "error";
      setError(t(`auth.${code}`));
      // Move focus to the error after a failed attempt (DESIGN_SYSTEM.md, LoginForm).
      requestAnimationFrame(() => errorRef.current?.focus());
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="flex min-h-screen items-center justify-center p-4">
      <form
        onSubmit={submit}
        className="flex w-full max-w-sm flex-col gap-4 rounded-lg border border-border bg-surface p-6"
      >
        <h1 className="text-xl font-medium">{t("app.title")}</h1>
        <h2 className="text-lg font-medium">{t("auth.title")}</h2>
        <label className="flex flex-col gap-1 text-base">
          {t("auth.username")}
          <input
            name="username"
            autoComplete="username"
            required
            aria-describedby={error ? "login-error" : undefined}
            className="h-9 rounded-md border border-border-strong bg-surface px-3"
          />
        </label>
        <label className="flex flex-col gap-1 text-base">
          {t("auth.password")}
          <input
            name="password"
            type="password"
            autoComplete="current-password"
            required
            aria-describedby={error ? "login-error" : undefined}
            className="h-9 rounded-md border border-border-strong bg-surface px-3"
          />
        </label>
        <Button type="submit" variant="primary" disabled={busy}>
          {t("auth.submit")}
        </Button>
        {error && (
          <p
            id="login-error"
            ref={errorRef}
            role="alert"
            tabIndex={-1}
            className="text-sm text-danger"
          >
            {error}
          </p>
        )}
      </form>
    </main>
  );
}
