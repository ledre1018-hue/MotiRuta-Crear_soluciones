import { directions, operators, points, routes } from '../data/amc.js'
import { dateInput, dateLabel, time } from './clock.js'
import {
  classifyPasses, countStatuses, expectedTrips, incidents, nextDeparture, pointById,
  reasons, routeById, rulesFor, states, turnReport,
} from './domain.js'

export const escape = (value = '') => String(value).replace(/[&<>"']/g, (char) =>
  ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char])
const decimal = new Intl.NumberFormat('es-CO', { maximumFractionDigits: 2 })
export const minutes = (value) => value == null ? '—' : `${decimal.format(value)} min`
export const vehicleLabel = ({ vehicleType, vehicle }) => vehicleType === 'internal' ? `#${vehicle}` : vehicle
export const badge = (status) => `<span class="pill ${status}">${states[status]}</span>`
const empty = (message) => `<p class="empty">${message}</p>`
const option = (value, label, selected) =>
  `<option value="${escape(value)}" ${value === selected ? 'selected' : ''}>${escape(label)}</option>`
const icon = (name) => `<span aria-hidden="true" class="icon icon-${name}"></span>`
const title = (label, id, count = '') =>
  `<div class="card-heading"><h2 id="${id}">${label}</h2>${count}</div>`

export function shell(shift, screen, pending, locked) {
  return `<header class="top"><div class="top-body">
    <div class="brand"><img src="./icon-192.png" alt="" width="39" height="39"><div><strong>MotiRuta<span>.</span></strong><small>Cúcuta en vía</small></div></div>
    <div class="top-status">
      <span class="connection" id="connection"></span>
      <span class="pending"><strong>${pending}</strong> pendientes</span>
      ${shift && screen === 'board' ? `<button type="button" class="lock-button" data-action="lock" aria-label="${locked ? 'Desactivar' : 'Activar'} candado de bolsillo" aria-pressed="${locked}">${icon('lock')}<span>Candado</span></button>` : ''}
    </div>
  </div></header>`
}

export function startup(at, hasHistory) {
  return `<main class="workspace start-layout">
    <div class="page-heading"><div><p class="eyebrow">Planillero · AMC</p><h1>Inicio de turno</h1></div>
      ${hasHistory ? '<button type="button" class="button outline" data-action="day">Ver planillas</button>' : ''}</div>
    <form class="card start-form" id="start-form">
      <div class="card-heading"><h2>Arranque en 10 segundos</h2></div>
      <label class="field">Planillero
        <select name="operator" required><option value="">Seleccionar planillero</option>${operators.map((name) => option(name, name)).join('')}</select>
      </label>
      <label class="field">Punto de control
        <select name="pointId">${points.map((point) => option(point.id, point.distanceKm ? `${point.name} · km 6,2 del origen` : point.name)).join('')}</select>
      </label>
      <fieldset><legend>Rutas del día</legend><div class="route-choices">
        ${routes.map((route) => `<label class="route-choice"><input type="checkbox" name="routes" value="${route.id}" checked>
          <span><strong>${route.id}</strong><small>${route.operator}</small></span></label>`).join('')}
      </div></fieldset>
      <label class="check-line"><input type="checkbox" name="demo"> Cargar un turno de demostración</label>
      <button type="submit" class="button primary full">Iniciar turno</button>
    </form>
    <aside class="card start-clock">
      <p class="eyebrow">${icon('clock')} Hora del punto</p>
      <strong class="big-clock" data-clock></strong>
      <p>${dateLabel(at)} · Cúcuta</p>
      <p class="clock-note" data-offset></p>
      <div class="start-legend"><h2>Semáforo de servicio</h2>
        <div>${badge('good')} ${badge('close')} ${badge('gap')}</div>
        <p>La separación entre busetas se mide por ruta y sentido.</p>
      </div>
    </aside>
  </main>`
}

