import { TOOLS, type Tool } from "./catalog";
import type { GridCard, GridOptions } from "./infinite-grid";

const TILE = 512;
/** 15px corners at the size a tile usually has on screen. */
const RADIUS = 40;

type Fonts = { body: string; display: string };

/** The app's own fonts. Mona Sans may not be
 * on screen yet, and canvas text does not wait for it, so load both. */
async function tileFonts(): Promise<Fonts> {
  const css = getComputedStyle(document.documentElement);
  const family = (name: string) => `${css.getPropertyValue(name).trim() || "Inter"}, system-ui, sans-serif`;
  const fonts = { body: family("--font-inter"), display: family("--font-mona") };
  await Promise.all([`500 15px ${fonts.body}`, `500 36px ${fonts.display}`].map((font) => document.fonts.load(font))).catch(() => {});
  return fonts;
}

/** Page-coloured square with rounded corners cut in: JPEG has no transparency. */
function roundCorners(x: CanvasRenderingContext2D) {
  x.fillStyle = "#090909";
  x.fillRect(0, 0, TILE, TILE);
  x.beginPath();
  x.roundRect(0, 0, TILE, TILE, RADIUS);
  x.clip();
}

/** Tile artwork: ribbons of light in the tool's hue, drawn here so the grid
 * works offline. The same tool always gets the same picture. */
function paintArt(x: CanvasRenderingContext2D, tool: Tool) {
  let seed = [...tool.title].reduce((a, c) => (a * 31 + c.charCodeAt(0)) >>> 0, 7);
  const rnd = () => ((seed = (seed * 1664525 + 1013904223) >>> 0) / 2 ** 32);
  const { hue } = tool;
  x.fillStyle = `hsl(${hue} 45% 9%)`;
  x.fillRect(0, 0, TILE, TILE);
  for (let i = 0; i < 3; i++) {
    const cx = rnd() * TILE;
    const cy = rnd() * TILE * 0.8;
    const g = x.createRadialGradient(cx, cy, 0, cx, cy, TILE * (0.45 + rnd() * 0.35));
    g.addColorStop(0, `hsl(${hue + (rnd() - 0.5) * 70} 85% 55% / .55)`);
    g.addColorStop(1, `hsl(${hue} 80% 30% / 0)`);
    x.fillStyle = g;
    x.fillRect(0, 0, TILE, TILE);
  }
  x.globalCompositeOperation = "screen";
  const phase = rnd() * 6;
  const bend = 50 + rnd() * 90;
  const freq = 0.006 + rnd() * 0.008;
  for (let r = 0; r < 34; r++) {
    x.beginPath();
    for (let px = -10; px <= TILE + 10; px += 12) {
      const y = TILE * 0.18 + r * 9 + Math.sin(px * freq + phase + r * 0.09) * bend + Math.cos(px * freq * 2.3 + r * 0.05) * 22;
      if (px < 0) x.moveTo(px, y);
      else x.lineTo(px, y);
    }
    x.strokeStyle = `hsl(${hue + r * 1.6} 90% ${58 + (r % 5) * 5}% / ${0.05 + 0.3 * Math.sin((r / 34) * Math.PI)})`;
    x.lineWidth = 1.4;
    x.stroke();
  }
  x.globalCompositeOperation = "source-over";
}

function canvas2d(): [HTMLCanvasElement, CanvasRenderingContext2D] {
  const c = document.createElement("canvas");
  c.width = TILE;
  c.height = TILE;
  return [c, c.getContext("2d")!];
}

