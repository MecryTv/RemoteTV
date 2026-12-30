/* Legt die Oberfläche auf dem Handy ab, damit die App auch ohne Netz startet. Neue Versionen der Seite holt renew() in
   index.html. Ändern sich Schrift oder Symbole, hier die Nummer erhöhen: 1 */
const FILES = ["/", "/manifest.webmanifest", "/manrope.ttf", "/icon-180.png"];
addEventListener("install", e => e.waitUntil(
  caches.open("app").then(c => c.addAll(FILES.map(f => new Request(f, { cache: "reload" })))).then(() => skipWaiting())));
addEventListener("activate", e => e.waitUntil(clients.claim()));
addEventListener("fetch", e => {
  const r = e.request, { pathname: path, search } = new URL(r.url);
  /* Die Seite selbst immer von hier, auch wenn iOS sie beim Start neu laden will. */
  if (r.method != "GET" || !FILES.includes(path) || r.mode != "navigate" && ["no-store", "reload"].includes(r.cache)) return;
  /* „Neu laden“ im Ladefehler: Die gespeicherte Seite könnte selbst kaputt sein. */
  if (search) return e.respondWith(fetch(r).catch(() => caches.match(path)));
  e.respondWith(caches.match(path).then(x => x || fetch(r)));
});