export function board(state, shift, routeId, directionId, at) {
  const point = pointById(shift.pointId)
  const route = routeById(routeId)
  const rules = rulesFor(state, routeId, directionId)
  const scope = state.passes.filter((pass) => pass.shiftId === shift.id &&
    pass.routeId === routeId && pass.directionId === directionId)
  const passes = classifyPasses(state, scope)
  const counts = countStatuses(passes)
  const samples = counts.total - counts.first
  const percent = samples ? Math.round(counts.good / samples * 100) : null
  const latest = passes[0]
  const serviceLatest = classifyPasses(state, state.passes.filter((pass) => pass.pointId === shift.pointId &&
    pass.routeId === routeId && pass.directionId === directionId &&
    (shift.demo ? pass.shiftId === shift.id : !pass.demo)))[0]
  const expected = expectedTrips(state, shift, routeId, directionId)
  const dispatch = point.kind === 'dispatch'
  const suggested = nextDeparture(serviceLatest?.at, rules)
  return `<main class="workspace">
    <div class="page-heading"><div><p class="eyebrow">${shift.demo ? 'Turno de demostración' : 'Turno en curso'} · ${escape(shift.operator)}</p>
      <h1>${point.name}</h1><p class="subtitle">${point.distanceKm ? 'km 6,2 del origen · ' : ''}${point.detail}</p></div>
      <button type="button" class="button outline" data-action="day">${icon('sheet')} Planilla del día</button></div>
    <div class="board-grid">
      <div class="board-side">
        <section class="card routes-card" aria-labelledby="route-title">
          ${title('Rutas del turno', 'route-title')}
          <div class="route-pills" aria-label="Ruta">${shift.routeIds.map((id) =>
            `<button type="button" data-action="route" data-id="${id}" aria-pressed="${id === routeId}">${id}</button>`).join('')}</div>
          <div class="route-name"><span class="route-marker"></span><strong>${route.operator}</strong></div>
          <div class="segmented" aria-label="Sentido">${directions.map((label, index) =>
            `<button type="button" data-action="direction" data-id="${index}" aria-pressed="${index === directionId}">${label}</button>`).join('')}</div>
        </section>
        <section class="card thermometer" aria-labelledby="thermo-title">
          ${title('Termómetro de ruta', 'thermo-title')}
          <div class="thermo-value"><strong>${percent == null ? '—' : `${percent}%`}</strong><span> en rango Bien</span></div>
          <progress aria-label="Porcentaje en rango Bien" value="${percent ?? 0}" max="100"></progress>
          <p>${samples ? `${counts.good} de ${samples} intervalos medidos` : 'Aún no hay intervalos medidos'}</p>
        </section>
        <section class="card clock-card" aria-label="Hora del punto">
          <div><p class="eyebrow">${icon('clock')} Hora del punto</p><strong data-clock></strong><p data-offset></p></div>
        </section>
      </div>
      <div class="board-main">
        <section class="card metrics" aria-label="Métricas en vivo">
          <div><span>Intervalo objetivo</span><strong>${minutes(rules.headwaySecs / 60)}</strong>
            ${shift.demo ? '' : '<button type="button" class="text-button" data-action="rules">Configurar</button>'}</div>
          <div><span>Último intervalo</span><strong>${minutes(latest?.minutes)}</strong></div>
          <div><span>${dispatch ? 'Próxima salida sugerida' : 'Pasos del turno'}</span><strong>${dispatch ? time(suggested) : counts.total}</strong></div>
        </section>
        <section class="card expected" aria-labelledby="expected-title">
          ${title(dispatch ? 'Salida sugerida' : 'Esperadas', 'expected-title', dispatch ? '' : `<span class="count">${expected.length}</span>`)}
          ${dispatch ? `<div class="dispatch-body"><strong>${time(suggested, true)}</strong><p>${suggested == null ? 'Registra la primera salida para obtener una sugerencia.' : `Última salida a las ${time(serviceLatest.at, true)}`}</p></div>`
            : expected.length ? expected.map((trip) => `<div class="row expected-row">
              <div class="eta"><strong>${time(trip.eta)}</strong><small data-delay="${trip.eta}"></small></div>
              <div class="row-body"><strong>${vehicleLabel(trip)}</strong><small>${trip.vehicleType === 'internal' ? 'Número interno' : 'Placa'}</small></div>
              <button type="button" class="button outline compact" data-action="expected" data-id="${trip.tripId}" aria-label="Registrar ${vehicleLabel(trip)}">Registrar</button>
            </div>`).join('') : empty('Las salidas registradas en Despacho Centro aparecerán aquí.')}
        </section>
        <div class="register-dock"><button type="button" class="button primary full" data-action="record">${icon('plus')} Registrar ${dispatch ? 'salida' : 'paso'}</button></div>
      </div>
      <section class="card recent" aria-labelledby="recent-title">
        ${title(dispatch ? 'Últimas salidas' : 'Últimos pasos', 'recent-title', `<span class="count">${counts.total}</span>`)}
        ${passes.length ? passes.map((pass) => `<button type="button" class="row pass-row" data-action="correct" data-id="${pass.id}">
          <span class="row-body"><strong>${vehicleLabel(pass)}</strong><small>${time(pass.at, true)}${pass.incident ? ` · ${escape(pass.incident)}` : ''}</small></span>
          <span class="row-end">${badge(pass.status)}<small>${minutes(pass.minutes)}</small></span>
        </button>`).join('') : empty('Los registros de esta ruta y sentido aparecerán aquí.')}
      </section>
    </div>
  </main>`
}

