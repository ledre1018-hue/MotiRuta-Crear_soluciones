import { solicitar } from './api.js';
import { crearCatalogo } from './catalogo.js';
import { crearRed } from './red.js';

const el = id => document.getElementById(id);
const hora = new Intl.DateTimeFormat('es-CO', {
    timeZone: 'America/Bogota', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'
});
const fecha = new Intl.DateTimeFormat('es-CO', {
    timeZone: 'America/Bogota', weekday: 'long', day: 'numeric', month: 'long'
});
const numero = new Intl.NumberFormat('es-CO');
const estados = {
    BIEN: ['Bien', 'good'], MUY_JUNTO: ['Muy junto', 'tight'],
    HUECO: ['Hueco', 'gap'], SIN_REFERENCIA: ['Sin referencia', 'neutral']
};
const tamano = 10;

let usuario;
let vinculos = [];
let puntos = [];
let punto;
let vinculo;
let planilla;
let estadoServicio;
let resumen;
let pasos;
let pagina = 0;
let vista = 'operation';
let vehiculos = [];
let vehiculo;
let pendiente;
let ocupado = false;
const catalogo = crearCatalogo(el, ejecutar, mensaje);
const red = crearRed(el, ejecutar, mensaje, opciones);

function mensaje(id, texto = '') {
    const campo = el(id);
    campo.textContent = texto;
    campo.hidden = !texto;
}

function nodo(etiqueta, texto, clase) {
    const elemento = document.createElement(etiqueta);
    elemento.textContent = texto;
    if (clase) elemento.className = clase;
    return elemento;
}

function opciones(campo, items, seleccionado, texto, vacio) {
    campo.replaceChildren(...items.map(item => new Option(texto(item), item.id)));
    if (!items.length) campo.add(new Option(vacio, ''));
    campo.value = seleccionado ?? '';
    campo.disabled = ocupado || !items.length || Boolean(pendiente);
}

function duracion(segundos) {
    if (segundos == null) return '—';
    const minutos = Math.floor(segundos / 60);
    const resto = segundos % 60;
    if (!minutos) return `${numero.format(resto)} s`;
    return resto ? `${minutos} min ${numero.format(resto)} s` : `${minutos} min`;
}

function sentido(valor) {
    return valor === 'IDA' ? 'Ida' : 'Vuelta';
}

function actualizarReloj() {
    el('today').textContent = fecha.format(new Date());
    if (!estadoServicio?.ultimoPaso) {
        el('elapsed').textContent = '—';
        return;
    }
    const diferencia = Date.parse(estadoServicio.horaServidor) - Date.parse(estadoServicio.ultimoPaso);
    el('elapsed').textContent = duracion(Math.max(0, Math.floor((diferencia + performance.now() - estadoServicio.capturado) / 1000)));
}

function mostrarConexion() {
    el('connection').textContent = navigator.onLine ? 'En línea' : 'Sin conexión';
    el('connection').classList.toggle('offline', !navigator.onLine);
}

function mostrarPasos() {
    const items = pasos?.items ?? [];
    const total = pasos?.totalElements ?? 0;
    el('history').replaceChildren(...items.map(paso => {
        const fila = document.createElement('tr');
        const bus = fila.insertCell();
        bus.append(nodo('strong', paso.numeroInterno), nodo('span', paso.placa, 'plate'));
        fila.insertCell().textContent = hora.format(new Date(paso.horaEvento));
        fila.insertCell().textContent = duracion(paso.intervaloRealSegundos);
        const [etiqueta, estilo] = paso.estado === 'ANULADO' ? ['Anulado', 'neutral'] : estados[paso.estadoIntervalo];
        fila.insertCell().append(nodo('span', etiqueta, `badge ${estilo}`));
        return fila;
    }));
    el('history-table').hidden = !items.length;
    el('history-empty').hidden = Boolean(items.length);
    el('history-empty').textContent = planilla ? 'Todavía no hay pasos en este servicio.' : 'Abre una planilla para empezar.';
    el('history-pages').hidden = total <= tamano;
    el('page-label').textContent = `Página ${pagina + 1} de ${Math.max(1, Math.ceil(total / tamano))}`;
    el('previous').disabled = ocupado || pagina === 0;
    el('next').disabled = ocupado || (pagina + 1) * tamano >= total;
}

