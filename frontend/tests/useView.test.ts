import { describe, expect, it } from "vitest";
import { parseView } from "@j/components/shell/useView";

describe("parseView", () => {
  it("reads the hash, defaults to tools", () => {
    expect(parseView("#/chat")).toBe("chat");
    expect(parseView("#/data")).toBe("data");
    expect(parseView("#/settings?x=1")).toBe("settings");
    expect(parseView("#/ultron")).toBe("ultron");
    expect(parseView("#/control/agents")).toBe("control");
    expect(parseView("#/code")).toBe("tools");
    expect(parseView("")).toBe("tools");
    expect(parseView("#/careers")).toBe("tools");
  });
});
