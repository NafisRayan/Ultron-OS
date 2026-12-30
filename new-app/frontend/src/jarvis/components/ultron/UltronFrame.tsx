import { cn } from "@j/lib/cn";

/** Pages of Ultron's own interface (see src/ultron-main.tsx). */
export type UltronPageId = "ultron" | "agents" | "data-sources" | "dashboard" | "logs" | "settings" | "chat";

/** Ultron's screens run as a second page of this app inside a frame: both
 * interfaces define the same global CSS tokens, so one document cannot hold
 * both. Same origin, so they share storage, voice permission and the API. */
export function UltronFrame({ page, title, className }: { page: UltronPageId; title: string; className?: string }) {
  return (
    <iframe
      key={page}
      src={`/ultron.html?view=${page}&embed=1`}
      title={title}
      allow="microphone; camera; autoplay; clipboard-write"
      className={cn("size-full border-0 bg-background", className)}
    />
  );
}