/** Bakes one tile: artwork + category (top-left), title, tag pills, LIVE. */
function renderToolTile(tool: Tool, fonts: Fonts): string {
  const [c, x] = canvas2d();
  roundCorners(x);
  paintArt(x, tool);

  // Light scrims so the overlay text reads on any artwork.
  const top = x.createLinearGradient(0, 0, 0, TILE * 0.26);
  top.addColorStop(0, "rgba(3,3,3,.4)");
  top.addColorStop(1, "rgba(3,3,3,0)");
  x.fillStyle = top;
  x.fillRect(0, 0, TILE, TILE * 0.26);
  const bottom = x.createLinearGradient(0, TILE * 0.62, 0, TILE);
  bottom.addColorStop(0, "rgba(3,3,3,0)");
  bottom.addColorStop(1, "rgba(3,3,3,.7)");
  x.fillStyle = bottom;
  x.fillRect(0, TILE * 0.62, TILE, TILE * 0.38);

  x.fillStyle = "#ffffff";
  x.font = `500 20px ${fonts.body}`;
  x.textBaseline = "top";
  x.fillText(tool.cat, 30, 26);

  // Title: word-wrapped, up to the tile width.
  x.fillStyle = "#ffffff";
  x.font = `500 36px ${fonts.display}`;
  x.letterSpacing = "-1.1px";
  const lines: string[] = [];
  let line = "";
  for (const w of tool.title.split(" ")) {
    const test = line ? `${line} ${w}` : w;
    if (x.measureText(test).width > TILE - 70 && line) {
      lines.push(line);
      line = w;
    } else {
      line = test;
    }
  }
  if (line) lines.push(line);
  const titleY = TILE - 150 - (lines.length - 1) * 38;
  lines.forEach((l, i) => x.fillText(l, 30, titleY + i * 38));

  x.letterSpacing = "0px";
  x.font = `500 15px ${fonts.body}`;
  let tx = 30;
  const ty = TILE - 62;
  for (const tag of tool.tags) {
    const tw = x.measureText(tag).width;
    x.fillStyle = "rgba(28,28,28,.85)";
    x.beginPath();
    x.roundRect(tx, ty, tw + 24, 32, 12);
    x.fill();
    x.fillStyle = "#ffffff";
    x.fillText(tag, tx + 12, ty + 9);
    tx += tw + 36;
  }

  x.fillStyle = "#ffffff";
  x.textAlign = "right";
  x.fillText("LIVE", TILE - 30, TILE - 50);

  return c.toDataURL("image/jpeg", 0.92);
}

/** Canvas-only poster used when a tile fails to bake. Never throws. */
function fallbackTile(tool: Tool, fonts: Fonts): string {
  const [c, x] = canvas2d();
  roundCorners(x);
  const grad = x.createLinearGradient(0, 0, TILE, TILE);
  grad.addColorStop(0, "#0e7490");
  grad.addColorStop(1, "#312e81");
  x.fillStyle = grad;
  x.fillRect(0, 0, TILE, TILE);
  x.fillStyle = "#ffffff";
  x.textAlign = "center";
  x.font = `500 40px ${fonts.display}`;
  x.fillText(tool.title.slice(0, 24), TILE / 2, TILE / 2);
  x.font = `500 15px ${fonts.body}`;
  x.fillText("LIVE — __PRODUCT__", TILE / 2, TILE / 2 + 40);
  return c.toDataURL("image/png");
}

/** All tools → grid cards with baked images. One failing tile never blanks the grid. */
export async function buildToolCards(): Promise<GridCard[]> {
  const fonts = await tileFonts();
  return TOOLS.map((t) => {
    let image: string;
    try {
      image = renderToolTile(t, fonts);
    } catch {
      image = fallbackTile(t, fonts);
    }
    return { title: t.title, badge: t.cat, image, description: t.seed, tags: t.tags, date: "LIVE" };
  });
}

/** Viewport-adaptive composition: tall screens get fewer columns, more rows. */
export function gridOptionsFor(width: number, height: number): GridOptions {
  const aspect = width / Math.max(height, 1);
  const portrait = aspect < 1;
  return {
    gridCols: portrait ? 3 : 6,
    gridRows: portrait ? 5 : 4,
    tileSize: 2,
    baseCameraZ: 11 * Math.min(2.1, Math.max(1, 1.78 / aspect)),
    driftSpeed: 0,
    bobX: 0,
    bobY: 0,
    fov: 45,
    postProcessParams: { distortionIntensity: -0.22, vignetteDarkness: 0.15 },
  };
}
