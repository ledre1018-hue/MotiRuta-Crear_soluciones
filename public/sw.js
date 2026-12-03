const scope = self.registration.scope
const prefix = `motiruta:${scope}:`
const cacheName = prefix + new URL(self.location.href).searchParams.get('v')

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const shell = await fetch(scope, { cache: 'reload' })
    if (!shell.ok) throw new Error('No se pudo guardar la aplicación')
    const html = await shell.clone().text()
    const assets = [...html.matchAll(/(?:src|href)="([^"]+)"/g)]
      .map((match) => new URL(match[1], scope))
      .filter((url) => url.href.startsWith(scope))
      .map((url) => new Request(url, { cache: 'reload' }))
    const cache = await caches.open(cacheName)
    await cache.addAll([...assets, new Request(new URL('icon-512.png', scope), { cache: 'reload' })])
    await cache.put(scope, shell)
    await self.skipWaiting()
  })())
})

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys()
    await Promise.all(keys.filter((key) => key.startsWith(prefix) && key !== cacheName).map((key) => caches.delete(key)))
    await self.clients.claim()
  })())
})

self.addEventListener('fetch', (event) => {
  const { request } = event
  if (request.method !== 'GET' || !request.url.startsWith(scope)) return
  event.respondWith((async () => {
    const cache = await caches.open(cacheName)
    return (await cache.match(request.mode === 'navigate' ? scope : request)) ?? fetch(request)
  })())
})
