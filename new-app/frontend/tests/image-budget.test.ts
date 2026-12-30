import { describe, expect, it } from "vitest";
import type { UIMessage } from "ai";
import { fitImages } from "@j/lib/image-budget";

const photo = (id: string, size: number): UIMessage => ({
  id,
  role: "user",
  parts: [{ type: "text", text: `see ${id}` }, { type: "file", mediaType: "image/jpeg", url: `data:${"x".repeat(size - 5)}` }],
});
const reply: UIMessage = { id: "r", role: "assistant", parts: [{ type: "text", text: "ok" }] };
const kept = (list: UIMessage[]) => list.filter((m) => m.parts.some((p) => p.type === "file")).map((m) => m.id);

describe("fitImages", () => {
  it("leaves a chat within budget alone", () => {
    const chat = [photo("a", 100), reply, photo("b", 100)];
    expect(fitImages(chat, 200)).toEqual(chat);
  });

  it("drops the oldest photos first and leaves a note, without touching the original", () => {
    const chat = [photo("a", 50), photo("b", 100), reply, photo("c", 100), photo("d", 100)];
    const out = fitImages(chat, 250);
    expect(kept(out)).toEqual(["c", "d"]);
    expect(out.map((m) => m.id)).toEqual(chat.map((m) => m.id));
    expect(out[0].parts[0]).toEqual({ type: "text", text: "see a" });
    expect(out[0].parts[1]).toMatchObject({ type: "text", text: expect.stringContaining("left out") });
    expect(kept(chat)).toEqual(["a", "b", "c", "d"]);
  });

  it("always sends the photo of the latest turn", () => {
    expect(kept(fitImages([photo("a", 10), photo("b", 500)], 100))).toEqual(["b"]);
  });
});
