import { Component, StrictMode, useEffect, useState, type ReactNode } from "react";
import { createRoot } from "react-dom/client";
import "@fontsource-variable/mona-sans/index.css";
import "@fontsource/ibm-plex-mono/400.css";
import "@fontsource/ibm-plex-mono/500.css";
import "@fontsource/ibm-plex-mono/600.css";
import "./jarvis.css";
import { AppShell } from "@j/components/shell/AppShell";
import { AppPrefs } from "@j/components/chat/parity/AppPrefs";
import { ConfirmProvider } from "@j/components/shared/confirm";
import { Button } from "@j/components/ui/button";
import { Toaster } from "@j/components/ui/sonner";
import { TooltipProvider } from "@j/components/ui/tooltip";
import type { ChatBootstrap } from "@j/lib/types";
import { connect } from "./api-base";

function Message({ title, body, onRetry }: { title: string; body: string; onRetry?: () => void }) {
  return (
    <main className="grid min-h-dvh place-content-center justify-items-center gap-4 px-6 text-center">
      <h1 className="font-display text-3xl font-medium">{title}</h1>
      <p className="max-w-md text-muted-foreground">{body}</p>
      {onRetry && <Button onClick={onRetry}>Try again</Button>}
    </main>
  );
}

class Boundary extends Component<{ children: ReactNode }, { error: Error | null }> {
  state = { error: null as Error | null };
  static getDerivedStateFromError(error: Error) {
    return { error };
  }
  render() {
    if (!this.state.error) return this.props.children;
    return <Message title="Something broke" body={this.state.error.message} onRetry={() => location.reload()} />;
  }
}

/** Loads the chat history and settings, then shows the app. */
function Root() {
  const [boot, setBoot] = useState<ChatBootstrap | "error" | null>(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let cancelled = false;
    fetch("/api/bootstrap")
      .then((r) => (r.ok ? (r.json() as Promise<ChatBootstrap>) : Promise.reject(new Error(String(r.status)))))
      .then((b) => !cancelled && setBoot(b))
      .catch(() => !cancelled && setBoot("error"));
    return () => {
      cancelled = true;
    };
  }, [attempt]);
  if (boot === "error") {
    return (
      <Message
        title="__PRODUCT__ is not running"
        body="The server on this PC did not answer. Start it, then try again."
        onRetry={() => {
          setBoot(null);
          setAttempt((n) => n + 1);
        }}
      />
    );
  }
  return boot ? <AppShell bootstrap={boot} /> : null;
}

void connect().then((linked) => {
  if (!linked) {
    location.replace("/ultron.html");
    return;
  }
  createRoot(document.getElementById("root")!).render(
    <StrictMode>
      <Boundary>
        <TooltipProvider>
          <ConfirmProvider>
            <Root />
          </ConfirmProvider>
        </TooltipProvider>
        <Toaster />
        <AppPrefs />
      </Boundary>
    </StrictMode>,
  );
});
