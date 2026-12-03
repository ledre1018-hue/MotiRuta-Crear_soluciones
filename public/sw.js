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
      .map((url) => url.href)
    const cache = await caches.open(cacheName)
    const urls = new Set([...assets, new URL('icon-512.png', scope).href])
    await cache.addAll([...urls].map((url) => new Request(url, { cache: 'reload' })))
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
    if (request.mode !== 'navigate') return (await cache.match(request)) ?? fetch(request)
    try {
      const response = await fetch(request, { signal: AbortSignal.timeout(2_500) })
      if (response.ok) return response
    } catch {
      // La navegación puede seguir con la última versión guardada.
    }
    return (await cache.match(scope)) ?? Response.error()
  })())
})