function mostrarVehiculos() {
    el('vehicles').replaceChildren(...vehiculos.map(item => {
        const boton = nodo('button', '', 'secondary');
        boton.type = 'button';
        boton.append(nodo('strong', item.numeroInterno), nodo('span', item.placa));
        boton.setAttribute('aria-pressed', String(item.id === vehiculo?.id));
        boton.disabled = ocupado || Boolean(pendiente);
        boton.addEventListener('click', () => {
            vehiculo = item;
            for (const otro of el('vehicles').querySelectorAll('button')) {
                otro.setAttribute('aria-pressed', String(otro === boton));
            }
            el('register').disabled = !navigator.onLine;
        });
        return boton;
    }));
}

function mostrarResumen() {
    el('summary-content').hidden = !resumen;
    el('summary-empty').hidden = Boolean(resumen);
    el('summary-empty').textContent = planilla ? 'Resumen pendiente de cargar.' : 'Abre una planilla para consultar el resumen.';
    if (!resumen) return;
    const metricas = [
        ['Pasos válidos', resumen.totalPasosValidos], ['Bien', resumen.bien, 'good'],
        ['Muy juntos', resumen.muyJuntos, 'tight'], ['Huecos', resumen.huecos, 'gap'],
        ['Sin referencia', resumen.sinReferencia], ['Anulados', resumen.anulados]
    ];
    el('summary-metrics').replaceChildren(...metricas.map(([etiqueta, valor, estilo = 'neutral']) => {
        const tarjeta = nodo('div', '', `panel metric metric-${estilo}`);
        tarjeta.append(nodo('span', etiqueta), nodo('strong', numero.format(valor)));
        return tarjeta;
    }));
    el('summary-table').hidden = !resumen.grupos.length;
    el('summary-table-empty').hidden = Boolean(resumen.grupos.length);
    el('summary-rows').replaceChildren(...resumen.grupos.map(grupo => {
        const fila = document.createElement('tr');
        const celdas = [
            `${grupo.codigo} · ${sentido(grupo.sentido)}`, grupo.pasosValidos, grupo.bien, grupo.muyJuntos,
            grupo.huecos, grupo.sinReferencia, duracion(grupo.intervaloPromedioSegundos)
        ];
        for (const valor of celdas) fila.insertCell().textContent = valor;
        return fila;
    }));
}

