import { useSyncExternalStore } from "react";

/* The site has four addresses (/, /login, /admin and /c/<code>), so these few lines do the work of a router library. */
const hear = f => { window.addEventListener("popstate", f); return () => window.removeEventListener("popstate", f); };
/** The address without its end stroke; the page is drawn again when it changes. */
export const usePath = () => useSyncExternalStore(hear, () => window.location.pathname.replace(/\/+$/, "") || "/");
export function go(to, { replace = false } = {}) {
  window.history[replace ? "replaceState" : "pushState"](null, "", to);
  window.dispatchEvent(new PopStateEvent("popstate")); window.scrollTo(0, 0);
}
