const cacheActual = 'bustrack-app-v3';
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
    evento.respondWith((async () => {
        const cache = await caches.open(cacheActual);
        if (portada) {
            // Network-first para la portada: un despliegue nuevo no debe quedar
            // oculto tras una copia cacheada vieja; la caché solo cubre el offline.
            try {
                const respuesta = await fetch(solicitud);
                if (respuesta.ok) await cache.put('/index.html', respuesta.clone());
                return respuesta;
            } catch {
                return cache.match('/index.html');
            }
        }
        // Resto de assets: respuesta inmediata desde caché y revalidación en
        // segundo plano (stale-while-revalidate) para recoger despliegues.
        const previa = await cache.match(url.pathname);
        const red = fetch(solicitud).then(respuesta => {
            if (respuesta.ok) cache.put(url.pathname, respuesta.clone());
            return respuesta;
        }).catch(() => previa);
        return previa ?? red;
    })());
});