const back = (label, action = 'back') =>
  `<button data-action="${action}" type="button" class="text-button back-button"><span aria-hidden="true">‹</span> ${label}</button>`

export function entry(shift, routeId, directionId, type) {
  const dispatch = pointById(shift.pointId).kind === 'dispatch'
  const label = dispatch ? 'salida' : 'paso'
  return `<main class="workspace narrow">
    ${back('Volver a la planilla')}
    <div class="page-heading"><div><p class="eyebrow">${pointById(shift.pointId).name} · ${routeId} · ${directions[directionId]}</p><h1>Registrar ${label}</h1></div></div>
    <form id="record-form" class="card entry-form">
      <div class="segmented" aria-label="Tipo de identificación">
        <button type="button" data-action="vehicle-type" data-id="internal" aria-pressed="${type === 'internal'}">Número interno</button>
        <button type="button" data-action="vehicle-type" data-id="plate" aria-pressed="${type === 'plate'}">Placa</button>
      </div>
      <div class="vehicle-input">
        <label class="field">${type === 'internal' ? 'Número interno' : 'Placa de la buseta'}
          <input name="vehicle" id="vehicle" maxlength="8" inputmode="${type === 'internal' ? 'numeric' : 'text'}" autocomplete="off" autocapitalize="characters" placeholder="${type === 'internal' ? '000' : 'ABC123'}" required>
        </label>
        <button type="button" class="button outline microphone" data-action="microphone" aria-label="Simular micrófono">${icon('mic')}<span>Simular</span></button>
      </div>
      ${type === 'internal' ? `<div class="keypad" aria-label="Teclado numérico">${['1','2','3','4','5','6','7','8','9','Borrar','0','⌫'].map((key) =>
        `<button type="button" data-action="key" data-id="${key}" ${key === '⌫' ? 'aria-label="Borrar último dígito"' : ''}>${key}</button>`).join('')}</div>` : ''}
      <div class="preview" aria-label="Semáforo previsto"><div><strong>Semáforo previsto</strong><small id="preview-detail"></small></div><div id="preview-status"></div></div>
      <fieldset><legend>Novedad rápida</legend><div class="incident-chips">
        ${incidents.map((incident) => `<button type="button" data-action="incident" data-id="${incident}" aria-pressed="false">${incident}</button>`).join('')}
      </div></fieldset>
      <label class="button outline photo-picker">${icon('camera')} <span id="photo-label">Foto rápida</span>
        <input type="file" id="photo" accept="image/*" capture="environment" aria-label="Adjuntar foto rápida">
      </label>
      <button type="submit" class="button primary full">Confirmar ${label}</button>
    </form>
  </main>`
}

