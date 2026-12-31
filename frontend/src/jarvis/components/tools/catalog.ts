/** Every __PRODUCT__ capability shown in the Tools grid and list.
 * `seed` is the prompt pre-filled in the chat composer when a tool is picked.
 * `href` opens a screen instead. `hue` sets the tile artwork. */
export type Tool = {
  cat: string;
  title: string;
  tags: string[];
  seed: string;
  hue: number;
  href?: string;
  /** Picks Deep Research mode in chat. */
  research?: boolean;
};

export const TOOLS: readonly Tool[] = [
  { cat: "RESEARCH", title: "NEWS HEADLINES", tags: ["RSS", "LIVE"], seed: "Give me the latest news headlines.", hue: 205 },
  { cat: "RESEARCH", title: "WEB SEARCH", tags: ["FREE", "SOURCES"], seed: "Search the web for ", hue: 220 },
  { cat: "RESEARCH", title: "DEEP RESEARCH", tags: ["MULTI-STEP", "CITED"], seed: "Do deep research on ", hue: 235, research: true },
  { cat: "RESEARCH", title: "READ ANY PAGE", tags: ["URL", "TEXT"], seed: "Read this page and summarize it: ", hue: 190 },
  { cat: "GENERATE", title: "IMAGE GENERATION", tags: ["FREE ART", "MODEL"], seed: "Generate an image of ", hue: 290 },
  { cat: "GENERATE", title: "VIDEO GENERATION", tags: ["NEEDS PROVIDER"], seed: "Generate a short video of ", hue: 310 },
  { cat: "GENERATE", title: "FILM MAKER", tags: ["SCENES", "NEEDS PROVIDER"], seed: "Make a short film about ", hue: 325 },
  { cat: "GENERATE", title: "QUIZ ME", tags: ["PLAYABLE"], seed: "Make me a quiz about ", hue: 270 },
  { cat: "GENERATE", title: "WRITING PAD", tags: ["IMPROVE", "TRANSLATE"], seed: "", hue: 255, href: "#/data" },
  { cat: "KNOWLEDGE", title: "LONG-TERM MEMORY", tags: ["PRIVATE"], seed: "What do you remember about me?", hue: 160 },
  { cat: "KNOWLEDGE", title: "DOCUMENT SEARCH", tags: ["YOUR FILES"], seed: "Search my documents for ", hue: 145 },
  { cat: "KNOWLEDGE", title: "SKILLS", tags: ["INSTALLABLE"], seed: "List your installed skills.", hue: 130 },
  { cat: "LIFE", title: "TODOS & NOTES", tags: ["SAVED"], seed: "What's on my todo list?", hue: 40 },
  { cat: "LIFE", title: "REMINDERS", tags: ["ON TIME"], seed: "Remind me to ", hue: 28 },
  { cat: "LIFE", title: "SCHEDULED AGENTS", tags: ["DAILY"], seed: "Schedule a daily digest at 9am.", hue: 16 },
  { cat: "LIFE", title: "AUTOMATIONS", tags: ["WHEN/THEN"], seed: "Create an automation that ", hue: 4 },
  { cat: "CONNECT", title: "GMAIL", tags: ["READ", "ASKS TO SEND"], seed: "Check my recent email.", hue: 350 },
  { cat: "CONNECT", title: "CALENDAR", tags: ["READ", "CREATE"], seed: "What's on my calendar?", hue: 215 },
  { cat: "CONNECT", title: "TASKS", tags: ["LIST", "ADD"], seed: "What tasks do I have?", hue: 200 },
  { cat: "CONNECT", title: "CONNECTIONS", tags: ["TELEGRAM", "SERVICES"], seed: "", hue: 175, href: "#/control/connections" },
  { cat: "PC", title: "VOICE & PILOT", tags: ["WAKE WORD", "HANDS-FREE"], seed: "", hue: 0, href: "#/ultron" },
  { cat: "PC", title: "AGENTS", tags: ["BACKGROUND"], seed: "", hue: 330, href: "#/control/agents" },
  { cat: "PC", title: "DASHBOARD", tags: ["ENERGY", "COST"], seed: "", hue: 95, href: "#/control/dashboard" },
  { cat: "SYSTEM", title: "WEATHER", tags: ["OPEN-METEO"], seed: "What's the weather?", hue: 195 },
  { cat: "SYSTEM", title: "BACKUP & USAGE", tags: ["JSON", "30-DAY"], seed: "", hue: 240, href: "#/settings" },
];

export function findTool(title: string): Tool | undefined {
  return TOOLS.find((t) => t.title === title);
}

/** Case-insensitive match on title, category or any tag. */
export function filterTools(query: string, tools: readonly Tool[] = TOOLS): Tool[] {
  const q = query.trim().toLowerCase();
  if (!q) return [...tools];
  return tools.filter(
    (t) =>
      t.title.toLowerCase().includes(q) ||
      t.cat.toLowerCase().includes(q) ||
      t.tags.some((tag) => tag.toLowerCase().includes(q)),
  );
}

/** Groups tools by category, preserving catalog order. */
export function groupByCategory(tools: readonly Tool[]): Array<[string, Tool[]]> {
  const byCat = new Map<string, Tool[]>();
  for (const t of tools) {
    const list = byCat.get(t.cat) ?? [];
    list.push(t);
    byCat.set(t.cat, list);
  }
  return [...byCat.entries()];
}