function renderizar() {
    el('login').hidden = Boolean(usuario);
    el('workspace').hidden = !usuario;
    el('workspace').setAttribute('aria-busy', String(Boolean(usuario) && ocupado));
    el('login-form').querySelector('button').disabled = ocupado;
    if (!usuario) return;
    const abierta = planilla?.estado === 'ABIERTA';
    const bloqueado = ocupado || !navigator.onLine;
    const administrador = usuario.rol === 'ADMIN_EMPRESA';
    el('account-name').textContent = usuario.username;
    el('logout').disabled = ocupado;
    el('operation-tab').hidden = administrador;
    el('summary-tab').hidden = administrador;
    for (const tab of ['catalog', 'network']) {
        const boton = el(`${tab}-tab`);
        boton.hidden = !administrador;
        boton.disabled = bloqueado;
        el(`${tab}-view`).hidden = !administrador || vista !== tab;
        if (administrador && vista === tab) boton.setAttribute('aria-current', 'page');
        else boton.removeAttribute('aria-current');
    }
    el('service-panel').hidden = administrador;
    mostrarConexion();
    actualizarReloj();
    if (administrador) {
        el('page-title').textContent = vista === 'network' ? 'Rutas y relojes' : 'Catálogo de vehículos';
        for (const id of ['operation-view', 'summary-view', 'pending']) el(id).hidden = true;
        if (vista === 'network') red.renderizar(bloqueado);
        else catalogo.renderizar(bloqueado);
        return;
    }
    opciones(el('control-point'), puntos, punto, item => item.nombre, 'Sin puntos asignados');
    opciones(el('service'), serviciosDelPunto(), vinculo, item => `${item.codigo} · ${item.ruta} · ${sentido(item.sentido)}`, 'Sin servicios asignados');
    el('shift-status').textContent = abierta ? `Planilla #${planilla.id} abierta` : planilla ? `Planilla #${planilla.id} cerrada` : 'Sin planilla';
    el('shift-status').className = `badge ${abierta ? 'good' : 'neutral'}`;
    el('open-shift').hidden = abierta || !vinculo;
    el('open-shift').disabled = bloqueado || Boolean(pendiente);
    el('pending').hidden = !pendiente;
    el('retry').disabled = bloqueado;
    el('refresh').disabled = bloqueado || !punto;
    el('target').textContent = duracion(estadoServicio?.intervaloObjetivoSegundos);
    el('last-pass').textContent = estadoServicio?.ultimoPaso ? hora.format(new Date(estadoServicio.ultimoPaso)) : '—';
    el('registration-form').hidden = !abierta || !vinculo;
    el('registration-state').hidden = abierta && Boolean(vinculo);
    el('registration-state').textContent = abierta && !vinculo ? 'Ya no hay servicios asignados en este punto.'
        : planilla?.estado === 'CERRADA' ? 'Abre otra planilla para registrar vehículos.' : 'Abre una planilla para registrar vehículos.';
    el('vehicle-search').disabled = ocupado || Boolean(pendiente);
    el('search-button').disabled = bloqueado || Boolean(pendiente);
    el('register').disabled = bloqueado || Boolean(pendiente) || !vehiculo;
    el('close-shift').hidden = !abierta;
    el('close-shift').disabled = bloqueado || Boolean(pendiente);
    el('operation-view').hidden = vista !== 'operation';
    el('summary-view').hidden = vista !== 'summary';
    el('page-title').textContent = vista === 'operation' ? 'Planilla de pasos' : 'Resumen del turno';
    for (const tab of ['operation', 'summary']) {
        const boton = el(`${tab}-tab`);
        boton.disabled = ocupado;
        if (tab === vista) boton.setAttribute('aria-current', 'page');
        else boton.removeAttribute('aria-current');
    }
    mostrarPasos();
    mostrarVehiculos();
    mostrarResumen();
}

async function ejecutar(accion) {
    if (ocupado) return;
    ocupado = true;
    mensaje('workspace-error');
    mensaje('workspace-notice');
    mensaje('login-error');
    renderizar();
    try {
        await accion();
    } catch (error) {
        if (error.status === 401 && usuario) {
            limpiarSesion();
            mensaje('login-error', 'La sesión terminó. Ingresa de nuevo para continuar.');
        } else {
            mensaje(usuario ? 'workspace-error' : 'login-error', error.message || 'Ocurrió un error inesperado.');
        }
    } finally {
        ocupado = false;
        renderizar();
    }
}

function serviciosDelPunto() {
    return vinculos.filter(item => item.puntoControlId === punto);
}

function limpiarBusqueda() {
    vehiculos = [];
    vehiculo = undefined;
    el('vehicle-search').value = '';
    el('search-status').textContent = 'Busca un vehículo para seleccionarlo.';
}

function clavePendiente() {
    return `bustrack:paso:${usuario.id}`;
}

function guardarPendiente(valor) {
    if (valor) sessionStorage.setItem(clavePendiente(), JSON.stringify(valor));
    else sessionStorage.removeItem(clavePendiente());
    pendiente = valor;
}

function limpiarSesion() {
    usuario = undefined;
    vinculos = [];
    puntos = [];
    punto = vinculo = planilla = estadoServicio = resumen = pasos = pendiente = undefined;
    vista = 'operation';
    catalogo.limpiar();
    red.limpiar();
    limpiarBusqueda();
    for (const id of ['history', 'summary-rows', 'summary-metrics', 'vehicles', 'service', 'control-point']) {
        el(id).replaceChildren();
    }
    el('password').value = '';
}

async function iniciarSesion(identidad) {
    usuario = identidad;
    if (identidad.rol === 'ADMIN_EMPRESA') {
        vista = 'catalog';
        await catalogo.cargar();
        return;
    }
    pendiente = JSON.parse(sessionStorage.getItem(clavePendiente()) || 'null');
    await actualizarServicios();
}

