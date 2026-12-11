import { solicitar } from './api.js';

const direcciones = [['IDA', 'Ida'], ['VUELTA', 'Vuelta']];
const tipos = [['RELOJ', 'Reloj'], ['DESPACHO', 'Despacho']];
const rutaNombre = ruta => `${ruta.codigo} · ${ruta.nombre}`;
const sentidoNombre = sentido => sentido.sentido === 'IDA' ? 'Ida' : 'Vuelta';
const km = valor => valor == null ? '' : `${valor} km`;
const formatoBogota = new Intl.DateTimeFormat('es-CO', {
    timeZone: 'America/Bogota', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'
});

function horaFranja(segundos) {
    const partes = [Math.floor(segundos / 3600), Math.floor(segundos / 60) % 60];
    if (segundos % 60) partes.push(segundos % 60);
    return partes.map(parte => String(parte).padStart(2, '0')).join(':');
}

function segundosFranja(hora) {
    const [horas, minutos, segundos = 0] = hora.split(':').map(Number);
    return horas * 3600 + minutos * 60 + segundos;
}

function fechaLocalBogota(instante) {
    if (!instante) return '';
    const partes = Object.fromEntries(formatoBogota.formatToParts(new Date(instante)).map(parte => [parte.type, parte.value]));
    return `${partes.year}-${partes.month}-${partes.day}T${partes.hour}:${partes.minute}:${partes.second}`;
}

function fechaConZona(local) {
    return local ? local + (local.length === 16 ? ':00' : '') + '-05:00' : null;
}

const hoyBogota = () => fechaLocalBogota(new Date()).slice(0, 10);

