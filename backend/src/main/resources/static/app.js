import { ErrorApi, solicitar } from './api.js';
import { crearCatalogo } from './catalogo.js';
import { crearRed } from './red.js';
import { agregarOperacion, almacenamientoDisponible, guardarContexto, leerCola, leerContexto, resolverOperacion } from './offline.js';

const el = id => document.getElementById(id);
const hora = new Intl.DateTimeFormat('es-CO', {
    timeZone: 'America/Bogota', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'
});
const fecha = new Intl.DateTimeFormat('es-CO', {
    timeZone: 'America/Bogota', weekday: 'long', day: 'numeric', month: 'long'
});
const fechaHora = new Intl.DateTimeFormat('es-CO', {
    timeZone: 'America/Bogota', dateStyle: 'short', timeStyle: 'medium'
});
const fechaFormulario = new Intl.DateTimeFormat('es-CO', {
    timeZone: 'America/Bogota', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'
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
let esperadas;
let paginaEsperadas = 0;
let pagina = 0;
let vista = 'operation';
let vehiculos = [];
let vehiculo;
let pendiente;
let cola = [];
let contexto;
let catalogoLocal;
let turnosAbiertos = [];
let sinServidor = false;
let almacenamiento = almacenamientoDisponible();
let falloPreparacionOffline = false;
const vigenciaOffline = 24 * 60 * 60 * 1000;
const canalCola = almacenamiento && typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel('bustrack-cola') : null;
let edicion;
let auditoria;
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

function etiquetaServicio(item) {
    return `${item.codigo} · ${item.ruta} · ${sentido(item.sentido)}`;
}

function actualizarReloj() {
    el('today').textContent = fecha.format(new Date());
    if (!estadoServicio?.ultimoPaso) {
        el('elapsed').textContent = '—';
        return;
    }
    const diferencia = Date.parse(estadoServicio.horaServidor) - Date.parse(estadoServicio.ultimoPaso);
    el('elapsed').textContent = duracion(Math.max(0, Math.floor((diferencia + Date.now() - estadoServicio.capturado) / 1000)));
}

function enLinea() {
    return navigator.onLine && !sinServidor;
}

function puedeRegistrar() {
    return planilla?.estado === 'ABIERTA' && Boolean(vinculo)
        && (enLinea() || (almacenamiento && contexto?.vence > Date.now()));
}

function turnoConPendientes() {
    return Boolean(pendiente) || cola.some(item => item.planillaId === planilla?.id);
}

function mostrarConexion() {
    el('connection').textContent = enLinea() ? 'En línea' : 'Sin conexión';
    el('connection').classList.toggle('offline', !enLinea());
}

function mostrarCola() {
    el('sync-queue').hidden = !almacenamiento && !cola.length;
    const conflictos = cola.filter(item => item.error);
    const texto = cola.length ? `${cola.length - conflictos.length} por enviar · ${conflictos.length} por resolver`
        : disponibilidadOffline();
    el('sync-status').textContent = texto;
    el('sync-now').disabled = ocupado || !navigator.onLine || !cola.some(item => !item.error);
    el('sync-items').replaceChildren(...cola.map(item => {
        const fila = nodo('li', '');
        const contenido = nodo('div', '', 'network-item');
        contenido.append(nodo('strong', item.etiqueta), nodo('span',
            `${fechaHora.format(new Date(item.orden))} · ${item.error ?? 'Pendiente de validar'}`, 'muted'));
        fila.append(contenido);
        if (item.error) {
            const acciones = nodo('div', '', 'sync-actions');
            const reintentar = nodo('button', 'Reintentar', 'secondary');
            reintentar.type = 'button';
            reintentar.disabled = ocupado || !navigator.onLine;
            reintentar.addEventListener('click', () => ejecutar(async () => {
                await resolverOperacion(item.operacionId, null);
                await reanudar();
            }));
            const descartar = nodo('button', 'Descartar', 'secondary');
            descartar.type = 'button';
            descartar.disabled = ocupado;
            descartar.addEventListener('click', () => {
                if (window.confirm('¿Descartar este registro local? Se eliminará de la cola de sincronización.')) {
                    ejecutar(async () => {
                        await resolverOperacion(item.operacionId);
                        await actualizarCola(true);
                    });
                }
            });
            acciones.append(reintentar, descartar);
            fila.append(acciones);
        }
        return fila;
    }));
}

function disponibilidadOffline() {
    if (planilla?.estado !== 'ABIERTA' || !vinculo) return 'Abre la planilla en línea para preparar el modo sin conexión.';
    if (!contexto || contexto.vence <= Date.now() || !contexto.turno.some(turno => turno.id === planilla.id)) {
        return 'Conéctate para preparar esta planilla y descargar el catálogo.';
    }
    if (navigator.serviceWorker?.controller) return 'Planilla lista para reabrir sin conexión.';
    if (!navigator.serviceWorker) return 'Catálogo guardado. Abre BusTrack por HTTPS para poder reabrir la planilla sin señal.';
    if (falloPreparacionOffline) return 'Catálogo guardado. Recarga BusTrack en línea para preparar la reapertura sin señal.';
    return 'Catálogo guardado. Preparando la reapertura sin conexión…';
}

function mostrarPasos() {
    const items = pasos?.items ?? [];
    const total = pasos?.totalElements ?? 0;
    el('history').replaceChildren(...items.map(paso => {
        const fila = document.createElement('tr');
        const bus = fila.insertCell();
        bus.append(nodo('strong', paso.numeroInterno), nodo('span', paso.placa, 'plate'));
        const detalle = nodo('button', 'Detalle', 'quiet step-detail');
        detalle.type = 'button';
        detalle.disabled = ocupado;
        detalle.setAttribute('aria-label', `Detalle del vehículo ${paso.numeroInterno} a las ${hora.format(new Date(paso.horaEvento))}`);
        detalle.addEventListener('click', () => abrirDetalle(paso));
        bus.append(detalle);
        fila.insertCell().textContent = hora.format(new Date(paso.horaEvento));
        fila.insertCell().textContent = paso.estado === 'ANULADO' ? '—' : duracion(paso.intervaloRealSegundos);
        const [etiqueta, estilo] = paso.estado === 'ANULADO' ? ['Anulado', 'neutral'] : estados[paso.estadoIntervalo];
        fila.insertCell().append(nodo('span', etiqueta, `badge ${estilo}`));
        return fila;
    }));
    el('history-table').hidden = !items.length;
    el('history-empty').hidden = Boolean(items.length);
    el('history-empty').textContent = planilla ? 'Todavía no hay pasos en este servicio.' : 'Abre una planilla para empezar.';
    el('history-pages').hidden = total <= tamano;
    el('page-label').textContent = `Página ${pagina + 1} de ${Math.max(1, Math.ceil(total / tamano))}`;
    el('previous').disabled = ocupado || !enLinea() || pagina === 0;
    el('next').disabled = ocupado || !enLinea() || (pagina + 1) * tamano >= total;
}

function servicioActual() {
    return vinculos.find(item => item.id === vinculo);
}

function mostrarDespacho(bloqueado, abierta) {
    const despacho = servicioActual()?.tipo === 'DESPACHO';
    el('dispatch').hidden = !despacho;
    el('dispatch').disabled = bloqueado || Boolean(pendiente) || !vehiculo;
    el('dispatch-times').hidden = !despacho;
    for (const [id, valor] of [['last-departure', estadoServicio?.ultimaSalida],
        ['suggested-departure', estadoServicio?.proximaSalidaSugerida]]) {
        el(id).textContent = valor ? fechaHora.format(new Date(valor)) : '—';
    }

    const items = esperadas?.items ?? [];
    el('expected').hidden = !esperadas;
    el('expected-empty').hidden = Boolean(items.length);
    el('expected-table').hidden = !items.length;
    el('expected-rows').replaceChildren(...items.map(viaje => {
        const fila = document.createElement('tr');
        fila.insertCell().append(nodo('strong', viaje.numeroInterno), nodo('span', viaje.placa, 'plate'));
        fila.insertCell().textContent = fechaHora.format(new Date(viaje.salida));
        fila.insertCell().textContent = viaje.eta ? fechaHora.format(new Date(viaje.eta)) : 'Sin estimación';
        const boton = nodo('button', 'Seleccionar', 'secondary');
        boton.type = 'button';
        boton.disabled = bloqueado || !abierta || Boolean(pendiente);
        boton.setAttribute('aria-pressed', String(vehiculo?.viajeId === viaje.viajeId));
        boton.setAttribute('aria-label', `Seleccionar viaje del vehículo ${viaje.numeroInterno}`);
        boton.addEventListener('click', () => {
            vehiculo = { ...viaje, id: viaje.vehiculoId };
            vehiculos = [vehiculo];
            el('vehicle-search').value = '';
            el('search-status').textContent = `Vehículo ${viaje.numeroInterno} seleccionado con viaje #${viaje.viajeId}.`;
            renderizar();
            el('register').focus();
        });
        fila.insertCell().append(boton);
        return fila;
    }));
    const total = Math.ceil((esperadas?.totalElements ?? 0) / tamano);
    el('expected-pages').hidden = total <= 1;
    el('expected-page-label').textContent = `Página ${paginaEsperadas + 1} de ${total}`;
    el('expected-previous').disabled = bloqueado || paginaEsperadas === 0;
    el('expected-next').disabled = bloqueado || paginaEsperadas + 1 >= total;
}

function abrirDetalle(paso, abrir = true) {
    const vehiculo = { id: paso.vehiculoId, placa: paso.placa, numeroInterno: paso.numeroInterno };
    el('step-form').reset();
    el('step-id').value = paso.id;
    el('step-trip').hidden = paso.viajeId == null;
    const disponibles = serviciosDelPunto();
    const servicio = disponibles.find(item => item.id === paso.rutaPuntoControlId);
    el('step-current').textContent = `${vehiculo.numeroInterno} · ${vehiculo.placa} · ${fechaHora.format(new Date(paso.horaEvento))}`
        + (servicio ? ` · ${etiquetaServicio(servicio)}` : '') + (paso.estado === 'ANULADO' ? ' · Anulado' : '');
    el('step-service').replaceChildren(...disponibles.map(item => new Option(etiquetaServicio(item), item.id)));
    el('step-service').value = paso.rutaPuntoControlId;
    const partes = Object.fromEntries(fechaFormulario.formatToParts(new Date(paso.horaEvento)).map(item => [item.type, item.value]));
    el('step-time').value = `${partes.year}-${partes.month}-${partes.day}T${partes.hour}:${partes.minute}:${partes.second}`;
    edicion = { paso, horaInicial: el('step-time').value, editable: Boolean(servicio) && paso.estado === 'VALIDO' };
    mostrarVehiculosCorreccion([vehiculo], vehiculo.id);
    mensaje('step-error');
    mostrarEdicion();
    if (abrir) el('step-dialog').showModal();
}

function mostrarVehiculosCorreccion(items, seleccionado) {
    el('step-vehicle').replaceChildren(...items.map(item => new Option(`${item.numeroInterno} · ${item.placa}`, item.id)));
    el('step-vehicle').value = seleccionado;
}

function mostrarEdicion() {
    if (!edicion) return;
    const editable = edicion.editable && planilla?.estado === 'ABIERTA';
    const anular = el('step-action').value === 'cancel';
    el('step-edit').hidden = !editable;
    const puedeEditar = enLinea() || puedeRegistrar();
    el('step-fields').disabled = !editable || ocupado || !puedeEditar || Boolean(edicion.intento);
    el('step-correction').hidden = anular;
    el('step-confirmation').hidden = !anular;
    el('step-time').required = !anular;
    el('step-save').hidden = !editable;
    el('step-save').disabled = ocupado || !puedeEditar || Boolean(pendiente) || (Boolean(edicion.intento) && !enLinea())
        || cola.some(item => item.payload.pasoId === edicion.paso.id);
    el('step-save').textContent = edicion.intento ? 'Reintentar envío' : anular ? 'Confirmar anulación' : 'Guardar corrección';
    el('step-close').disabled = ocupado;
}

async function guardarEdicion() {
    if (!edicion?.editable || pendiente || !puedeRegistrar() || cola.some(item => item.payload.pasoId === edicion.paso.id)) return;
    const paso = edicion.paso;
    const anular = el('step-action').value === 'cancel';
    const ruta = `/pasos/${paso.id}`;
    if (!edicion.intento) {
        const motivo = el('step-reason').value.trim();
        if (!motivo) {
            mensaje('step-error', 'Escribe el motivo de la operación.');
            return;
        }
        const datos = { version: paso.version, motivo };
        if (!anular) {
            const vehiculoId = Number(el('step-vehicle').value);
            const rutaPuntoControlId = Number(el('step-service').value);
            const horaLocal = el('step-time').value;
            if (vehiculoId !== paso.vehiculoId) datos.vehiculoId = vehiculoId;
            if (rutaPuntoControlId !== paso.rutaPuntoControlId) datos.rutaPuntoControlId = rutaPuntoControlId;
            if (horaLocal !== edicion.horaInicial) datos.horaEvento = new Date(`${horaLocal}-05:00`).toISOString();
            if (paso.viajeId != null && el('step-remove-trip').checked) datos.viajeId = null;
        }
        if (!enLinea()) {
            await encolar(anular ? 'ANULAR_PASO' : 'CORREGIR_PASO', { ...datos, pasoId: paso.id },
                `${anular ? 'Anulación' : 'Corrección'} · ${paso.numeroInterno} · Planilla #${paso.planillaId}`);
            el('step-dialog').close();
            edicion = undefined;
            return;
        }
        edicion.intento = { metodo: anular ? 'POST' : 'PATCH', datos, operacion: crypto.randomUUID() };
    }
    mensaje('step-error');
    try {
        await solicitar(anular ? `${ruta}/anulaciones` : ruta, edicion.intento);
    } catch (error) {
        if (error.status === 401) throw error;
        if (error.status !== 0 && error.status < 500) edicion.intento = undefined;
        if (['VERSION_CONFLICT', 'PASO_ANULADO', 'PLANILLA_CERRADA'].includes(error.code)) {
            const [actual, turno] = await Promise.all([solicitar(ruta), solicitar(`/planillas/${paso.planillaId}`)]);
            planilla = turno;
            const vehiculo = await solicitar(`/vehiculos/${actual.vehiculoId}`);
            abrirDetalle({ ...actual, placa: vehiculo.placa, numeroInterno: vehiculo.numeroInterno }, false);
            await cargarVista();
        }
        mensaje('step-error', error.message);
        return;
    }
    el('step-dialog').close();
    edicion = undefined;
    mensaje('workspace-notice', anular ? 'Paso anulado.' : 'Paso corregido.');
    await cargarVista();
}

function mostrarAuditoria(bloqueado) {
    const eventos = auditoria?.items ?? [];
    el('audit-id').disabled = bloqueado;
    el('audit-search').disabled = bloqueado;
    el('audit-empty').hidden = !auditoria || Boolean(eventos.length);
    el('audit-empty').textContent = 'Este paso no tiene cambios registrados.';
    const etiquetas = { CORRECCION: 'Corrección', ANULACION: 'Anulación', RECALCULO: 'Recálculo' };
    el('audit-events').replaceChildren(...eventos.map(evento => {
        const fila = nodo('li', '');
        const detalle = nodo('details', '');
        detalle.append(nodo('summary', 'Ver datos anteriores y posteriores'),
            nodo('h3', 'Antes'), nodo('pre', JSON.stringify(evento.datosAntes, null, 2)),
            nodo('h3', 'Después'), nodo('pre', JSON.stringify(evento.datosDespues, null, 2)));
        fila.append(nodo('strong', etiquetas[evento.tipo]),
            nodo('p', `${fechaHora.format(new Date(evento.fecha))} · ${evento.username ?? 'Proceso automático'}`, 'muted'),
            nodo('p', evento.motivo), detalle);
        return fila;
    }));
    const total = Math.ceil((auditoria?.totalElements ?? 0) / tamano);
    el('audit-pages').hidden = total <= 1;
    el('audit-page-label').textContent = auditoria ? `Página ${auditoria.page + 1} de ${total}` : '';
    el('audit-previous').disabled = bloqueado || !auditoria?.page;
    el('audit-next').disabled = bloqueado || (auditoria?.page ?? 0) + 1 >= total;
}

async function cargarAuditoria(id, page = 0) {
    auditoria = undefined;
    const resultado = await solicitar(`/pasos/${encodeURIComponent(id)}/auditoria?page=${page}&size=${tamano}`);
    auditoria = { ...resultado, id };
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
            el('register').disabled = !puedeRegistrar();
            mostrarDespacho(!enLinea(), planilla?.estado === 'ABIERTA');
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
    const bloqueado = ocupado || !enLinea();
    const administrador = usuario.rol === 'ADMIN_EMPRESA';
    el('account-name').textContent = usuario.username;
    el('logout').disabled = ocupado;
    el('operation-tab').hidden = administrador;
    el('summary-tab').hidden = administrador;
    for (const tab of ['catalog', 'network', 'audit']) {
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
        const titulos = { network: 'Rutas y relojes', audit: 'Auditoría de pasos', catalog: 'Catálogo de vehículos' };
        el('page-title').textContent = titulos[vista];
        for (const id of ['operation-view', 'summary-view', 'pending', 'sync-queue']) el(id).hidden = true;
        if (vista === 'network') red.renderizar(bloqueado);
        else if (vista === 'audit') mostrarAuditoria(bloqueado);
        else catalogo.renderizar(bloqueado);
        return;
    }
    opciones(el('control-point'), puntos, punto, item => item.nombre, 'Sin puntos asignados');
    opciones(el('service'), serviciosDelPunto(), vinculo, etiquetaServicio, 'Sin servicios asignados');
    el('shift-status').textContent = abierta ? `Planilla #${planilla.id} abierta` : planilla ? `Planilla #${planilla.id} cerrada` : 'Sin planilla';
    el('shift-status').className = `badge ${abierta ? 'good' : 'neutral'}`;
    el('open-shift').hidden = abierta || !vinculo;
    el('open-shift').disabled = bloqueado || Boolean(pendiente);
    el('pending').hidden = !pendiente;
    el('pending-title').textContent = pendiente?.salida ? 'Salida por confirmar' : 'Registro por confirmar';
    el('retry').disabled = ocupado || !navigator.onLine;
    el('refresh').disabled = ocupado || !navigator.onLine || !punto;
    el('target').textContent = duracion(estadoServicio?.intervaloObjetivoSegundos);
    el('last-pass').textContent = estadoServicio?.ultimoPaso ? hora.format(new Date(estadoServicio.ultimoPaso)) : '—';
    el('registration-form').hidden = !abierta || !vinculo;
    el('registration-state').hidden = puedeRegistrar();
    el('registration-state').textContent = abierta && vinculo && !enLinea() ? 'Conéctate para actualizar el catálogo y la autorización local.'
        : abierta && !vinculo ? 'Ya no hay servicios asignados en este punto.'
        : planilla?.estado === 'CERRADA' ? 'Abre otra planilla para registrar vehículos.' : 'Abre una planilla para registrar vehículos.';
    el('vehicle-search').disabled = ocupado || Boolean(pendiente);
    el('search-button').disabled = ocupado || Boolean(pendiente) || !puedeRegistrar();
    el('register').disabled = ocupado || Boolean(pendiente) || !vehiculo || !puedeRegistrar();
    el('close-shift').hidden = !abierta;
    el('close-shift').disabled = bloqueado || turnoConPendientes();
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
    mostrarDespacho(bloqueado, abierta);
    mostrarVehiculos();
    mostrarResumen();
    mostrarEdicion();
    mostrarCola();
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
            await quitarContexto();
            limpiarSesion();
            mensaje('login-error', 'La sesión terminó. Ingresa de nuevo para continuar.');
        } else {
            if (error.status === 0) {
                sinServidor = true;
                if (usuario?.rol === 'PLANILLERO' && !pasos) await cargarVista();
            }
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

async function actualizarCola(notificar = false) {
    cola = almacenamiento && usuario ? await leerCola(usuario.id) : [];
    if (notificar) canalCola?.postMessage(usuario.id);
}

async function encolar(tipo, payload, etiqueta, planillaId = planilla.id) {
    await agregarOperacion({ operacionId: crypto.randomUUID(), tipo, payload, etiqueta,
        usuarioId: usuario.id, planillaId, orden: Date.now() });
    await actualizarCola(true);
    mensaje('workspace-notice', 'Registro guardado en este dispositivo. Pendiente de validar.');
}

async function sincronizarCola() {
    if (!almacenamiento || !enLinea()) return 0;
    await actualizarCola();
    let aplicadas = 0;
    let lote = cola.filter(item => !item.error).slice(0, 50);
    if (lote.length) await confirmarIdentidad();
    while (lote.length && enLinea()) {
        const datos = { operaciones: lote.map(({ operacionId, tipo, payload }) => ({ operacionId, tipo, payload })) };
        const opciones = { metodo: 'POST', datos };
        let respuesta;
        try {
            respuesta = await solicitar('/sincronizacion/operaciones', opciones);
        } catch (error) {
            if (error.status !== 403) throw error;
            await confirmarIdentidad();
            respuesta = await solicitar('/sincronizacion/operaciones', opciones);
        }
        const resultados = new Map(respuesta.resultados.map(item => [item.operacionId, item]));
        for (const entrada of lote) {
            const item = resultados.get(entrada.operacionId);
            if (item?.estado === 'APLICADA' || item?.estado === 'YA_APLICADA') {
                await resolverOperacion(item.operacionId);
                aplicadas++;
            } else if (item?.detalle && ['CONFLICTO', 'RECHAZADA', 'DEPENDENCIA_PENDIENTE'].includes(item.estado)) {
                await resolverOperacion(item.operacionId, item.detalle);
            } else {
                await actualizarCola(true);
                throw new ErrorApi(0, 'No se pudo confirmar toda la sincronización. Puedes reintentar.');
            }
        }
        await actualizarCola(true);
        lote = cola.filter(item => !item.error).slice(0, 50);
    }
    if (aplicadas) mensaje('workspace-notice', `${aplicadas} operaciones confirmadas por el servidor.`);
    return aplicadas;
}

async function confirmarIdentidad() {
    const actual = await solicitar('/auth/me');
    if (actual.id !== usuario?.id || actual.rol !== usuario?.rol) {
        throw new ErrorApi(401, 'La cuenta de esta pestaña cambió. Ingresa de nuevo.');
    }
}

async function quitarContexto() {
    contexto = undefined;
    if (almacenamiento) await guardarContexto(null).catch(() => { almacenamiento = false; });
}

async function guardarCopiaLocal() {
    if (!almacenamiento || !enLinea() || usuario?.rol !== 'PLANILLERO' || !catalogoLocal) return;
    const { id, username, rol } = usuario;
    const copia = {
        usuario: { id, username, rol }, puntos, vinculos, turno: turnosAbiertos, catalogo: catalogoLocal,
        seleccion: { punto, vinculo, planilla, pasos, resumen, estadoServicio, pagina }, vence: Date.now() + vigenciaOffline
    };
    try {
        await guardarContexto(copia);
        contexto = copia;
    } catch {
        mensaje('workspace-error', 'No se pudo guardar la planilla para usarla sin conexión.');
    }
}

async function prepararCatalogo() {
    if (!almacenamiento) return;
    catalogoLocal = (await listarPaginas('/vehiculos', { activo: true }))
        .map(({ id, placa, numeroInterno }) => ({ id, placa, numeroInterno }));
    await guardarCopiaLocal();
}

function buscarCatalogoLocal(consulta) {
    const texto = consulta.toUpperCase();
    const placa = texto.replace(/[\s-]/g, '');
    const items = (catalogoLocal ?? []).filter(item => item.numeroInterno.toUpperCase().includes(texto)
        || (placa && item.placa.toUpperCase().includes(placa)));
    return { items: items.slice(0, 12), totalElements: items.length };
}

async function recuperarSinConexion() {
    if (!almacenamiento) return false;
    contexto = await leerContexto();
    if (contexto?.usuario?.rol !== 'PLANILLERO' || contexto.vence <= Date.now()) return false;
    usuario = contexto.usuario;
    puntos = contexto.puntos;
    vinculos = contexto.vinculos;
    turnosAbiertos = contexto.turno;
    catalogoLocal = contexto.catalogo;
    ({ punto, vinculo, planilla, pasos, resumen, estadoServicio, pagina } = contexto.seleccion);
    pendiente = JSON.parse(sessionStorage.getItem(clavePendiente()) || 'null');
    await actualizarCola();
    return true;
}

async function reanudar() {
    if (!navigator.onLine || !usuario) return;
    await confirmarIdentidad();
    const volver = sinServidor;
    sinServidor = false;
    const aplicadas = await sincronizarCola();
    if (usuario.rol === 'PLANILLERO' && (volver || aplicadas)) {
        await actualizarServicios();
        if (volver) await prepararCatalogo();
    }
}

function limpiarSesion() {
    usuario = undefined;
    vinculos = [];
    puntos = [];
    cola = [];
    turnosAbiertos = [];
    contexto = catalogoLocal = undefined;
    punto = vinculo = planilla = estadoServicio = resumen = pasos = esperadas = pendiente = undefined;
    edicion = auditoria = undefined;
    if (el('step-dialog').open) el('step-dialog').close();
    el('audit-id').value = '';
    el('audit-events').replaceChildren();
    vista = 'operation';
    catalogo.limpiar();
    red.limpiar();
    limpiarBusqueda();
    for (const id of ['history', 'expected-rows', 'summary-rows', 'summary-metrics', 'vehicles', 'service', 'control-point', 'sync-items']) {
        el(id).replaceChildren();
    }
    el('password').value = '';
}

async function iniciarSesion(identidad) {
    if (almacenamiento) {
        try {
            contexto = await leerContexto();
            if (contexto && contexto.usuario?.id !== identidad.id) await quitarContexto();
        } catch {
            almacenamiento = false;
        }
    }
    usuario = identidad;
    sinServidor = false;
    if (identidad.rol === 'ADMIN_EMPRESA') {
        await quitarContexto();
        vista = 'catalog';
        await catalogo.cargar();
        return;
    }
    pendiente = JSON.parse(sessionStorage.getItem(clavePendiente()) || 'null');
    await sincronizarCola();
    await actualizarServicios();
    await prepararCatalogo();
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
    turnosAbiertos = abiertas;
    const porPunto = new Map(vinculos.map(item => [item.puntoControlId, { id: item.puntoControlId, nombre: item.reloj }]));
    for (const turno of abiertas) {
        if (!porPunto.has(turno.puntoControlId)) {
            porPunto.set(turno.puntoControlId, { id: turno.puntoControlId, nombre: `Planilla #${turno.id} · Sin asignación` });
        }
    }
    puntos = [...porPunto.values()];
    const pendienteVinculo = vinculos.find(item => item.id === (pendiente?.vinculoId ?? pendiente?.datos.rutaPuntoControlId));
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
    if (!enLinea()) {
        planilla = turnosAbiertos.find(item => item.puntoControlId === punto);
        await cargarVista();
        return;
    }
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
    paginaEsperadas = 0;
    if (!enLinea()) {
        const seleccion = contexto?.seleccion;
        if (seleccion && seleccion.planilla?.id === planilla?.id && seleccion.vinculo === vinculo) {
            ({ pasos, resumen, estadoServicio, pagina } = seleccion);
        } else {
            pasos = resumen = estadoServicio = undefined;
        }
        esperadas = undefined;
        return;
    }
    pasos = resumen = estadoServicio = esperadas = undefined;
    await Promise.all([cargarPasos(), cargarEstado(), cargarResumen(), cargarEsperadas()]);
    if (planilla) {
        turnosAbiertos = turnosAbiertos.filter(item => item.puntoControlId !== planilla.puntoControlId);
        if (planilla.estado === 'ABIERTA') turnosAbiertos.push(planilla);
    }
    await guardarCopiaLocal();
}

async function cargarEstado() {
    if (!vinculo) return;
    const estado = await solicitar(`/ruta-puntos-control/${vinculo}/estado`);
    estadoServicio = { ...estado, capturado: Date.now() };
}

async function cargarResumen() {
    if (enLinea() && planilla) resumen = await solicitar(`/planillas/${planilla.id}/resumen`);
}

async function cargarPasos() {
    if (enLinea() && planilla && vinculo) {
        pasos = await solicitar(`/pasos?planillaId=${planilla.id}&rutaPuntoControlId=${vinculo}&page=${pagina}&size=${tamano}`);
    }
}

async function cargarEsperadas(pagina = 0) {
    if (!vinculo) return;
    esperadas = await solicitar(`/ruta-puntos-control/${vinculo}/esperadas?page=${pagina}&size=${tamano}`);
    paginaEsperadas = pagina;
}

async function enviarRegistro() {
    const { datos, operacion, salida } = pendiente;
    let registro;
    try {
        registro = await solicitar(salida ? '/viajes' : '/pasos', { metodo: 'POST', datos, operacion });
    } catch (error) {
        if ([400, 404, 409, 422].includes(error.status) || ['PUNTO_NO_ASIGNADO', 'DESPACHO_NO_ASIGNADO'].includes(error.code)) {
            guardarPendiente(undefined);
        }
        throw error;
    }
    guardarPendiente(undefined);
    sinServidor = false;
    limpiarBusqueda();
    mensaje('workspace-notice', salida ? `Salida registrada a las ${hora.format(new Date(registro.salida))}.`
        : `Paso registrado a las ${hora.format(new Date(registro.horaEvento))}. ${estados[registro.estadoIntervalo][0]}.`);
    await cargarVista();
}

el('login-form').addEventListener('submit', evento => {
    evento.preventDefault();
    ejecutar(async () => {
        await finalizarSalidaLocal();
        const datos = { username: el('username').value.trim(), password: el('password').value };
        const identidad = await solicitar('/auth/login', { metodo: 'POST', datos });
        el('password').value = '';
        await iniciarSesion(identidad);
    });
});
el('logout').addEventListener('click', () => ejecutar(async () => {
    if (enLinea()) {
        try {
            await solicitar('/auth/logout', { metodo: 'POST' });
            await quitarContexto();
        } catch (error) {
            if (error.status !== 0) throw error;
            if (almacenamiento) await guardarContexto({ salidaPendiente: true });
            sinServidor = true;
        }
    } else {
        if (almacenamiento) await guardarContexto({ salidaPendiente: true });
    }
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
el('refresh').addEventListener('click', () => ejecutar(async () => {
    await reanudar();
    await actualizarServicios();
    await prepararCatalogo();
}));
el('sync-now').addEventListener('click', () => ejecutar(reanudar));
el('previous').addEventListener('click', () => ejecutar(async () => { pagina--; await cargarPasos(); }));
el('next').addEventListener('click', () => ejecutar(async () => { pagina++; await cargarPasos(); }));
el('expected-previous').addEventListener('click', () => ejecutar(() => cargarEsperadas(paginaEsperadas - 1)));
el('expected-next').addEventListener('click', () => ejecutar(() => cargarEsperadas(paginaEsperadas + 1)));
el('registration-form').addEventListener('submit', evento => {
    evento.preventDefault();
    ejecutar(async () => {
        vehiculo = undefined;
        vehiculos = [];
        const consulta = el('vehicle-search').value.trim();
        const resultado = await buscarVehiculos(consulta);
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
    mostrarDespacho(!enLinea(), planilla?.estado === 'ABIERTA');
    el('search-status').textContent = 'Busca un vehículo para seleccionarlo.';
});
el('register').addEventListener('click', () => ejecutar(async () => {
    if (pendiente || !vehiculo || !puedeRegistrar()) return;
    const datos = { id: crypto.randomUUID(), planillaId: planilla.id, rutaPuntoControlId: vinculo,
        vehiculoId: vehiculo.id, origen: enLinea() ? 'MANUAL' : 'MANUAL_OFFLINE', viajeId: vehiculo.viajeId };
    if (!almacenamiento) {
        guardarPendiente({ operacion: crypto.randomUUID(), datos });
        await enviarRegistro();
        return;
    }
    if (!enLinea()) {
        datos.horaEvento = new Date().toISOString();
        if (estadoServicio) datos.desfaseMs = estadoServicio.capturado - Date.parse(estadoServicio.horaServidor);
    }
    await encolar('REGISTRAR_PASO', datos, `Paso · ${vehiculo.numeroInterno} · Planilla #${planilla.id}`);
    limpiarBusqueda();
    if (await sincronizarCola()) await cargarVista();
}));
el('dispatch').addEventListener('click', () => ejecutar(async () => {
    const servicio = servicioActual();
    if (pendiente || !vehiculo || planilla?.estado !== 'ABIERTA' || servicio?.tipo !== 'DESPACHO' || !enLinea()) return;
    guardarPendiente({ salida: true, vinculoId: vinculo, operacion: crypto.randomUUID(),
        datos: { planillaId: planilla.id, rutaSentidoId: servicio.rutaSentidoId, vehiculoId: vehiculo.id } });
    await enviarRegistro();
}));
el('retry').addEventListener('click', () => ejecutar(enviarRegistro));
el('operation-tab').addEventListener('click', () => { vista = 'operation'; renderizar(); });
el('catalog-tab').addEventListener('click', () => ejecutar(async () => { vista = 'catalog'; await catalogo.buscar(); }));
el('network-tab').addEventListener('click', () => ejecutar(async () => { vista = 'network'; await red.cargar(); }));
el('audit-tab').addEventListener('click', () => { vista = 'audit'; renderizar(); });
el('audit-form').addEventListener('submit', evento => {
    evento.preventDefault();
    ejecutar(() => cargarAuditoria(el('audit-id').value.trim()));
});
el('audit-previous').addEventListener('click', () => ejecutar(() => cargarAuditoria(auditoria.id, auditoria.page - 1)));
el('audit-next').addEventListener('click', () => ejecutar(() => cargarAuditoria(auditoria.id, auditoria.page + 1)));
el('summary-tab').addEventListener('click', () => ejecutar(async () => { vista = 'summary'; await cargarResumen(); }));
el('step-action').addEventListener('change', mostrarEdicion);
el('step-close').addEventListener('click', () => el('step-dialog').close());
el('step-dialog').addEventListener('cancel', evento => { if (ocupado) evento.preventDefault(); });
el('step-dialog').addEventListener('close', () => { edicion = undefined; });
el('step-form').addEventListener('submit', evento => {
    evento.preventDefault();
    ejecutar(guardarEdicion);
});
el('step-vehicle-query').addEventListener('keydown', evento => {
    if (evento.key === 'Enter') {
        evento.preventDefault();
        el('step-vehicle-search').click();
    }
});
el('step-vehicle-search').addEventListener('click', () => ejecutar(async () => {
    const consulta = el('step-vehicle-query').value.trim();
    mensaje('step-error');
    if (!consulta) {
        mensaje('step-error', 'Escribe la placa o el número interno.');
        return;
    }
    try {
        const resultado = await buscarVehiculos(consulta);
        const paso = edicion.paso;
        const original = { id: paso.vehiculoId, placa: paso.placa, numeroInterno: paso.numeroInterno };
        const seleccionado = Number(el('step-vehicle').value);
        const items = [original, ...resultado.items.filter(item => item.id !== original.id)];
        mostrarVehiculosCorreccion(items, items.some(item => item.id === seleccionado) ? seleccionado : original.id);
        if (!resultado.items.length) mensaje('step-error', 'No se encontraron vehículos activos.');
    } catch (error) {
        if (error.status === 401) throw error;
        mensaje('step-error', error.message);
    }
}));
el('close-shift').addEventListener('click', () => {
    const dialogo = el('close-dialog');
    dialogo.returnValue = '';
    dialogo.showModal();
});
el('close-dialog').addEventListener('close', evento => {
    if (evento.target.returnValue !== 'close' || !enLinea()) return;
    ejecutar(async () => {
        await actualizarCola();
        if (turnoConPendientes()) throw new Error('Resuelve los registros pendientes antes de cerrar la planilla.');
        planilla = await solicitar(`/planillas/${planilla.id}/cierre`, { metodo: 'POST', datos: { version: planilla.version } });
        await cargarVista();
        mensaje('workspace-notice', `Planilla cerrada a las ${hora.format(new Date(planilla.cierre))}.`);
    });
});
async function buscarVehiculos(consulta) {
    if (!enLinea()) return buscarCatalogoLocal(consulta);
    try {
        return await solicitar(`/vehiculos?activo=true&size=12&q=${encodeURIComponent(consulta)}`);
    } catch (error) {
        if (error.status !== 0 || !catalogoLocal) throw error;
        sinServidor = true;
        return buscarCatalogoLocal(consulta);
    }
}

async function finalizarSalidaLocal() {
    if (!almacenamiento) return false;
    let local;
    try {
        local = await leerContexto();
    } catch {
        almacenamiento = false;
        return false;
    }
    if (!local?.salidaPendiente) return false;
    if (navigator.onLine) {
        await solicitar('/auth/logout', { metodo: 'POST' });
        await quitarContexto();
    }
    return true;
}

window.addEventListener('online', () => ejecutar(async () => {
    if (!await finalizarSalidaLocal()) await reanudar();
}));
window.addEventListener('offline', () => {
    sinServidor = true;
    esperadas = undefined;
    renderizar();
});
canalCola?.addEventListener('message', evento => {
    if (evento.data === usuario?.id && !ocupado) {
        actualizarCola().then(renderizar).catch(() => mensaje('workspace-error', 'No se pudo consultar la cola local.'));
    }
});
setInterval(actualizarReloj, 1000);
setInterval(() => {
    if (navigator.onLine && usuario && (sinServidor || cola.some(item => !item.error))) ejecutar(reanudar);
}, 30000);
if (navigator.serviceWorker) {
    navigator.serviceWorker.addEventListener('controllerchange', renderizar);
    navigator.serviceWorker.register('/sw.js').then(registro => {
        function vigilarInstalacion() {
            const instalando = registro.installing;
            if (instalando) instalando.addEventListener('statechange', () => {
                falloPreparacionOffline = instalando.state === 'redundant';
                renderizar();
            });
        }
        registro.addEventListener('updatefound', vigilarInstalacion);
        vigilarInstalacion();
    }).catch(() => {
        falloPreparacionOffline = true;
        renderizar();
    });
}
ejecutar(async () => {
    try {
        if (await finalizarSalidaLocal()) return;
        if (!navigator.onLine) throw new ErrorApi(0, 'Sin conexión');
        const identidad = await solicitar('/auth/me');
        await iniciarSesion(identidad);
    } catch (error) {
        if (error.status === 401) {
            await quitarContexto();
            return;
        }
        if (error.status === 0) {
            sinServidor = true;
            if (await recuperarSinConexion()) return;
            mensaje('login-error', 'Conéctate para iniciar sesión y preparar la planilla para el modo sin conexión.');
            return;
        }
        throw error;
    }
});
