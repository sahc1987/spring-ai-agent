import i18n from "i18next";
import { initReactI18next } from "react-i18next";
import en from "./en.json";
import es from "./es.json";

export const LANGUAGES = ["en", "es"] as const;
const saved = localStorage.getItem("lang");
const initial =
  saved === "en" || saved === "es" ? saved : navigator.language.startsWith("es") ? "es" : "en";

void i18n.use(initReactI18next).init({
  resources: { en: { translation: en }, es: { translation: es } },
  lng: initial,
  fallbackLng: "en",
  interpolation: { escapeValue: false }, // React escapes
});

document.documentElement.lang = initial;
i18n.on("languageChanged", (lng) => {
  localStorage.setItem("lang", lng);
  document.documentElement.lang = lng;
});

/** Money and dates follow the UI language (USD). */
export const money = (cents: number) =>
  new Intl.NumberFormat(i18n.language, { style: "currency", currency: "USD" }).format(cents / 100);
export const dateTime = (iso: string) =>
  new Intl.DateTimeFormat(i18n.language, { dateStyle: "medium", timeStyle: "short" }).format(
    new Date(iso),
  );
export const shortDate = (iso: string) =>
  new Intl.DateTimeFormat(i18n.language, { month: "short", day: "numeric" }).format(new Date(iso));
export const time = (iso: string) =>
  new Intl.DateTimeFormat(i18n.language, { timeStyle: "short" }).format(new Date(iso));

export default i18n;
