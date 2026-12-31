/** Where the interface finds the server.
 *
 * On this PC every call is same-origin and nothing here runs. In the Android
 * app and in a phone's browser, calls go to the linked PC and carry the phone
 * key, using Ultron's own link code. */
declare global {
  interface Window {
    __TAURI_INTERNALS__?: unknown;
  }
}

const isTauri = () => Boolean(window.__TAURI_INTERNALS__);
const isPhone = () => /Android|iPhone|iPad|iPod/i.test(navigator.userAgent);

function rewriteFetch(prefix: () => string, headers: () => Record<string, string>) {
  const original = window.fetch.bind(window);
  window.fetch = (input, init) => {
    if (typeof input !== "string" || !/^\/(api|v1)\//.test(input)) return original(input, init);
    const merged = new Headers(init?.headers);
    for (const [k, v] of Object.entries(headers())) merged.set(k, v);
    return original(prefix() + input, { ...init, headers: merged });
  };
}

/** On a phone, `<img src="/api/…">` and links would ask the phone itself, and
 * cannot carry the phone key. Load those files with fetch and show the copy.
 * The copies stay in memory until the app is closed. */
function rewriteMedia() {
  const copies = new Map<string, Promise<string>>();
  const copy = (path: string) => {
    let url = copies.get(path);
    if (!url) {
      url = fetch(path).then(async (r) => {
        if (!r.ok) throw new Error(String(r.status));
        return URL.createObjectURL(await r.blob());
      });
      url.catch(() => copies.delete(path));
      copies.set(path, url);
    }
    return url;
  };
  const fix = (el: Element) => {
    const src = el.getAttribute("src");
    if (!src?.startsWith("/api/")) return;
    copy(src).then(
      (url) => el.getAttribute("src") === src && el.setAttribute("src", url),
      () => {},
    );
  };
  const media = "img,video,audio,source";
  new MutationObserver((changes) => {
    for (const c of changes) {
      if (c.type === "attributes") fix(c.target as Element);
      else
        for (const n of c.addedNodes)
          if (n instanceof Element) {
            if (n.matches(media)) fix(n);
            n.querySelectorAll(media).forEach(fix);
          }
    }
  }).observe(document.documentElement, { subtree: true, childList: true, attributes: true, attributeFilter: ["src"] });
  document.addEventListener(
    "click",
    (e) => {
      const link = (e.target as Element | null)?.closest?.("a[href^='/api/']");
      if (!link) return;
      e.preventDefault();
      const path = link.getAttribute("href")!;
      void copy(path).then((url) => {
        const a = document.createElement("a");
        a.href = url;
        a.download = path.split("?")[0].split("/").filter(Boolean).slice(1).join("-");
        a.click();
      });
    },
    true,
  );
}

/** Returns false when this is a phone that cannot reach its PC: only Ultron's
 * voice screen works then. */
export async function connect(): Promise<boolean> {
  if (isPhone() && !/^(localhost|127\.0\.0\.1)$/.test(location.hostname.replace("tauri.localhost", "phone"))) {
    const phone = await import("../lib/phone");
    if (isTauri()) await (await import("../lib/vault")).hydrateVault();
    if (!(await phone.checkLink())) return false;
    rewriteFetch(phone.hub, () => ({ "X-Ultron-Phone": phone.loadLink().key }));
    rewriteMedia();
  } else if (isTauri()) {
    const api = await import("../lib/api");
    await api.initApiBase();
    rewriteFetch(api.getBase, () => ({ ...(api.authHeaders() as Record<string, string>) }));
  }
  return true;
}