async function listarPaginas(ruta, parametros = {}) {
    const items = [];
    let page = 0;
    let resultado;
    do {
        const consulta = new URLSearchParams({ ...parametros, size: 100, page });
        resultado = await solicitar(`${ruta}?${consulta}`);
        items.push(...resultado.items);
        page++;
    } while (resultado.items.length && items.length < resultado.totalElements);
    return items;
}

async function actualizarServicios() {
    const [asignados, abiertas] = await Promise.all([
        listarPaginas('/ruta-puntos-control'), listarPaginas('/planillas', { estado: 'ABIERTA' })
    ]);
    vinculos = asignados;
    const porPunto = new Map(vinculos.map(item => [item.puntoControlId, { id: item.puntoControlId, nombre: item.reloj }]));
    for (const turno of abiertas) {
        if (!porPunto.has(turno.puntoControlId)) {
            porPunto.set(turno.puntoControlId, { id: turno.puntoControlId, nombre: `Planilla #${turno.id} · Sin asignación` });
        }
    }
    puntos = [...porPunto.values()];
    const pendienteVinculo = vinculos.find(item => item.id === pendiente?.datos.rutaPuntoControlId);
    const pendienteTurno = abiertas.find(item => item.id === pendiente?.datos.planillaId);
    const actual = puntos.find(item => item.id === punto)?.id;
    await seleccionarPunto(pendienteVinculo?.puntoControlId ?? pendienteTurno?.puntoControlId ?? actual ?? puntos[0]?.id,
        pendienteVinculo?.id ?? vinculo);
}

async function seleccionarPunto(id, preferido) {
    punto = id;
    const disponibles = serviciosDelPunto();
    vinculo = disponibles.find(item => item.id === preferido)?.id ?? disponibles[0]?.id;
    limpiarBusqueda();
    await cargarPlanilla();
}

async function cargarPlanilla() {
    planilla = undefined;
    if (punto) {
        const filtro = `puntoControlId=${punto}&size=1`;
        const abiertas = await solicitar(`/planillas?estado=ABIERTA&${filtro}`);
        planilla = abiertas.items[0];
        if (!planilla) {
            const cerradas = await solicitar(`/planillas?estado=CERRADA&${filtro}`);
            planilla = cerradas.items[0];
        }
    }
    await cargarVista();
}

async function cargarVista() {
    pagina = 0;
    pasos = resumen = estadoServicio = undefined;
    await Promise.all([cargarPasos(), cargarEstado(), cargarResumen()]);
}

async function cargarEstado() {
    if (!vinculo) return;
    const estado = await solicitar(`/ruta-puntos-control/${vinculo}/estado`);
    estadoServicio = { ...estado, capturado: performance.now() };
}

async function cargarResumen() {
    if (planilla) resumen = await solicitar(`/planillas/${planilla.id}/resumen`);
}

async function cargarPasos() {
    if (planilla && vinculo) {
        pasos = await solicitar(`/pasos?planillaId=${planilla.id}&rutaPuntoControlId=${vinculo}&page=${pagina}&size=${tamano}`);
    }
}

async function enviarPaso() {
    const { datos, operacion } = pendiente;
    let paso;
    try {
        paso = await solicitar('/pasos', { metodo: 'POST', datos, operacion });
    } catch (error) {
        if ([400, 404, 409, 422].includes(error.status) || error.code === 'PUNTO_NO_ASIGNADO') guardarPendiente(undefined);
        throw error;
    }
    guardarPendiente(undefined);
    limpiarBusqueda();
    mensaje('workspace-notice', `Paso registrado a las ${hora.format(new Date(paso.horaEvento))}. ${estados[paso.estadoIntervalo][0]}.`);
    await cargarVista();
}