export function crearRed(el, ejecutar, mensaje, opciones) {
    const dialogo = el('network-dialog');
    const campos = el('network-fields');
    let rutas = [];
    let puntos = [];
    let sentidos = [];
    let vinculos = [];
    let objetivos = [];
    let planilleros = [];
    let asignaciones = [];
    let rutaId;
    let sentidoId;
    let vinculoId;
    let formularioActual;
    const puntoNombre = id => puntos.find(item => item.id === id)?.nombre ?? 'Punto de control';
    const nombreVinculo = item => puntoNombre(item.puntoControlId);
    const alcance = id => id == null ? 'Todo el sentido' : nombreVinculo(vinculos.find(item => item.id === id) ?? {});
    const puntosDisponibles = () => puntos.filter(punto => !vinculos.some(item => item.puntoControlId === punto.id));
    const campoFranja = {
        required: true, placeholder: 'HH:MM', pattern: '(?:[01][0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?',
        mostrar: horaFranja, leer: segundosFranja
    };
    const campoVigencia = { tipo: 'datetime-local', step: '1', mostrar: fechaLocalBogota, leer: fechaConZona };

    const entidades = {
        ruta: {
            nombre: 'ruta', lista: 'network-rutas', alta: () => '/rutas', cambio: item => `/rutas/${item.id}`,
            titulo: rutaNombre, descripcion: item => km(item.longitudTotalKm),
            campos: () => [
                ['codigo', 'Código', { maxLength: 30, required: true }],
                ['nombre', 'Nombre', { maxLength: 150, required: true }],
                ['longitudTotalKm', 'Longitud total (km)', { min: '0.001', step: '0.001', max: '9999999.999' }]
            ]
        },
        punto: {
            nombre: 'punto de control', lista: 'network-puntos', alta: () => '/puntos-control',
            cambio: item => `/puntos-control/${item.id}`, titulo: item => item.nombre,
            descripcion: item => item.latitud == null ? '' : `${item.latitud}, ${item.longitud}`,
            campos: () => [
                ['nombre', 'Nombre', { maxLength: 120, required: true }],
                ['latitud', 'Latitud', { min: '-90', max: '90', step: '0.000001' }],
                ['longitud', 'Longitud', { min: '-180', max: '180', step: '0.000001' }]
            ]
        },
        sentido: {
            nombre: 'sentido', lista: 'network-sentidos', alta: () => `/rutas/${rutaId}/sentidos`,
            cambio: item => `/sentidos/${item.id}`, titulo: sentidoNombre, descripcion: item => km(item.longitudKm),
            campos: item => [
                ...(!item ? [['sentido', 'Sentido', {
                    opciones: direcciones.filter(([direccion]) => !sentidos.some(valor => valor.sentido === direccion)),
                    required: true
                }]] : []),
                ['longitudKm', 'Longitud (km)', { min: '0.001', step: '0.001', max: '9999999.999' }]
            ]
        },
        vinculo: {
            nombre: 'vínculo', lista: 'network-vinculos', alta: () => `/sentidos/${sentidoId}/vinculos`,
            cambio: item => `/vinculos/${item.id}`,
            titulo: nombreVinculo,
            descripcion: item => [`Orden ${item.orden}`, item.tipo === 'DESPACHO' ? 'Despacho' : 'Reloj',
                km(item.distanciaOrigenKm)].filter(Boolean).join(' · '),
            campos: item => [
                ...(!item ? [['puntoControlId', 'Punto de control', {
                    opciones: puntosDisponibles().map(punto => [punto.id, punto.nombre]), numerico: true, required: true
                }]] : []),
                ['orden', 'Orden', { min: '1', max: '2147483647', step: '1', required: true }],
                ['distanciaOrigenKm', 'Distancia desde origen (km)', { min: '0', step: '0.001', max: '9999999.999' }],
                ['tipo', 'Tipo', { opciones: tipos, required: true }]
            ]
        },
        objetivo: {
            nombre: 'objetivo', lista: 'network-objetivos', alta: () => `/sentidos/${sentidoId}/objetivos`,
            cambio: item => `/sentidos/${sentidoId}/objetivos/${item.id}`,
            titulo: item => `${alcance(item.rutaPuntoControlId)} · ${item.intervaloSeg} s`,
            descripcion: item => `${horaFranja(item.segundoInicio)}–${horaFranja(item.segundoFin)} · ${item.vigenciaDesde} a ${item.vigenciaHasta ?? 'sin fin'}`,
            puedeEditar: item => item.vigenciaHasta == null || item.vigenciaHasta > hoyBogota(),
            campos: item => [
                ['rutaPuntoControlId', 'Alcance', { opciones: [['', 'Todo el sentido'],
                    ...vinculos.map(item => [item.id, nombreVinculo(item)])], numerico: true }],
                ['intervaloSeg', 'Objetivo (segundos)', { min: '1', step: '1', max: '2147483647', required: true }],
                ['segundoInicio', 'Hora inicial', { ...campoFranja, inicial: '00:00' }],
                ['segundoFin', 'Hora final (24:00 para fin del día)', {
                    ...campoFranja, pattern: `(?:${campoFranja.pattern}|24:00)`, inicial: '24:00'
                }],
                ['vigenciaDesde', 'Fecha inicial', { tipo: 'date', required: true, min: hoyBogota(), inicial: hoyBogota() }],
                ['vigenciaHasta', 'Fecha final (excluida)', { tipo: 'date', leer: valor => valor || null }],
                ['velocidadKmh', 'Velocidad (km/h)', { min: '0.001', max: '99999.999', step: '0.001' }],
                ['umbralInferior', 'Umbral inferior', { min: '0', max: '1', step: 'any', inicial: '0.5' }],
                ['umbralSuperior', 'Umbral superior', { min: '1', step: 'any', inicial: '1.5' }]
            ].map(([clave, etiqueta, opcionesCampo]) => [clave, etiqueta, {
                ...opcionesCampo, disabled: Boolean(item && item.vigenciaDesde <= hoyBogota() && clave !== 'vigenciaHasta')
            }])
        },
        asignacion: {
            nombre: 'asignación', lista: 'network-asignaciones', alta: () => `/vinculos/${vinculoId}/asignaciones`,
            cambio: item => `/vinculos/${vinculoId}/asignaciones/${item.id}`, titulo: item => item.username,
            descripcion: item => `${fechaLocalBogota(item.desde).replace('T', ' ')} a ${item.hasta
                ? fechaLocalBogota(item.hasta).replace('T', ' ') : 'sin fin'}`,
            campos: item => [
                ...(!item ? [['usuarioId', 'Planillero', {
                    opciones: planilleros.map(persona => [persona.id, persona.username]), numerico: true, required: true
                }]] : []),
                ['desde', 'Inicio (hora de Bogotá)', { ...campoVigencia, required: true }],
                ['hasta', 'Fin (hora de Bogotá)', campoVigencia]
            ]
        }
    };

    async function cargar() {
        [rutas, puntos, planilleros] = await Promise.all([
            solicitar('/admin/rutas'), solicitar('/admin/puntos-control'), solicitar('/admin/planilleros')
        ]);
        if (!rutas.some(item => item.id === rutaId)) rutaId = rutas[0]?.id;
        await cargarSentidos();
    }

    async function cargarSentidos() {
        sentidos = rutaId ? await solicitar(`/admin/rutas/${rutaId}/sentidos`) : [];
        if (!sentidos.some(item => item.id === sentidoId)) sentidoId = sentidos[0]?.id;
        await cargarVinculos();
    }

    async function cargarVinculos() {
        [vinculos, objetivos] = sentidoId ? await Promise.all([
            solicitar(`/admin/sentidos/${sentidoId}/vinculos`), solicitar(`/admin/sentidos/${sentidoId}/objetivos`)
        ]) : [[], []];
        if (!vinculos.some(item => item.id === vinculoId)) vinculoId = vinculos[0]?.id;
        await cargarAsignaciones();
    }

    async function cargarAsignaciones() {
        asignaciones = vinculoId ? await solicitar(`/admin/vinculos/${vinculoId}/asignaciones`) : [];
    }

    function elemento(etiqueta, texto, clase) {
        const nodo = document.createElement(etiqueta);
        nodo.textContent = texto;
        if (clase) nodo.className = clase;
        return nodo;
    }

    function listar(tipo, items, bloqueado) {
        const entidad = entidades[tipo];
        const filas = items.map(item => {
            const fila = elemento('li', '');
            const titulo = entidad.titulo(item);
            const detalle = elemento('div', '', 'network-item');
            const contexto = [entidad.descripcion(item)];
            if (typeof item.activo === 'boolean') contexto.push(item.activo ? 'Activo' : 'Inactivo');
            if (item.editable === false) contexto.push('Compartido');
            detalle.append(elemento('strong', titulo), elemento('span', contexto.filter(Boolean).join(' · '), 'muted'));
            fila.append(detalle);
            if (item.editable !== false && entidad.puedeEditar?.(item) !== false) {
                const boton = elemento('button', 'Editar', 'secondary');
                boton.type = 'button';
                boton.disabled = bloqueado;
                boton.setAttribute('aria-label', `Editar ${titulo}`);
                boton.addEventListener('click', () => abrir(tipo, item));
                fila.append(boton);
            }
            return fila;
        });
        el(entidad.lista).replaceChildren(...(filas.length ? filas : [elemento('li', 'Sin registros.', 'empty')]));
    }

    function renderizar(bloqueado) {
        opciones(el('network-route'), rutas, rutaId, rutaNombre, 'Sin rutas');
        opciones(el('network-direction'), sentidos, sentidoId, sentidoNombre, 'Sin sentidos');
        opciones(el('network-link'), vinculos, vinculoId, nombreVinculo, 'Sin puntos vinculados');
        el('network-route').disabled = bloqueado || !rutas.length;
        el('network-direction').disabled = bloqueado || !sentidos.length;
        el('network-link').disabled = bloqueado || !vinculos.length;
        el('network-add-ruta').disabled = bloqueado;
        el('network-add-punto').disabled = bloqueado;
        el('network-add-sentido').disabled = bloqueado || !rutaId || sentidos.length >= direcciones.length;
        el('network-add-vinculo').disabled = bloqueado || !sentidoId || !puntosDisponibles().length;
        el('network-add-objetivo').disabled = bloqueado || !sentidoId;
        el('network-add-asignacion').disabled = bloqueado || !vinculoId || !planilleros.length;
        el('network-save').disabled = bloqueado;
        el('network-cancel').disabled = bloqueado;
        listar('ruta', rutas, bloqueado);
        listar('punto', puntos, bloqueado);
        listar('sentido', sentidos, bloqueado);
        listar('vinculo', vinculos, bloqueado);
        listar('objetivo', objetivos, bloqueado);
        listar('asignacion', asignaciones, bloqueado);
    }

    function agregarCampo([clave, nombre, configuracion], item) {
        const { opciones: valores, numerico, tipo, inicial, mostrar, leer, ...atributos } = configuracion;
        const campo = elemento('div', '', 'field');
        const label = elemento('label', nombre);
        const entrada = document.createElement(valores ? 'select' : 'input');
        const numero = atributos.step !== undefined || numerico;
        entrada.id = `network-field-${clave}`;
        label.htmlFor = entrada.id;
        if (valores) entrada.replaceChildren(...valores.map(([valor, texto]) => new Option(texto, valor)));
        else entrada.type = tipo ?? (numero ? 'number' : 'text');
        Object.assign(entrada, atributos);
        const valor = item?.[clave];
        entrada.value = valor != null && mostrar ? mostrar(valor) : valor ?? inicial ?? valores?.[0]?.[0] ?? '';
        const valorInicial = entrada.value;
        campo.append(label, entrada);
        campos.append(campo);
        return [clave, () => {
            if (clave === 'activo') return entrada.value === 'true';
            if (tipo === 'datetime-local' && valor && entrada.value === valorInicial) return valor;
            if (leer) return leer(entrada.value);
            return numero ? (entrada.value === '' ? null : Number(entrada.value)) : entrada.value.trim();
        }];
    }

    function abrir(tipo, item) {
        const entidad = entidades[tipo];
        const definiciones = entidad.campos(item);
        if (typeof item?.activo === 'boolean') {
            definiciones.push(['activo', 'Estado', { opciones: [[true, 'Activo'], [false, 'Inactivo']] }]);
        }
        campos.replaceChildren();
        formularioActual = { entidad, tipo, item, valores: definiciones.map(campo => agregarCampo(campo, item)) };
        el('network-dialog-title').textContent = `${item ? 'Editar' : 'Agregar'} ${entidad.nombre}`;
        mensaje('network-error');
        dialogo.showModal();
        campos.querySelector('input:not(:disabled), select:not(:disabled)')?.focus();
    }

    function limpiar() {
        rutas = [];
        puntos = [];
        sentidos = [];
        vinculos = [];
        objetivos = [];
        planilleros = [];
        asignaciones = [];
        rutaId = sentidoId = vinculoId = formularioActual = undefined;
        if (dialogo.open) dialogo.close();
        campos.replaceChildren();
        for (const entidad of Object.values(entidades)) el(entidad.lista).replaceChildren();
        el('network-route').replaceChildren();
        el('network-direction').replaceChildren();
        el('network-link').replaceChildren();
    }

    for (const tipo of Object.keys(entidades)) {
        el(`network-add-${tipo}`).addEventListener('click', () => abrir(tipo));
    }
    el('network-route').addEventListener('change', evento => {
        const seleccion = Number(evento.target.value);
        ejecutar(async () => {
            rutaId = seleccion;
            sentidoId = vinculoId = undefined;
            sentidos = [];
            vinculos = [];
            objetivos = [];
            asignaciones = [];
            await cargarSentidos();
        });
    });
    el('network-direction').addEventListener('change', evento => {
        const seleccion = Number(evento.target.value);
        ejecutar(async () => {
            sentidoId = seleccion;
            vinculoId = undefined;
            vinculos = [];
            objetivos = [];
            asignaciones = [];
            await cargarVinculos();
        });
    });
    el('network-link').addEventListener('change', evento => {
        const seleccion = Number(evento.target.value);
        ejecutar(async () => {
            vinculoId = seleccion;
            asignaciones = [];
            await cargarAsignaciones();
        });
    });
    el('network-cancel').addEventListener('click', () => dialogo.close());
    el('network-form').addEventListener('submit', evento => {
        evento.preventDefault();
        ejecutar(async () => {
            mensaje('network-error');
            const { entidad, tipo, item, valores } = formularioActual;
            const datos = Object.fromEntries(valores.map(([clave, leer]) => [clave, leer()]));
            if (item) datos.version = item.version;
            else if (tipo === 'ruta' || tipo === 'punto') datos.activo = true;
            let guardado;
            try {
                const recurso = item ? entidad.cambio(item) : entidad.alta();
                guardado = await solicitar('/admin' + recurso, { metodo: item ? 'PUT' : 'POST', datos });
            } catch (error) {
                if (error.status === 401 || !dialogo.open) throw error;
                mensaje('network-error', error.message);
                return;
            }
            if (tipo === 'ruta') rutaId = guardado.id;
            if (tipo === 'sentido') sentidoId = guardado.id;
            if (tipo === 'vinculo') vinculoId = guardado.id;
            dialogo.close();
            mensaje('workspace-notice', 'Cambios guardados.');
            await cargar();
            el(`network-add-${tipo}`).focus();
        });
    });

    return { cargar, renderizar, limpiar };
}
