const cacheActual = 'bustrack-app-v2';
const recursos = [
    '/index.html', '/app.js', '/api.js', '/catalogo.js', '/red.js', '/offline.js',
    '/styles.css', '/logo-bustrack.png', '/icono-192.png', '/icono-512.png', '/manifest.webmanifest'
];

self.addEventListener('install', evento => {
    evento.waitUntil(caches.open(cacheActual).then(cache => cache.addAll(recursos.map(url => new Request(url, { cache: 'reload' })))));
});

self.addEventListener('activate', evento => {
    evento.waitUntil((async () => {
        const existentes = await caches.keys();
        await Promise.all(existentes.filter(clave => clave.startsWith('bustrack-app-') && clave !== cacheActual)
            .map(clave => caches.delete(clave)));
        await self.clients.claim();
    })());
});

self.addEventListener('fetch', evento => {
    const solicitud = evento.request;
    const url = new URL(solicitud.url);
    if (solicitud.method !== 'GET' || url.origin !== self.location.origin) return;
    const portada = solicitud.mode === 'navigate' && (url.pathname === '/' || url.pathname === '/index.html');
    if (!portada && !recursos.includes(url.pathname)) return;
    evento.respondWith(caches.open(cacheActual).then(async cache =>
        (await cache.match(portada ? '/index.html' : url.pathname)) ?? fetch(solicitud)));
});
