import { Field, SectionCard } from "@j/components/shared/kit";
import { Option, SelectMenu } from "@j/components/shared/select-menu";
import { LANGUAGES, useT } from "@j/lib/i18n";
import type { SettingsForm } from "../use-settings-form";

/** UI language; the event applies it to the running app at once. */
export function AppearanceSection({ form: { values, patch } }: { form: SettingsForm }) {
  const t = useT();
  return (
    <SectionCard title={t("settings.appearance")} description={t("settings.appearanceHint")}>
      <Field label={t("settings.language")}>
        {(id) => (
          <SelectMenu
            id={id}
            value={values.uiLanguage}
            onChange={(v) => {
              void patch({ uiLanguage: v });
              window.dispatchEvent(new CustomEvent("jarvis:lang", { detail: v }));
            }}
            className="w-full"
          >
            {LANGUAGES.map((l) => (
              <Option key={l.code} value={l.code}>
                {l.native}
              </Option>
            ))}
          </SelectMenu>
        )}
      </Field>
    </SectionCard>
  );
}
