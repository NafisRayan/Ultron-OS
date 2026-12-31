import { describe, expect, it } from "vitest";
import { filterTools, findTool, groupByCategory, TOOLS } from "@j/components/tools/catalog";
import { parseView } from "@j/components/shell/useView";

describe("tool catalog", () => {
  it("filters by title, category and tag, case-insensitively", () => {
    expect(filterTools("gmail").map((t) => t.title)).toEqual(["GMAIL"]);
    expect(filterTools("research").length).toBeGreaterThanOrEqual(4);
    expect(filterTools("daily").map((t) => t.title)).toEqual(["SCHEDULED AGENTS"]);
    expect(filterTools("  ")).toHaveLength(TOOLS.length);
  });

  it("groups by category in catalog order", () => {
    const cats = groupByCategory(TOOLS).map(([c]) => c);
    expect(cats).toEqual(["RESEARCH", "GENERATE", "KNOWLEDGE", "LIFE", "CONNECT", "PC", "SYSTEM"]);
  });

  it("has unique titles, and every tool either seeds the chat or opens a screen", () => {
    expect(new Set(TOOLS.map((t) => t.title)).size).toBe(TOOLS.length);
    for (const t of TOOLS) {
      expect(Boolean(t.seed) || Boolean(t.href), t.title).toBe(true);
      if (t.href) expect(`#/${parseView(t.href)}`, t.title).toBe(t.href.split("/").slice(0, 2).join("/"));
    }
    expect(findTool("WEATHER")?.seed).toBe("What's the weather?");
  });
});
