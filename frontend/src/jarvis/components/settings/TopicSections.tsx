import { PersonasSection, ProjectsSection } from "@j/components/chat/parity/ProjectsPersonas";
import { Notice } from "@j/components/shared/kit";
import { Button } from "@j/components/ui/button";
import { Skeleton } from "@j/components/ui/skeleton";
import { AppearanceSection } from "./sections/AppearanceSection";
import { BackupSection } from "./sections/BackupSection";
import { ConnectionsSection } from "./sections/ConnectionsSection";
import { DiagnosticsSection } from "./sections/DiagnosticsSection";
import { DocumentsSection } from "./sections/DocumentsSection";
import { FeedsSection } from "./sections/FeedsSection";
import { GmailSection } from "./sections/GmailSection";
import { McpSection } from "./sections/McpSection";
import {
  ContextSection,
  DefaultProviderSection,
  ImageStudioSection,
  ImageVideoSection,
  VoiceInputSection,
  VoiceSection,
} from "./sections/ModelSections";
import { ProvidersSection } from "./sections/ProvidersSection";
import { ScheduledAgentsSection } from "./sections/ScheduledAgentsSection";
import { SearchSection } from "./sections/SearchSection";
import { SkillsSection } from "./sections/SkillsSection";
import { StorageSection } from "./sections/StorageSection";
import { UsageSection } from "./sections/UsageSection";
import type { SettingsPage } from "./use-settings-page";

/** The cards of the open topic, as siblings: each view lays them out. */
export function TopicSections({ page }: { page: SettingsPage }) {
  const { form } = page;
  if (!form) {
    return page.status === "error" ? (
      <div className="flex flex-col items-start gap-3">
        <Notice>Failed to load settings. Is the server running?</Notice>
        <Button variant="secondary" onClick={page.retry}>
          Retry
        </Button>
      </div>
    ) : (
      <Skeleton role="status" aria-label="Loading settings" className="h-64 w-full" />
    );
  }
  switch (page.topic) {
    case "model":
      return (
        <>
          <ProvidersSection />
          <DefaultProviderSection form={form} lookup={page.lookup} />
          <ImageVideoSection form={form} />
          <VoiceSection form={form} />
          <ContextSection form={form} />
          <ImageStudioSection form={form} />
          <VoiceInputSection form={form} />
        </>
      );
    case "knowledge":
      return (
        <>
          <DocumentsSection docs={page.docs} />
          <SkillsSection skills={page.skills} />
          <FeedsSection form={form} />
          <SearchSection form={form} />
          <McpSection />
          <ProjectsSection />
          <PersonasSection />
        </>
      );
    case "channels":
      return (
        <>
          <GmailSection connection={page.gmail.connection} />
          <ConnectionsSection />
        </>
      );
    case "automation":
      return (
        <>
          {/* Rows carry many actions: full width where the view uses columns. */}
          <ScheduledAgentsSection agents={page.agents} className="[column-span:all]" />
        </>
      );
    case "system":
      return (
        <>
          <UsageSection usage={page.usage} />
          <BackupSection />
          <AppearanceSection form={form} />
          <StorageSection />
          <DiagnosticsSection />
        </>
      );
  }
}
