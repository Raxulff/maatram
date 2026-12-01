/* Maatram service worker: shows phone alerts (Web Push) and opens the right page when one is tapped. */
self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", event => event.waitUntil(self.clients.claim()));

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