el('login-form').addEventListener('submit', evento => {
    evento.preventDefault();
    ejecutar(async () => {
        const datos = { username: el('username').value.trim(), password: el('password').value };
        const identidad = await solicitar('/auth/login', { metodo: 'POST', datos });
        el('password').value = '';
        await iniciarSesion(identidad);
    });
});
el('logout').addEventListener('click', () => ejecutar(async () => {
    await solicitar('/auth/logout', { metodo: 'POST' });
    limpiarSesion();
    renderizar();
    el('username').focus();
}));
el('control-point').addEventListener('change', evento => {
    const seleccionado = Number(evento.target.value);
    ejecutar(() => seleccionarPunto(seleccionado));
});
el('service').addEventListener('change', evento => {
    const seleccionado = Number(evento.target.value);
    ejecutar(async () => {
        vinculo = seleccionado;
        limpiarBusqueda();
        await cargarVista();
    });
});
el('open-shift').addEventListener('click', () => ejecutar(async () => {
    try {
        planilla = await solicitar('/planillas', { metodo: 'POST', datos: { puntoControlId: punto } });
    } catch (error) {
        if (error.code !== 'PLANILLA_ABIERTA') throw error;
        await cargarPlanilla();
        return;
    }
    vista = 'operation';
    await cargarVista();
    mensaje('workspace-notice', 'Planilla abierta.');
}));
el('refresh').addEventListener('click', () => ejecutar(actualizarServicios));
el('previous').addEventListener('click', () => ejecutar(async () => { pagina--; await cargarPasos(); }));
el('next').addEventListener('click', () => ejecutar(async () => { pagina++; await cargarPasos(); }));
el('registration-form').addEventListener('submit', evento => {
    evento.preventDefault();
    ejecutar(async () => {
        vehiculo = undefined;
        vehiculos = [];
        const consulta = el('vehicle-search').value.trim();
        const resultado = await solicitar(`/vehiculos?activo=true&size=12&q=${encodeURIComponent(consulta)}`);
        vehiculos = resultado.items;
        el('search-status').textContent = resultado.totalElements > vehiculos.length
            ? 'Escribe más caracteres para acotar la búsqueda.'
            : vehiculos.length ? 'Selecciona el vehículo que acaba de pasar.' : 'No se encontraron vehículos activos.';
    });
});
el('vehicle-search').addEventListener('input', () => {
    vehiculos = [];
    vehiculo = undefined;
    mostrarVehiculos();
    el('register').disabled = true;
    el('search-status').textContent = 'Busca un vehículo para seleccionarlo.';
});
el('register').addEventListener('click', () => ejecutar(async () => {
    if (pendiente || !vehiculo || planilla?.estado !== 'ABIERTA' || !vinculo || !navigator.onLine) return;
    guardarPendiente({
        operacion: crypto.randomUUID(),
        datos: { id: crypto.randomUUID(), planillaId: planilla.id, rutaPuntoControlId: vinculo, vehiculoId: vehiculo.id, origen: 'MANUAL' }
    });
    await enviarPaso();
}));
el('retry').addEventListener('click', () => ejecutar(enviarPaso));
el('operation-tab').addEventListener('click', () => { vista = 'operation'; renderizar(); });
el('catalog-tab').addEventListener('click', () => ejecutar(async () => { vista = 'catalog'; await catalogo.buscar(); }));
el('network-tab').addEventListener('click', () => ejecutar(async () => { vista = 'network'; await red.cargar(); }));
el('summary-tab').addEventListener('click', () => ejecutar(async () => { vista = 'summary'; await cargarResumen(); }));
el('close-shift').addEventListener('click', () => {
    const dialogo = el('close-dialog');
    dialogo.returnValue = '';
    dialogo.showModal();
});
el('close-dialog').addEventListener('close', evento => {
    if (evento.target.returnValue !== 'close' || pendiente || !navigator.onLine) return;
    ejecutar(async () => {
        planilla = await solicitar(`/planillas/${planilla.id}/cierre`, { metodo: 'POST', datos: { version: planilla.version } });
        await cargarResumen();
        mensaje('workspace-notice', `Planilla cerrada a las ${hora.format(new Date(planilla.cierre))}.`);
    });
});
window.addEventListener('online', renderizar);
window.addEventListener('offline', renderizar);
setInterval(actualizarReloj, 1000);
ejecutar(async () => {
    try {
        await iniciarSesion(await solicitar('/auth/me'));
    } catch (error) {
        if (error.status !== 401) throw error;
    }
});
