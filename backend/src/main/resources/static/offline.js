let apertura;

export function almacenamientoDisponible() {
    return 'indexedDB' in globalThis;
}

function abrir() {
    if (!apertura) {
        apertura = new Promise((resolve, reject) => {
            const solicitud = indexedDB.open('bustrack-offline', 1);
            solicitud.onupgradeneeded = () => {
                const base = solicitud.result;
                base.createObjectStore('contexto');
                base.createObjectStore('cola', { keyPath: 'operacionId' }).createIndex('usuario', 'usuarioId');
            };
            solicitud.onsuccess = () => {
                const base = solicitud.result;
                base.onversionchange = () => { base.close(); apertura = undefined; };
                resolve(base);
            };
            solicitud.onerror = () => reject(solicitud.error);
            solicitud.onblocked = () => reject(new Error('Cierra las otras pestañas de BusTrack para actualizar el almacenamiento.'));
        }).catch(error => { apertura = undefined; throw error; });
    }
    return apertura;
}

async function usar(nombre, modo, ejecutar) {
    const base = await abrir();
    return new Promise((resolve, reject) => {
        const transaccion = base.transaction(nombre, modo);
        const solicitud = ejecutar(transaccion.objectStore(nombre));
        transaccion.oncomplete = () => resolve(solicitud?.result);
        transaccion.onerror = () => reject(transaccion.error ?? new Error('No se pudo acceder al almacenamiento local.'));
        transaccion.onabort = () => reject(transaccion.error ?? new Error('No se pudo guardar en este dispositivo.'));
    });
}

export function leerContexto() {
    return usar('contexto', 'readonly', store => store.get('actual'));
}

export function guardarContexto(contexto) {
    return usar('contexto', 'readwrite', store => contexto ? store.put(contexto, 'actual') : store.delete('actual'));
}

export async function leerCola(usuarioId) {
    const entradas = await usar('cola', 'readonly', store => store.index('usuario').getAll(usuarioId));
    return entradas.sort((a, b) => a.orden - b.orden || a.operacionId.localeCompare(b.operacionId));
}

export function agregarOperacion(entrada) {
    return usar('cola', 'readwrite', store => store.add(entrada));
}

export function resolverOperacion(id, error) {
    return usar('cola', 'readwrite', store => {
        if (error === undefined) return store.delete(id);
        const solicitud = store.get(id);
        solicitud.onsuccess = () => {
            if (solicitud.result) store.put({ ...solicitud.result, error });
        };
        return solicitud;
    });
}
