import { cn } from "@j/lib/cn";
import { Button } from "@j/components/ui/button";
import { Clocks } from "./Clocks";
import { SoundToggle } from "./SoundToggle";

type Props = {
  visible: boolean;
  soundOn: boolean;
  onToggleSound: () => void;
  onTalk: () => void;
};

export function DataSettingsPill({ activeView }: { activeView?: "data" | "settings" }) {
  const linkClass = (active: boolean) =>
    cn(
      "text-[13px] leading-[38px] duration-250 ease-tools sm:px-5 sm:text-[15px] sm:leading-[44px] 2xl:px-6 2xl:text-[16px] 2xl:leading-[52px]",
      // The Tools header shares its row with "Let's Talk", so phones get tighter links.
      activeView ? "px-4" : "px-2.5",
      active ? "bg-tools-bright text-tools-ink" : "text-tools-bright hover:bg-tools-bright hover:text-tools-ink",
    );

  return (
    <div className={cn("flex shrink-0 items-center rounded-full p-1", activeView ? "bg-tools-pill-solid" : "bg-tools-pill backdrop-blur-[10px]")}>
      {activeView && (
        <Button asChild variant="toolsNav" size="none" className={linkClass(false)}>
          <a href="#/tools">Tools</a>
        </Button>
      )}
      <Button asChild variant="toolsNav" size="none" className={linkClass(activeView === "data")}>
        <a href="#/data" aria-current={activeView === "data" ? "page" : undefined}>
          Data
        </a>
      </Button>
      <Button asChild variant="toolsNav" size="none" className={linkClass(activeView === "settings")}>
        <a href="#/settings" aria-current={activeView === "settings" ? "page" : undefined}>
          Settings
        </a>
      </Button>
    </div>
  );
}

/** Tools-view header: logo, sound toggle, tagline, clocks, "Let's Talk". */
export function TopChrome({ visible, soundOn, onToggleSound, onTalk }: Props) {
  return (
    <header
      inert={!visible}
      className={cn(
        "fixed inset-x-0 top-0 z-40 flex items-center gap-2 px-3 pt-[max(14px,env(safe-area-inset-top))] pb-3",
        "transition-opacity duration-450 ease-tools sm:gap-[22px] sm:px-6 sm:pt-4 2xl:px-11 2xl:pt-7",
        visible ? "opacity-100" : "pointer-events-none opacity-0",
      )}
    >
      {/* Top fade so the chrome reads over the moving grid. */}
      <div
        aria-hidden
        className="pointer-events-none absolute inset-x-0 top-0 -z-10 h-[260px] bg-linear-to-b from-tools-bg/80 via-tools-bg/40 to-transparent"
      />

      <Button asChild variant="toolsLink" size="none" className="block shrink-0 mix-blend-screen">
        <a href="#/tools" aria-label="__PRODUCT__ home">
          <img src="/logo.png" alt="__PRODUCT__" width={76} height={76} className="my-3 h-9 w-auto sm:my-4 sm:h-10 2xl:my-5 2xl:h-16" />
        </a>
      </Button>

      <SoundToggle on={soundOn} onToggle={onToggleSound} />

      <p className="hidden max-w-[230px] text-[13px] leading-[1.3] font-medium xl:block">
        __PRODUCT__ IS __TAGLINE__
      </p>

      <Clocks className="ml-auto hidden lg:flex" />

      <DataSettingsPill />
      <Button
        variant="toolsPrimary"
        size="none"
        onClick={onTalk}
        aria-label="Let's Talk"
        className="ml-auto shrink-0 px-3.5 py-3 text-[14px] font-medium tracking-[-0.01em] sm:px-6 sm:py-3.5 sm:text-[15px] lg:ml-0 2xl:px-[30px] 2xl:py-[21px] 2xl:text-[17px] leading-[20px] sm:leading-[21.4286px] 2xl:leading-[24.2857px]"
      >
        <span className="max-[359px]:hidden">Let&apos;s&nbsp;</span>Talk
      </Button>
    </header>
  );
}
