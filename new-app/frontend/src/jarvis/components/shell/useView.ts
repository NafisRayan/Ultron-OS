import { useCallback, useSyncExternalStore } from "react";

export type AppView = "tools" | "chat" | "ultron" | "control" | "data" | "settings";

const VIEWS: readonly AppView[] = ["tools", "chat", "ultron", "control", "data", "settings"];

export const NAV_VIEWS: ReadonlyArray<{ id: AppView; label: string }> = [
  { id: "tools", label: "Tools" },
  { id: "chat", label: "Chat" },
  { id: "ultron", label: "Voice" },
  { id: "control", label: "Control" },
  // Data and Settings are reachable from the header links, not the pill.
];

export function parseView(hash: string): AppView {
  const name = hash.replace(/^#\/?/, "").split(/[?/]/)[0];
  return VIEWS.find((v) => v === name) ?? "tools";
}

function subscribe(onChange: () => void) {
  addEventListener("hashchange", onChange);
  return () => removeEventListener("hashchange", onChange);
}

/** The part after the view name, for example "agents" in `#/control/agents`. */
export function useSubView(): string {
  return useSyncExternalStore(subscribe, () => location.hash.replace(/^#\/?/, "").split(/[?/]/)[1] ?? "");
}

/** Active view, kept in the URL hash so views are linkable and the back button
 * works, without remounting the chat or the WebGL grid. */
export function useView(): [AppView, (view: AppView) => void] {
  const view = useSyncExternalStore(subscribe, () => parseView(location.hash), () => "tools" as const);
  const setView = useCallback((next: AppView) => {
    location.hash = `#/${next}`;
  }, []);
  return [view, setView];
}
