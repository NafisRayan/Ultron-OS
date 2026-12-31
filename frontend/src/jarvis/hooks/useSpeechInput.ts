import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";

type RecognitionResult = {
  isFinal: boolean;
  0: { transcript: string };
  length: number;
};

type SpeechRecognitionLike = {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  start: () => void;
  stop: () => void;
  onresult: ((event: { results: ArrayLike<RecognitionResult> }) => void) | null;
  onend: (() => void) | null;
  onerror: ((event: { error?: string }) => void) | null;
};

function hasWebSpeech(): boolean {
  return "SpeechRecognition" in window || "webkitSpeechRecognition" in window;
}

const noopSubscribe = () => () => {};

/** BCP-47 tag for the STT language picked in Settings → Voice input. Cached
 * in localStorage by the settings page; English is the default. */
const BCP47: Record<string, string> = { en: "en-US", bn: "bn-BD", hi: "hi-IN", ur: "ur-PK", ar: "ar-SA", es: "es-ES", fr: "fr-FR", de: "de-DE", it: "it-IT", pt: "pt-BR", ru: "ru-RU", ja: "ja-JP", ko: "ko-KR", zh: "zh-CN", tr: "tr-TR", id: "id-ID" };
export function sttLang(): string {
  try {
    return BCP47[localStorage.getItem("jarvis-stt-language") ?? "en"] ?? "en-US";
  } catch {
    return "en-US";
  }
}

function createRecognition(): SpeechRecognitionLike | null {
  const w = window as unknown as {
    SpeechRecognition?: new () => SpeechRecognitionLike;
    webkitSpeechRecognition?: new () => SpeechRecognitionLike;
  };
  const Ctor = w.SpeechRecognition ?? w.webkitSpeechRecognition;
  if (!Ctor) return null;
  const rec = new Ctor();
  rec.lang = sttLang();
  rec.continuous = false;
  rec.interimResults = true;
  return rec;
}

export function useSpeechInput(onFinalTranscript: (text: string) => void) {
  const [listening, setListening] = useState(false);
  const [interim, setInterim] = useState("");
  const [error, setError] = useState("");
  const [errorCode, setErrorCode] = useState("");
  const recRef = useRef<SpeechRecognitionLike | null>(null);
  const finalRef = useRef("");
  // Synchronous "a recognizer is live" flag. The `listening` state lags a
  // render, so a rapid double-tap could pass the state guard twice and create
  // two recognizers (the duplicate-send bug) — the ref updates immediately.
  const liveRef = useRef(false);
  // Keep the callback in a ref so start/stop identities are stable across renders.
  const onFinalRef = useRef(onFinalTranscript);
  useEffect(() => {
    onFinalRef.current = onFinalTranscript;
  });

  const supported = useSyncExternalStore(noopSubscribe, hasWebSpeech, () => true);

  // Unmount: stop any live recognizer and drop plugin listeners.
  useEffect(() => {
    const rec = recRef; // mutable handle, read at unmount on purpose
    return () => {
      rec.current?.stop();
    };
  }, []);

  const start = useCallback(() => {
    // Already live: creating a second recognizer would orphan the first, whose
    // late onend can then deliver a duplicate transcript (double send).
    if (liveRef.current) return;
    // Claim synchronously — before the first recognizer is created — so a rapid double-tap can't pass twice.
    liveRef.current = true;
    setError("");
    setErrorCode("");
    const rec = createRecognition();
    if (!rec) {
      liveRef.current = false;
      setError("This browser has no speech recognition. Use Chrome or Edge, or type instead.");
      return;
    }
    recRef.current = rec;
    finalRef.current = "";
    setInterim("");
    rec.onresult = (event) => {
      let final = "";
      let interimText = "";
      for (let i = 0; i < event.results.length; i++) {
        const result = event.results[i];
        if (result.isFinal) final += result[0].transcript;
        else interimText += result[0].transcript;
      }
      finalRef.current = final;
      setInterim(interimText);
    };
    rec.onend = () => {
      liveRef.current = false;
      setListening(false);
      setInterim("");
      const text = finalRef.current.trim();
      if (text) onFinalRef.current(text);
    };
    rec.onerror = (event) => {
      liveRef.current = false;
      setListening(false);
      setInterim("");
      const code = event?.error ?? "unknown";
      const messages: Record<string, string> = {
        "not-allowed": "Microphone blocked — allow mic access for this site, then tap the mic again.",
        "service-not-allowed": "Speech service blocked — allow mic access in browser settings.",
        "no-speech": "I didn't catch that — tap the mic and speak again.",
        network:
          typeof navigator !== "undefined" && navigator.onLine === false
            ? "You're offline — speech recognition needs an internet connection."
            : "Browser speech service unreachable — try again, or choose This PC in Settings, Voice input.",
        "audio-capture": "No microphone found on this device.",
        aborted: "",
      };
      setError(messages[code] ?? `Speech recognition error: ${code}`);
      setErrorCode(code);
    };
    setListening(true);
    try {
      rec.start();
    } catch {
      liveRef.current = false;
      setListening(false);
      setError("Could not start the microphone — is another app using it?");
    }
  }, []);

  const stop = useCallback(() => {
    liveRef.current = false;
    recRef.current?.stop();
    setListening(false);
  }, []);

  const clearError = useCallback(() => {
    setError("");
    setErrorCode("");
  }, []);

  return { listening, supported, interim, error, errorCode, start, stop, clearError };
}
