import { useState } from "react";
import { Field, SectionCard } from "@j/components/shared/kit";
import { Option, SelectMenu } from "@j/components/shared/select-menu";
import { Input } from "@j/components/ui/input";
import { SAVED_KEY } from "../api";
import type { SettingsForm, SettingsValues } from "../use-settings-form";

/** Web search provider; the key is saved on blur. */
export function SearchSection({ form: { values, patch } }: { form: SettingsForm }) {
  const [key, setKey] = useState("");
  return (
    <SectionCard title="Web search" description="Free search tries several engines and then Wikipedia. Engines sometimes block automated searches; __PRODUCT__ tells you when that happens. A free Tavily key is the most reliable choice.">
      <Field label="Provider">
        {(id) => (
          <SelectMenu
            id={id}
            value={values.searchProvider}
            onChange={(v) => void patch({ searchProvider: v as SettingsValues["searchProvider"] })}
            className="w-full"
          >
            <Option value="free">Free engines, no key</Option>
            <Option value="brave">Brave Search API</Option>
            <Option value="tavily">Tavily (free tier)</Option>
          </SelectMenu>
        )}
      </Field>
      {values.searchProvider !== "free" && (
        <Field label="API key">
          {(id) => (
            <Input
              id={id}
              type="password"
              autoComplete="off"
              value={key}
              placeholder={values.searchApiKeySet ? SAVED_KEY : "Paste key"}
              onChange={(e) => setKey(e.target.value)}
              onBlur={() => {
                if (key) void patch({ searchApiKey: key }).then((ok) => ok && setKey(""));
              }}
            />
          )}
        </Field>
      )}
    </SectionCard>
  );
}
