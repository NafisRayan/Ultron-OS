import { Hint, SectionCard } from "@j/components/shared/kit";
import { Button } from "@j/components/ui/button";
import { readJson, useResource } from "../api";

type AuthBody = { connected?: boolean; error?: string };
type GmailState = "connected" | "disconnected" | "unconfigured" | "error";

const COPY: Record<GmailState | "loading", string> = {
  loading: "Checking…",
  connected: "Connected. __PRODUCT__ can read your inbox, and asks you before sending.",
  disconnected: "Not connected yet.",
  unconfigured: "Not set up. Open connections and add your Gmail address and an app password, or sign in with Google.",
  error: "Status unknown — check server logs.",
};

async function loadGmail(signal?: AbortSignal): Promise<GmailState> {
  const res = await fetch("/api/gmail/auth", { signal });
  const body = await readJson<AuthBody>(res);
  if (!res.ok) return body?.error?.includes("not configured") ? "unconfigured" : "error";
  return body?.connected ? "connected" : "disconnected";
}

export function useGmail(active: boolean) {
  const { state, data, reload } = useResource(loadGmail, active);
  return { connection: data ?? (state.status === "error" ? "error" : "loading"), reload } as const;
}

/** Google / Gmail OAuth connection status + connect button. */
export function GmailSection({ connection }: { connection: GmailState | "loading" }) {
  return (
    <SectionCard title="Gmail" description="Lets __PRODUCT__ read your inbox and prepare replies.">
      <Hint className="break-words">{COPY[connection]}</Hint>
      {connection !== "connected" && connection !== "loading" && (
        <Button asChild variant="secondary" className="self-start">
          <a href="#/control/connections">Open connections</a>
        </Button>
      )}
    </SectionCard>
  );
}
