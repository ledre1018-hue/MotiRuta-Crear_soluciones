export class ErrorApi extends Error {
    constructor(status, message, code) {
        super(message);
        this.status = status;
        this.code = code;
    }
}

let csrf;

export async function solicitar(ruta, { metodo = 'GET', datos, operacion } = {}) {
    const encabezados = new Headers({ Accept: 'application/json, application/problem+json' });
    if (metodo !== 'GET') {
        csrf ??= await solicitar('/auth/csrf');
        encabezados.set(csrf.headerName, csrf.token);
    }
    if (datos !== undefined) encabezados.set('Content-Type', 'application/json');
    if (operacion) encabezados.set('Idempotency-Key', operacion);

    let respuesta;
    try {
        respuesta = await fetch(`/api/v1${ruta}`, {
            method: metodo, headers: encabezados, cache: 'no-store',
            body: datos === undefined ? undefined : JSON.stringify(datos),
            signal: AbortSignal.timeout(15000)
        });
    } catch {
        throw new ErrorApi(0, 'No se pudo confirmar la respuesta del servidor. Comprueba la conexión.');
    }
    if (respuesta.status === 401 || respuesta.status === 403 || ruta === '/auth/login' || ruta === '/auth/logout') {
        csrf = undefined;
    }
    if (respuesta.status === 204) return null;
    const json = await respuesta.json().catch(() => null);
    if (!respuesta.ok) {
        throw new ErrorApi(respuesta.status, json?.detail || 'El servidor no pudo completar la operación.', json?.code);
    }
    if (json === null) throw new ErrorApi(0, 'La respuesta del servidor está incompleta. Vuelve a intentarlo.');
    return json;
}
