// Keeps the app's own files so it opens without internet. It never touches a provider's lists, pictures or video.
const NAME = 'dial-' + BUILD
self.addEventListener('install', e => { e.waitUntil(caches.open(NAME).then(c => c.addAll(FILES)).then(() => self.skipWaiting())) })
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(all => Promise.all(all.filter(n => n.startsWith('dial-') && n !== NAME).map(n => caches.delete(n)))).then(() => self.clients.claim())) })
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url)
  if (e.request.method !== 'GET' || u.origin !== location.origin) return
  if (u.pathname.includes('/parts/')) { e.respondWith(caches.match(e.request).then(r => r ?? fetch(e.request))); return }
  const kept = () => caches.match(e.request.mode === 'navigate' ? './' : e.request, { ignoreSearch: true })
  e.respondWith(fetch(e.request).then(r => { if (r.ok) { const copy = r.clone(); e.waitUntil(caches.open(NAME).then(c => c.put(e.request.mode === 'navigate' ? './' : e.request, copy))) } return r }, async x => { const r = await kept(); if (r) return r; throw x }))
})
