/* Maatram service worker: shows phone alerts (Web Push), and keeps the files of the site on the phone so it opens at once, also without internet. */
const CACHE = "maatram-files-1", PAGE = "/";
self.addEventListener("install", event => { self.skipWaiting(); event.waitUntil(caches.open(CACHE).then(c => c.add(new Request(PAGE, { cache: "reload" }))).catch(() => {})); });
self.addEventListener("activate", event => event.waitUntil((async () => {
  for (const k of await caches.keys()) if (k !== CACHE) await caches.delete(k);
  await self.clients.claim();
})()));

/* Files under /assets/ have their version in the name, so a saved one is always right. The oldest ones go when there are many. */
async function file(request) {
  const cache = await caches.open(CACHE), saved = await cache.match(request);
  if (saved) return saved;
  const r = await fetch(request);
  if (r.ok) { await cache.put(request, r.clone()); const all = await cache.keys(); for (const k of all.slice(0, Math.max(0, all.length - 80))) if (new URL(k.url).pathname !== PAGE) await cache.delete(k); }
  return r;
}
/* The page itself always comes from the internet, so everybody has the newest version. Only without internet (or after 4 slow seconds) the saved one is used. */
async function page(event) {
  const cache = await caches.open(CACHE), saved = await cache.match(PAGE);
  const net = fetch(event.request).then(async r => { if (r.ok && (r.headers.get("content-type") || "").includes("text/html")) await cache.put(PAGE, r.clone()); return r; });
  if (!saved) return net;
  event.waitUntil(net.catch(() => {}));
  return Promise.race([net.catch(() => saved), new Promise(done => setTimeout(() => done(saved), 4000))]);
}
/* The very first visit loads its files before this worker is there: the page tells which ones, so the next visit works without internet. */
self.addEventListener("message", event => {
  const keep = event.data && event.data.keep; if (!Array.isArray(keep)) return;
  event.waitUntil(caches.open(CACHE).then(c => Promise.all(keep.filter(u => new URL(u).pathname.startsWith("/assets/")).map(async u => { if (!(await c.match(u))) await c.add(u).catch(() => {}); }))));
});
self.addEventListener("fetch", event => {
  const url = new URL(event.request.url);
  if (event.request.method !== "GET" || url.origin !== self.location.origin || url.pathname.startsWith("/api/")) return;       // answers of the server are never kept here
  if (event.request.mode === "navigate") event.respondWith(page(event));
  else if (url.pathname.startsWith("/assets/")) event.respondWith(file(event.request));
});
self.addEventListener("push", event => {
  let data = {};
  try { data = event.data ? event.data.json() : {}; } catch { data = { body: event.data ? event.data.text() : "" }; }
  const title = data.title || "Maatram";
  event.waitUntil(self.registration.showNotification(title, {
    body: data.body || "You have a new message.",
    icon: "/maatram-icon.png",
    badge: "/maatram-icon.png",
    data: { url: data.url || "/" },
    tag: data.url && data.url !== "/" ? data.url : undefined,
    renotify: Boolean(data.url && data.url !== "/")
  }));
});

self.addEventListener("notificationclick", event => {
  event.notification.close();
  const url = new URL((event.notification.data && event.notification.data.url) || "/", self.location.origin).href;
  event.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
    for (const c of all) {
      if (new URL(c.url).origin !== self.location.origin) continue;
      try { await c.focus(); } catch {}
      try { if ("navigate" in c) return await c.navigate(url); } catch {}
      return;
    }
    if (self.clients.openWindow) return self.clients.openWindow(url);
  })());
});
