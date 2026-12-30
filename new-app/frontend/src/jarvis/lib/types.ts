/** API shapes shared by the interface. The Python side is `src/jarvis/`. */
import type { UIMessage } from "ai";
import type { ProviderKind } from "./provider-presets";

export type AgentMode = "chat" | "research";

export type ChatBootstrap = {
  messages: UIMessage[];
  model: string;
  visionCapable: boolean;
  /** The server can turn speech into text (on this PC, or with a free Groq key). */
  cloudStt: boolean;
  /** Storage failed to load: the UI shows a banner over an empty transcript. */
  storageError: boolean;
  nextEvent: { title: string; startAt: string } | null;
};

export type GenParams = {
  temperature?: number;
  topP?: number;
  maxOutputTokens?: number;
  seed?: number;
  presencePenalty?: number;
  frequencyPenalty?: number;
};

export type PublicProvider = {
  id: number;
  name: string;
  kind: ProviderKind;
  baseUrl: string;
  apiKey: "";
  apiKeySet: boolean;
  model: string;
  embeddingsModel: string;
  imageModel: string;
  videoModel: string;
  visionCapable: boolean;
  toolCapable: boolean;
  reasoningCapable: boolean;
  contextWindow: number;
  params: GenParams;
  active: boolean;
};

export type PublicSettings = {
  baseUrl: string;
  apiKey: "";
  apiKeySet: boolean;
  model: string;
  visionCapable: boolean;
  toolCapable: boolean;
  ttsVoice: string;
  location: string;
  embeddingsModel: string;
  imageMode: "programmatic" | "model";
  imageModel: string;
  videoModel: string;
  disabledSkills: string;
  rssFeeds: string[];
  searchProvider: "free" | "tavily" | "brave";
  searchApiKey: "";
  searchApiKeySet: boolean;
  imageEnhance: boolean;
  imageSafety: boolean;
  sttApiKey: "";
  sttApiKeySet: boolean;
  sttEngine: "local" | "browser";
  sttLanguage: string;
  micMode: "hold" | "tap" | "auto" | "handsfree";
  setupDone: boolean;
  featurePicks: string[];
  uiLanguage: string;
};
