// Service worker: permette all'app di funzionare anche senza internet.
// Salva una copia dei file sul telefono e li riusa quando sei offline.
const CACHE = "promemoria-v1";
const FILE = ["./", "./index.html", "./manifest.json", "./icona.svg"];

self.addEventListener("install", (evento) => {
  evento.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(FILE)));
  self.skipWaiting();
});

self.addEventListener("activate", (evento) => {
  evento.waitUntil(
    caches.keys().then((nomi) =>
      Promise.all(nomi.filter((n) => n !== CACHE).map((n) => caches.delete(n)))
    )
  );
  self.clients.claim();
});

self.addEventListener("fetch", (evento) => {
  evento.respondWith(
    fetch(evento.request)
      .then((risposta) => {
        const copia = risposta.clone();
        caches.open(CACHE).then((cache) => cache.put(evento.request, copia));
        return risposta;
      })
      .catch(() => caches.match(evento.request).then((c) => c || caches.match("./index.html")))
  );
});
