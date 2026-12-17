/* Trazo: funciona sin conexión. Cambia V al publicar una versión nueva. */
const V='trazo-v3-1';
const CORE=['./','index.html','manifest.webmanifest','icons/icon-192.png','icons/icon-512.png','icons/icon-maskable-512.png','fonts/fonts.css','fonts/anton-latin-400-normal.woff2','fonts/anton-latin-ext-400-normal.woff2','fonts/bangers-latin-400-normal.woff2','fonts/bangers-latin-ext-400-normal.woff2','fonts/bebas-neue-latin-400-normal.woff2','fonts/bebas-neue-latin-ext-400-normal.woff2','fonts/caveat-latin-ext-wght-normal.woff2','fonts/caveat-latin-wght-normal.woff2','fonts/figtree-latin-ext-wght-italic.woff2','fonts/figtree-latin-ext-wght-normal.woff2','fonts/figtree-latin-wght-italic.woff2','fonts/figtree-latin-wght-normal.woff2','fonts/merriweather-latin-ext-wght-italic.woff2','fonts/merriweather-latin-ext-wght-normal.woff2','fonts/merriweather-latin-wght-italic.woff2','fonts/merriweather-latin-wght-normal.woff2','fonts/pacifico-latin-400-normal.woff2','fonts/pacifico-latin-ext-400-normal.woff2','fonts/playfair-display-latin-ext-wght-italic.woff2','fonts/playfair-display-latin-ext-wght-normal.woff2','fonts/playfair-display-latin-wght-italic.woff2','fonts/playfair-display-latin-wght-normal.woff2','fonts/roboto-mono-latin-ext-wght-italic.woff2','fonts/roboto-mono-latin-ext-wght-normal.woff2','fonts/roboto-mono-latin-wght-italic.woff2','fonts/roboto-mono-latin-wght-normal.woff2'];
self.addEventListener('install',e=>{
  e.waitUntil(caches.open(V).then(c=>c.addAll(CORE.map(u=>new Request(u,{cache:'reload'})))));
});
self.addEventListener('activate',e=>{
  e.waitUntil(caches.keys()
    .then(ks=>Promise.all(ks.filter(k=>k.startsWith('trazo-')&&k!==V).map(k=>caches.delete(k))))
    .then(()=>self.clients.claim()));
});
self.addEventListener('message',e=>{if(e.data==='skip')self.skipWaiting()});
self.addEventListener('fetch',e=>{
  const r=e.request;if(r.method!=='GET')return;
  const u=new URL(r.url);
  if(u.origin!==location.origin)return;
  if(r.mode==='navigate'){
    e.respondWith(caches.open(V).then(c=>c.match('index.html')).then(m=>m||fetch(r)));
    return;
  }
  e.respondWith(caches.open(V).then(c=>c.match(r,{ignoreSearch:true})).then(m=>m||fetch(r)));
});
