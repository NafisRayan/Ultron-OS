import { SectionCard } from "@j/components/shared/kit";
import { Button } from "@j/components/ui/button";

/** Doors to features that live in Ultron's own screens. */
export function ConnectionsSection() {
  return (
    <>
      <SectionCard title="Telegram and other channels" description="Set up Telegram, and connect services such as Google, Notion or Slack.">
        <Button asChild variant="secondary" className="self-start">
          <a href="#/control/connections">Open connections</a>
        </Button>
      </SectionCard>
      <SectionCard title="Your phone" description="Link your phone with a QR code. It connects through Tailscale, so nothing is open to the internet.">
        <Button asChild variant="secondary" className="self-start">
          <a href="#/ultron">Open voice screen, then its settings</a>
        </Button>
      </SectionCard>
    </>
  );
}
