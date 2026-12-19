import { LogOut } from "lucide-react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Button, Spinner } from "./components/ui";
import { ApprovalsView } from "./features/approvals/ApprovalsView";
import { LoginForm } from "./features/auth/LoginForm";
import { ChatView } from "./features/chat/ChatView";
import { LANGUAGES } from "./i18n";
import { api, UNAUTHORIZED, type Me } from "./lib/api";

const THEMES = ["system", "light", "dark"] as const;
type Theme = (typeof THEMES)[number];
/** Only a known theme is ever stored or applied; anything else falls back to system. */
const toTheme = (value: string | null): Theme =>
  THEMES.find((theme) => theme === value) ?? "system";

/** System removes data-theme, so the CSS follows prefers-color-scheme. */
function applyTheme(theme: Theme) {
  if (theme === "system") document.documentElement.removeAttribute("data-theme");
  else document.documentElement.dataset.theme = theme;
  localStorage.setItem("theme", theme);
}

const SELECT = "h-8 rounded-md border border-border-strong bg-surface px-2 text-sm";

export function App() {
  const { t, i18n } = useTranslation();
  const [me, setMe] = useState<Me | null>();
  const [view, setView] = useState<"chat" | "approvals">("chat");
  const [theme, setTheme] = useState(() => toTheme(localStorage.getItem("theme")));

  useEffect(() => applyTheme(theme), [theme]);
  useEffect(() => {
    api<Me>("/api/v1/auth/me").then(setMe, () => setMe(null)); // 401 = show the login form
  }, []);
  // The session expired while the app was open: back to the login form instead of errors everywhere.
  useEffect(() => {
    const expired = () => {
      setMe(null);
      setView("chat");
    };
    window.addEventListener(UNAUTHORIZED, expired);
    return () => window.removeEventListener(UNAUTHORIZED, expired);
  }, []);

  async function logout() {
    await api("/api/v1/auth/logout", { method: "POST" }).catch(() => undefined);
    setMe(null);
    setView("chat");
  }

  const prefs = (
    <div className="flex items-center gap-2">
      <label className="sr-only" htmlFor="language">
        {t("prefs.language")}
      </label>
      <select
        id="language"
        className={SELECT}
        value={i18n.language}
        onChange={(e) => void i18n.changeLanguage(e.target.value)}
      >
        {LANGUAGES.map((lng) => (
          <option key={lng} value={lng}>
            {lng === "en" ? "English" : "Español"}
          </option>
        ))}
      </select>
      <label className="sr-only" htmlFor="theme">
        {t("prefs.theme")}
      </label>
      <select
        id="theme"
        className={SELECT}
        value={theme}
        onChange={(e) => setTheme(toTheme(e.target.value))}
      >
        {THEMES.map((option) => (
          <option key={option} value={option}>
            {t(`prefs.${option}`)}
          </option>
        ))}
      </select>
    </div>
  );

  if (me === undefined) return <Spinner label={t("app.loading")} />;
  if (me === null) {
    return (
      <>
        <div className="fixed top-3 right-3">{prefs}</div>
        <LoginForm onLogin={setMe} />
      </>
    );
  }

  return (
    <div className="flex h-dvh flex-col">
      <header className="flex flex-wrap items-center gap-3 border-b border-border bg-surface px-4 py-2">
        <span className="text-lg font-medium">{t("app.title")}</span>
        <nav aria-label={t("nav.main")} className="flex gap-1">
          <Button
            variant="ghost"
            aria-current={view === "chat" ? "page" : undefined}
            onClick={() => setView("chat")}
          >
            {t("nav.chat")}
          </Button>
          {me.role === "MANAGER" && (
            <Button
              variant="ghost"
              aria-current={view === "approvals" ? "page" : undefined}
              onClick={() => setView("approvals")}
            >
              {t("nav.approvals")}
            </Button>
          )}
        </nav>
        <div className="ml-auto flex items-center gap-3">
          {prefs}
          <span className="text-sm text-muted">
            {t("auth.signedInAs", { name: me.displayName })}
          </span>
          <Button variant="ghost" onClick={() => void logout()}>
            <LogOut size={20} aria-hidden />
            {t("auth.logout")}
          </Button>
        </div>
      </header>
      {view === "approvals" ? <ApprovalsView /> : <ChatView userName={me.displayName} />}
    </div>
  );
}