export function correction(shift, pass) {
  const stamp = `${dateInput(pass.at)}T${time(pass.at, true)}`
  return `<main class="workspace narrow">
    ${back('Volver a la planilla')}
    <div class="page-heading"><div><p class="eyebrow">${pass.routeId} · ${directions[pass.directionId]} · ${time(pass.at, true)}</p><h1>Corregir registro</h1></div></div>
    <form id="correct-form" class="card entry-form">
      <label class="field">Motivo de corrección<select name="reason" required>
        <option value="">Seleccionar motivo</option>${reasons.map((reason) => option(reason, reason)).join('')}</select></label>
      <div class="field-pair">
        <label class="field">Identificación<select name="vehicleType">${option('internal', 'Número interno', pass.vehicleType)}${option('plate', 'Placa', pass.vehicleType)}</select></label>
        <label class="field">Vehículo<input name="vehicle" maxlength="8" value="${escape(pass.vehicle)}" required></label>
      </div>
      <label class="field">Hora del paso · Cúcuta<input type="datetime-local" name="stamp" value="${stamp}" step="1" required></label>
      <div class="field-pair">
        <label class="field">Ruta<select name="routeId">${shift.routeIds.map((id) => option(id, id, pass.routeId)).join('')}</select></label>
        <label class="field">Sentido<select name="directionId">${directions.map((name, id) => option(id, name, pass.directionId)).join('')}</select></label>
      </div>
      ${pass.incident ? `<p class="subtitle">Novedad: ${escape(pass.incident)}</p>` : ''}
      ${pass.photo ? '<a class="button outline" id="view-photo" target="_blank" rel="noopener">Ver foto adjunta</a>' : ''}
      ${pass.audit?.length ? `<details><summary>Historial de correcciones</summary><ul>
        ${pass.audit.map((edit) => `<li>${escape(edit.reason)} · ${escape(edit.operator)} · ${time(edit.at, true)} · ${escape(vehicleLabel(edit.previous))}</li>`).join('')}
      </ul></details>` : ''}
      <button type="submit" class="button primary full">Guardar corrección</button>
      <button type="button" class="button danger full" data-action="void">Anular paso</button>
      <div id="void-confirm" class="notice" hidden><p>Confirma la anulación. El paso quedará en el historial del turno.</p>
        <button class="button danger" type="button" data-action="confirm-void">Confirmar anulación</button></div>
    </form>
  </main>`
}

export function configuration(state, routeId, directionId) {
  const rule = rulesFor(state, routeId, directionId)
  return `<main class="workspace narrow">
    ${back('Volver a la planilla')}
    <div class="page-heading"><div><p class="eyebrow">${routeId} · ${directions[directionId]}</p><h1>Intervalo y semáforo</h1></div></div>
    <form id="rules-form" class="card entry-form">
      <label class="field">Intervalo objetivo (min)<input name="headway" type="number" required min="0.1" step="any" value="${rule.headwaySecs / 60}"></label>
      <label class="field">Límite entre Muy junto y Bien (%)<input name="lower" type="number" required min="1" max="100" step="any" value="${Math.round(rule.lower * 10000) / 100}"></label>
      <label class="field">Límite entre Bien y Hueco (%)<input name="upper" type="number" required min="100" step="any" value="${Math.round(rule.upper * 10000) / 100}"></label>
      <button type="submit" class="button primary full">Guardar parámetros</button>
    </form>
  </main>`
}

