import { PageTitle, SegmentedTabs } from "@j/components/shared/kit";
import { useSubView } from "@j/components/shell/useView";
import { UltronFrame, type UltronPageId } from "./UltronFrame";

const TABS: readonly { id: string; label: string; page: UltronPageId }[] = [
  { id: "agents", label: "Agents", page: "agents" },
  { id: "connections", label: "Connections", page: "data-sources" },
  { id: "dashboard", label: "Dashboard", page: "dashboard" },
  { id: "logs", label: "Logs", page: "logs" },
  { id: "engine", label: "Engine", page: "settings" },
  { id: "classic", label: "Classic chat", page: "chat" },
];

/** Ultron's management screens: `#/control/<tab>`. */
export function ControlView() {
  const sub = useSubView();
  const tab = TABS.find((t) => t.id === sub) ?? TABS[0];
  return (
    <div className="flex h-full flex-col gap-4 px-[15px] pt-[max(24px,env(safe-area-inset-top))] pb-[calc(92px+env(safe-area-inset-bottom))] sm:px-[30px] sm:pt-10 sm:pb-[calc(120px+env(safe-area-inset-bottom))]">
      <PageTitle className="pt-14 sm:pt-0">Control</PageTitle>
      <SegmentedTabs
        aria-label="Control sections"
        items={TABS}
        active={tab.id}
        onSelect={(id) => {
          location.hash = `#/control/${id}`;
        }}
      />
      <div className="min-h-0 flex-1 overflow-hidden rounded-xl bg-card">
        <UltronFrame page={tab.page} title={tab.label} />
      </div>
    </div>
  );
}
