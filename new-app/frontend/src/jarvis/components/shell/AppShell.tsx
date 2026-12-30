import { lazy, Suspense, useCallback, useEffect, useState, type ReactNode } from "react";
import type { ChatBootstrap } from "@j/lib/types";
import { readSoundPref, writeSoundPref } from "@j/lib/sound-pref";
import { cn } from "@j/lib/cn";
import { ChatView } from "@j/components/chat/ChatView";
import { PillNav } from "./PillNav";
import { TopChrome } from "./TopChrome";
import { ViewToggles } from "./ViewToggles";
import { ToolGrid } from "@j/components/tools/ToolGrid";
import { useJarvisChat } from "@j/components/chat/useJarvisChat";
import { useView, type AppView } from "./useView";
import { findTool, type Tool } from "@j/components/tools/catalog";
import { ControlView } from "@j/components/ultron/ControlView";
import { UltronFrame } from "@j/components/ultron/UltronFrame";

const DataView = lazy(() => import("@j/components/data/DataView").then((m) => ({ default: m.DataView })));
const SettingsView = lazy(() => import("@j/components/settings/SettingsView").then((m) => ({ default: m.SettingsView })));
const ToolsOverlay = lazy(() => import("@j/components/tools/ToolsOverlay").then((m) => ({ default: m.ToolsOverlay })));

/** One full-screen view. Visited views stay mounted so chat state and the WebGL
 * grid survive view switches; inactive views fade out and become inert. */
function ViewPane({ id, active, children }: { id: AppView; active: boolean; children: ReactNode }) {
  return (
    <section
      id={`view-${id}`}
      aria-label={id}
      aria-hidden={!active}
      inert={!active}
      className={cn(
        "fixed inset-0 transition-[opacity,translate] duration-450 ease-tools will-change-[opacity,translate]",
        id !== "tools" && "voice bg-background text-foreground",
        active
          ? "visible translate-none opacity-100"
          : cn(
              // `invisible` (visibility:hidden) drops inactive views — and their
              // headings — from the accessibility tree, unlike opacity alone (QA-14).
              "invisible pointer-events-none opacity-0",
              id !== "tools" && id !== "chat" ? "translate-x-[30px] -translate-y-6" : "translate-x-10 -translate-y-[30px]",
            ),
      )}
    >
      {children}
    </section>
  );
}

/** The app: Tools (WebGL grid + list), Chat, Voice, Control, Data and Settings in one shell. */
export function AppShell({ bootstrap }: { bootstrap: ChatBootstrap }) {
  const [view, setView] = useView();
  const [soundOn, setSoundOn] = useState(true);
  // Sound is a saved preference (see sound-pref).
  // Restore the last choice; child hook effects have already run by the time
  // this does, so the read is safe.
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- persisted UI state, browser-only
    setSoundOn(readSoundPref());
  }, []);
  const [toolsListOpen, setToolsListOpen] = useState(false);
  const [desktopSidebar, setDesktopSidebar] = useState(true);
  // Lazy views mount on their first visit and then stay.
  const [visited, setVisited] = useState<ReadonlySet<AppView>>(() => new Set([view]));
  if (!visited.has(view)) setVisited(new Set([...visited, view]));
  const chat = useJarvisChat(bootstrap, soundOn);

  // The list overlay belongs to the Tools view: any navigation closes it.
  const listOpen = toolsListOpen && view === "tools";
  useEffect(() => {
    const close = () => setToolsListOpen(false);
    addEventListener("hashchange", close);
    return () => removeEventListener("hashchange", close);
  }, []);

  const { setInput, voice } = chat;
  const openToolInChat = useCallback(
    (seed: string) => {
      setInput(seed);
      setToolsListOpen(false);
      setView("chat");
    },
    [setInput, setView],
  );
  const { setMode } = chat;
  const pickRow = useCallback(
    (t: Tool) => {
      if (t.href) {
        setToolsListOpen(false);
        location.hash = t.href;
        return;
      }
      setMode(t.research ? "research" : "chat");
      openToolInChat(t.seed);
    },
    [openToolInChat, setMode],
  );
  const pickTile = useCallback(
    (title: string) => {
      const tool = findTool(title);
      if (tool) pickRow(tool);
    },
    [pickRow],
  );
  const closeList = useCallback(() => setToolsListOpen(false), []);
  const toggleSound = useCallback(() => {
    setSoundOn((on) => {
      const next = !on;
      writeSoundPref(next);
      return next;
    });
  }, []);
  const talk = useCallback(() => {
    // "Let's Talk": open chat listening; replies are spoken when SOUND is on.
    setView("chat");
    voice.start();
  }, [setView, voice]);

  return (
    <div className="fixed inset-0 overflow-hidden voice bg-tools-bg text-tools-bright antialiased">
      <TopChrome visible={view === "tools" && !listOpen} soundOn={soundOn} onToggleSound={toggleSound} onTalk={talk} />

      <main>
        <ViewPane id="tools" active={view === "tools"}>
          <h1 className="sr-only">__PRODUCT__ tools</h1>
          <ToolGrid active={view === "tools" && !listOpen} onPick={pickTile} />
        </ViewPane>
        <ViewPane id="chat" active={view === "chat"}>
          <h1 className="sr-only">Chat with __PRODUCT__</h1>
          <ChatView
            chat={chat}
            initialModel={bootstrap.model}
            storageError={bootstrap.storageError}
            visionCapable={bootstrap.visionCapable}
            soundOn={soundOn}
            onToggleSound={toggleSound}
            desktopSidebar={desktopSidebar}
            onDesktopSidebar={setDesktopSidebar}
          />
        </ViewPane>
        <ViewPane id="ultron" active={view === "ultron"}>
          <h1 className="sr-only">Voice</h1>
          {/* Unmounted when left: it holds the microphone and an animation. */}
          {view === "ultron" ? <UltronFrame page="ultron" title="Voice screen" /> : null}
        </ViewPane>
        <ViewPane id="control" active={view === "control"}>
          {visited.has("control") ? <ControlView /> : null}
        </ViewPane>
        <ViewPane id="data" active={view === "data"}>
          <Suspense fallback={null}>{visited.has("data") ? <DataView active={view === "data"} /> : null}</Suspense>
        </ViewPane>
        <ViewPane id="settings" active={view === "settings"}>
          <Suspense fallback={null}>{visited.has("settings") ? <SettingsView active={view === "settings"} /> : null}</Suspense>
        </ViewPane>
      </main>

      <Suspense fallback={null}>
        <ToolsOverlay open={listOpen} onClose={closeList} onPick={pickRow} />
      </Suspense>

      <ViewToggles
        visible={view === "tools"}
        listOpen={listOpen}
        onShowGrid={closeList}
        onShowList={() => setToolsListOpen(true)}
      />
      <PillNav view={view} hidden={listOpen} dockedLeft={desktopSidebar} />
    </div>
  );
}
