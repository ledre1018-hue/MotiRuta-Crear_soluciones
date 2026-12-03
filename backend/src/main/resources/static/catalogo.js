import { solicitar } from './api.js';

export function crearCatalogo(el, ejecutar, mensaje) {
    const tamano = 12;
    const dialogo = el('vehicle-dialog');
    let editando;
    let resultado;
    let filtro = { q: '', activo: true };

    async function cargar(pagina = 0, siguienteFiltro = filtro) {
        const parametros = new URLSearchParams({ ...siguienteFiltro, page: pagina, size: tamano });
        const respuesta = await solicitar('/vehiculos?' + parametros);
        if (pagina > 0 && !respuesta.items.length) {
            await cargar(Math.max(0, Math.ceil(respuesta.totalElements / tamano) - 1), siguienteFiltro);
            return;
        }
        filtro = siguienteFiltro;
        resultado = respuesta;
    }

    function renderizar(bloqueado) {
        for (const id of ['catalog-add', 'catalog-search', 'catalog-save', 'catalog-cancel']) {
            el(id).disabled = bloqueado;
        }
        const items = resultado?.items ?? [];
        el('catalog-table').hidden = !items.length;
        el('catalog-empty').hidden = !resultado || Boolean(items.length);
        el('catalog-pages').hidden = !resultado || resultado.totalElements <= tamano;
        el('catalog-page-label').textContent = resultado
            ? `Página ${resultado.page + 1} de ${Math.max(1, Math.ceil(resultado.totalElements / tamano))}` : '';
        el('catalog-previous').disabled = bloqueado || !resultado?.page;
        el('catalog-next').disabled = bloqueado || !resultado || (resultado.page + 1) * tamano >= resultado.totalElements;
        el('catalog-rows').replaceChildren(...items.map(item => {
            const fila = document.createElement('tr');
            for (const texto of [item.placa, item.numeroInterno, item.tipo ?? '—']) {
                fila.insertCell().textContent = texto;
            }
            const estado = document.createElement('span');
            estado.className = `badge ${item.activo ? 'good' : 'neutral'}`;
            estado.textContent = item.activo ? 'Activo' : 'Inactivo';
            fila.insertCell().append(estado);
            const editar = document.createElement('button');
            editar.type = 'button';
            editar.className = 'secondary';
            editar.textContent = 'Editar';
            editar.setAttribute('aria-label', `Editar vehículo ${item.placa}`);
            editar.disabled = bloqueado;
            editar.addEventListener('click', () => abrir(item));
            fila.insertCell().append(editar);
            return fila;
        }));
    }

    function abrir(vehiculo) {
        editando = vehiculo;
        el('catalog-dialog-title').textContent = vehiculo ? 'Editar vehículo' : 'Agregar vehículo';
        el('catalog-plate').value = vehiculo?.placa ?? '';
        el('catalog-number').value = vehiculo?.numeroInterno ?? '';
        el('catalog-type').value = vehiculo?.tipo ?? '';
        el('catalog-capacity').value = vehiculo?.capacidad ?? '';
        el('catalog-year').value = vehiculo?.anio ?? '';
        el('catalog-active').value = String(vehiculo?.activo ?? true);
        el('catalog-active-field').hidden = !vehiculo;
        mensaje('catalog-error');
        dialogo.showModal();
    }

    function limpiar() {
        if (dialogo.open) dialogo.close();
        editando = resultado = undefined;
        filtro = { q: '', activo: true };
        el('catalog-query').value = '';
        el('catalog-status').value = 'true';
        el('catalog-rows').replaceChildren();
    }

    function buscar() {
        const seleccion = { q: el('catalog-query').value.trim(), activo: el('catalog-status').value === 'true' };
        ejecutar(() => cargar(0, seleccion));
    }

    el('catalog-search-form').addEventListener('submit', evento => {
        evento.preventDefault();
        buscar();
    });
    el('catalog-status').addEventListener('change', buscar);
    el('catalog-tab').addEventListener('click', buscar);
    el('catalog-add').addEventListener('click', () => abrir());
    el('catalog-cancel').addEventListener('click', () => dialogo.close());
    el('catalog-previous').addEventListener('click', () => ejecutar(() => cargar(resultado.page - 1)));
    el('catalog-next').addEventListener('click', () => ejecutar(() => cargar(resultado.page + 1)));
    el('catalog-vehicle-form').addEventListener('submit', evento => {
        evento.preventDefault();
        ejecutar(async () => {
            mensaje('catalog-error');
            const capacidad = el('catalog-capacity').valueAsNumber;
            const anio = el('catalog-year').valueAsNumber;
            const datos = {
                placa: el('catalog-plate').value, numeroInterno: el('catalog-number').value,
                tipo: el('catalog-type').value
            };
            if (editando) {
                datos.capacidad = Number.isNaN(capacidad) ? 0 : capacidad;
                datos.anio = Number.isNaN(anio) ? 0 : anio;
                datos.activo = el('catalog-active').value === 'true';
                datos.version = editando.version;
            } else {
                if (!Number.isNaN(capacidad)) datos.capacidad = capacidad;
                if (!Number.isNaN(anio)) datos.anio = anio;
            }

            const ruta = editando ? `/vehiculos/${editando.id}` : '/vehiculos';
            let guardado;
            try {
                guardado = await solicitar(ruta, { metodo: editando ? 'PATCH' : 'POST', datos });
            } catch (error) {
                if (error.status === 401 || !dialogo.open) throw error;
                mensaje('catalog-error', error.message);
                return;
            }
            dialogo.close();
            mensaje('workspace-notice', `Vehículo ${guardado.placa} guardado.`);
            await cargar(resultado?.page);
        });
    });

    return { cargar, renderizar, limpiar };
}
