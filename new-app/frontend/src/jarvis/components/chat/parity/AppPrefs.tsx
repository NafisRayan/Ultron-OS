import { useEffect } from "react";
import { applyLang } from "@j/lib/i18n";

/** Applies the saved interface language and follows changes to it. */
export function AppPrefs() {
  useEffect(() => {
    fetch("/api/settings")
      .then((r) => (r.ok ? r.json() : null))
      .then((s: { uiLanguage?: string } | null) => {
        if (!s?.uiLanguage) return;
        applyLang(s.uiLanguage);
        window.dispatchEvent(new CustomEvent("jarvis:lang", { detail: s.uiLanguage }));
      })
      .catch(() => {});
    const onLang = (e: Event) => applyLang(String((e as CustomEvent).detail));
    window.addEventListener("jarvis:lang", onLang);
    return () => window.removeEventListener("jarvis:lang", onLang);
  }, []);
  return null;
}
