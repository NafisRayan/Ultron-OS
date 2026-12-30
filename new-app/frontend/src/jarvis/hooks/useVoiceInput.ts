import { useCallback, useEffect, useMemo, useState } from "react";
import { useSpeechInput } from "./useSpeechInput";
import { useWhisper } from "./useWhisper";

export type VoicePhase = "idle" | "listening" | "transcribing";
type Engine = "local" | "browser";

const NO_LOCAL =
  "Speech recognition on this PC is not available. Add a free Groq key, or choose the browser engine, in Settings → Voice input.";

/** Voice input. The default engine records here and transcribes on the server,
 * so speech stays on this PC. The browser engine is faster to start but sends
 * audio to Microsoft or Google, so it is only used when chosen in Settings. */
export function useVoiceInput(onTranscript: (text: string) => void, opts: { cloudStt: boolean }) {
  const [engine, setEngine] = useState<Engine>("local");
  const [notice, setNotice] = useState("");
  const native = useSpeechInput(onTranscript);
  const server = useWhisper(onTranscript);

  useEffect(() => {
    const apply = (s: { sttEngine?: Engine } | null) => {
      if (s?.sttEngine) setEngine(s.sttEngine);
    };
    fetch("/api/settings")
      .then((r) => (r.ok ? r.json() : null))
      .then(apply)
      .catch(() => {});
    const onSettings = (e: Event) => apply((e as CustomEvent).detail);
    addEventListener("jarvis:settings", onSettings);
    return () => removeEventListener("jarvis:settings", onSettings);
  }, []);

  const browser = engine === "browser";
  const { start: nativeStart, stop: nativeStop, clearError: nativeClear } = native;
  const { start: serverStart, stop: serverStop, clearError: serverClear } = server;

  const start = useCallback(() => {
    setNotice("");
    if (browser) nativeStart();
    else if (opts.cloudStt) serverStart();
    else setNotice(NO_LOCAL);
  }, [browser, nativeStart, opts.cloudStt, serverStart]);

  const stop = useCallback(() => {
    nativeStop();
    serverStop();
  }, [nativeStop, serverStop]);

  const phase: VoicePhase = useMemo(() => {
    if (browser) return native.listening ? "listening" : "idle";
    return server.phase === "recording" ? "listening" : server.phase;
  }, [browser, native.listening, server.phase]);

  const clearError = useCallback(() => {
    setNotice("");
    nativeClear();
    serverClear();
  }, [nativeClear, serverClear]);

  return {
    listening: phase === "listening",
    supported: true,
    interim: browser ? native.interim : "",
    error: notice || (browser ? native.error : server.error),
    errorCode: browser ? native.errorCode : "",
    phase,
    start,
    stop,
    clearError,
  };
}