export function daily(state, shift, closedView) {
  if (!shift) return `<main class="workspace narrow">${back('Inicio')}<h1>Planilla del día</h1>${empty('Aún no hay turnos.')}</main>`
  const { counts, breakdown } = turnReport(state, shift)
  const point = pointById(shift.pointId)
  const audit = state.passes.filter((pass) => pass.shiftId === shift.id)
    .flatMap((pass) => (pass.audit ?? []).map((edit) => ({ ...edit, pass })))
    .sort((a, b) => b.at - a.at)
  return `<main class="workspace report-layout">
    ${back(state.activeShiftId ? 'Volver a la planilla' : 'Inicio')}
    <div class="page-heading"><div><p class="eyebrow">${dateLabel(shift.startedAt)}${shift.demo ? ' · Demostración' : ''}</p>
      <h1>${closedView ? 'Comprobante de cierre' : 'Planilla del día'}</h1><p class="subtitle">${point.name} · ${escape(shift.operator)}</p></div>
      ${!closedView && state.shifts.length > 1 ? `<label class="field history-select">Turno<select id="report-shift">
        ${[...state.shifts].reverse().map((item) => option(item.id,
          `${dateInput(item.startedAt)} · ${time(item.startedAt)} · ${pointById(item.pointId).name}${item.demo ? ' (demo)' : ''}`, shift.id)).join('')}
      </select></label>` : ''}
    </div>
    <div class="day-grid">
      <section class="card day-main" aria-labelledby="report-heading">
        ${title('Resumen del turno', 'report-heading')}
        <div class="day-kpis"><div><small>Pasos</small><strong>${counts.total}</strong></div>
          <div><small>Muy juntos</small><strong class="red-text">${counts.close}</strong></div>
          <div><small>Huecos</small><strong class="amber-text">${counts.gap}</strong></div></div>
        <h2>Por ruta y sentido</h2>
        <table><thead><tr><th scope="col">Ruta</th><th scope="col">Pasos</th><th scope="col">Bien</th><th scope="col">Juntos</th><th scope="col">Huecos</th></tr></thead>
        <tbody>${breakdown.map((line) => `<tr><th scope="row">${line.routeId} <small>${directions[line.directionId]}</small></th>
          <td>${line.total}</td><td>${line.good}</td><td>${line.close}</td><td>${line.gap}</td></tr>`).join('')}</tbody></table>
        ${audit.length && !closedView ? `<details class="audit"><summary>Historial de correcciones (${audit.length})</summary>
          <ul>${audit.map(({ previous, reason, operator, at, voided }) => `<li>
            <strong>${escape(vehicleLabel(previous))} · ${previous.routeId} · ${directions[previous.directionId]}</strong>
            <small>${voided ? 'Anulado' : 'Corregido'} · ${escape(reason)} · ${escape(operator)} · ${time(at, true)}</small>
          </li>`).join('')}</ul></details>` : ''}
      </section>
      <section class="card receipt" aria-label="Comprobante del turno">
        <div class="receipt-top"><img src="./icon-192.png" alt="" width="32" height="32"><strong>MotiRuta</strong></div>
        <div class="receipt-body">
          <p class="eyebrow">${shift.closedAt ? 'Turno cerrado' : 'Turno abierto'}${shift.demo ? ' · Demo' : ''}</p>
          <h2>${point.name}</h2><p>${escape(shift.operator)} · ${dateLabel(shift.startedAt)}</p>
          <dl><div><dt>Inicio</dt><dd>${time(shift.startedAt, true)}</dd></div>
          <div><dt>Cierre</dt><dd>${time(shift.closedAt, true)}</dd></div>
          <div><dt>Pasos registrados</dt><dd>${counts.total}</dd></div></dl>
          ${shift.closedAt ? '<button type="button" class="button primary full" data-action="share">Compartir comprobante</button><button type="button" class="button outline full" data-action="whatsapp">Compartir por WhatsApp</button>'
            : '<button type="button" class="button primary full" data-action="close">Cerrar turno / relevo</button>'}
          ${closedView ? '<button type="button" class="button outline full" data-action="back">Volver al inicio</button>' : ''}
          <div id="close-confirm" class="notice" hidden><p>Al cerrar se guardará el comprobante y podrás iniciar el relevo.</p>
            <button type="button" class="button danger" data-action="confirm-close">Confirmar cierre</button></div>
        </div>
      </section>
    </div>
  </main>`
}
