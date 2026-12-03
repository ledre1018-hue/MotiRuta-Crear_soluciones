import './style.css'
import { clockDelta, now, parseLocalTime, time } from './clock.js'
import {
  activeShift, changeRules, closeShift, correctPass, expectedTrips,
  pointById, previewPass, recordPass, startShift,
} from './domain.js'
import { openStore } from './store.js'
import { badge, board, configuration, correction, daily, entry, escape, minutes, shell, startup } from './views.js'
import { shareReceipt, whatsapp } from './receipt.js'

const root = document.querySelector('#app')
let store
let state
let screen = 'start'
let routeId
let directionId = 0
let shiftId
let reportId
let edit
let draft
let locked = false
let busy = false
let flash = ''
let photoUrl
let refreshNeeded = false

const shift = () => activeShift(state)
const report = () => state.shifts.find((item) => item.id === reportId) ?? shift() ?? state.shifts.at(-1)
const lane = () => ({ shiftId, routeId, directionId, demo: shift().demo, pointId: shift().pointId })

function currentTurn() {
  const active = shift()
  if (shiftId === active?.id) return
  shiftId = active?.id
  routeId = active?.routeIds[0]
  directionId = 0
  screen = active ? 'board' : 'start'
}

function render() {
  if (photoUrl) URL.revokeObjectURL(photoUrl)
  const active = shift()
  const at = now()
  const views = {
    start: () => startup(at, state.shifts.length > 0),
    board: () => board(state, active, routeId, directionId, at),
    record: () => entry(active, routeId, directionId, draft.vehicleType),
    correct: () => correction(active, edit),
    rules: () => configuration(state, routeId, directionId),
    day: () => daily(state, report(), false),
    receipt: () => daily(state, report(), true),
  }
  root.innerHTML = `${shell(active, screen, state.queue.length, locked)}${views[screen]()}
    <div class="feedback" role="status" ${flash ? '' : 'hidden'}><p>${escape(flash)}</p>
      <button type="button" data-action="dismiss" aria-label="Cerrar aviso">×</button></div>
    ${locked ? `<dialog id="pocket-lock" aria-labelledby="lock-title"><div class="locked-panel">
      <div class="lock-emblem" aria-hidden="true"><span class="icon icon-lock"></span></div><h1 id="lock-title">Candado de bolsillo</h1>
      <p>Los controles de la planilla están bloqueados.</p><strong data-clock></strong>
      <button type="button" class="button primary" data-action="unlock-request">Desbloquear</button>
      <button type="button" class="button primary" data-action="unlock" hidden>Confirmar desbloqueo</button>
    </div></dialog>` : ''}`
  if (locked) {
    const dialog = document.querySelector('#pocket-lock')
    dialog.addEventListener('cancel', (event) => event.preventDefault())
    dialog.showModal()
  }
  if (screen === 'record') restoreDraft()
  const photo = document.querySelector('#view-photo')
  if (photo) {
    photoUrl = URL.createObjectURL(edit.photo)
    photo.href = photoUrl
  }
  paintConnection()
  tick()
}

function paintConnection() {
  const badge = document.querySelector('#connection')
  if (!badge) return
  badge.textContent = navigator.onLine ? 'En línea' : 'Sin conexión'
  badge.classList.toggle('offline', !navigator.onLine)
}

function tick() {
  const at = now()
  for (const node of document.querySelectorAll('[data-clock]')) node.textContent = time(at, true)
  for (const node of document.querySelectorAll('[data-offset]')) {
    const seconds = clockDelta()
    node.textContent = `Oficial simulada · ${seconds >= 0 ? '+' : ''}${seconds} s frente al equipo`
  }
  for (const node of document.querySelectorAll('[data-delay]')) {
    const late = at - Number(node.dataset.delay)
    const overdue = late > 300_000
    node.classList.toggle('overdue', overdue)
    node.textContent = overdue ? `+${Math.floor(late / 60_000)} min tarde` : 'Hora esperada'
  }
  if (screen !== 'record') return
  const result = previewPass(state, lane(), at)
  document.querySelector('#preview-status').innerHTML = badge(result.status)
  const message = {
    good: minutes(result.minutes),
    close: `${minutes(result.minutes)} · Retener hasta ${time(result.holdUntil, true)}`,
    gap: `${minutes(result.minutes)} · Puedes añadir una novedad`,
    first: 'Primer registro de este punto, ruta y sentido',
  }
  document.querySelector('#preview-detail').textContent = message[result.status]
}

function restoreDraft() {
  document.querySelector('#vehicle').value = draft.values[draft.vehicleType]
  document.querySelector('#photo-label').textContent = draft.photo ? 'Cambiar foto adjunta' : 'Foto rápida'
  for (const button of document.querySelectorAll('[data-action="incident"]')) {
    button.setAttribute('aria-pressed', String(button.dataset.id === draft.incident))
  }
}

function navigate(next, message = '') {
  screen = next
  flash = message
  render()
  window.scrollTo(0, 0)
  const heading = document.querySelector('main h1')
  if (heading) {
    heading.tabIndex = -1
    heading.focus({ preventScroll: true })
  }
}

function notify(message) {
  flash = message
  const feedback = document.querySelector('.feedback')
  feedback.querySelector('p').textContent = message
  feedback.hidden = !message
}

async function refresh() {
  if (busy) {
    refreshNeeded = true
    return
  }
  const prior = shiftId
  state = await store.read()
  currentTurn()
  if (prior !== shiftId || screen === 'board' || screen === 'day' || screen === 'receipt') render()
  else tick()
}

async function mutate(change, afterSave) {
  if (busy) return
  busy = true
  try {
    state = await store.update(change)
    afterSave()
  } catch (error) {
    notify(error instanceof DOMException ? 'No se pudieron guardar los cambios en el dispositivo.' : error.message)
  } finally {
    busy = false
    if (refreshNeeded) {
      refreshNeeded = false
      await refresh()
    }
  }
}

function savePass(pass, message) {
  return mutate((current) => recordPass(current, shiftId, pass, now()), () => navigate('board', message))
}

function saveCorrection(form, voided) {
  const fields = new FormData(form)
  if (!fields.get('reason')) {
    form.elements.reason.reportValidity()
    return
  }
  const stamp = fields.get('stamp')
  const value = parseLocalTime(stamp)
  const updates = {
    at: value === Math.floor(edit.at / 1_000) * 1_000 ? edit.at : value,
    routeId: fields.get('routeId'), directionId: Number(fields.get('directionId')),
    vehicleType: fields.get('vehicleType'), vehicle: fields.get('vehicle'),
  }
  return mutate((current) => correctPass(current, shiftId, edit.id, edit.revision, updates,
    fields.get('reason'), voided, now()), () => navigate('board', voided ? 'Paso anulado.' : 'Corrección guardada.'))
}

function setVehicle(value) {
  const field = document.querySelector('#vehicle')
  draft.values[draft.vehicleType] = value.slice(0, 8)
  field.value = draft.values[draft.vehicleType]
}

const actions = {
  back: () => navigate(shift() ? 'board' : 'start'),
  day: () => {
    reportId = shiftId
    navigate('day')
  },
  route: (id) => { routeId = id; render(); document.querySelector(`[data-action="route"][data-id="${id}"]`).focus() },
  direction: (id) => { directionId = Number(id); render(); document.querySelector(`[data-action="direction"][data-id="${id}"]`).focus() },
  lock: () => { locked = true; render() },
  'unlock-request': (_, button) => {
    button.hidden = true
    const confirm = document.querySelector('[data-action="unlock"]')
    confirm.hidden = false
    confirm.focus()
  },
  unlock: () => { locked = false; render(); document.querySelector('[data-action="lock"]')?.focus() },
  record: () => {
    draft = { vehicleType: 'internal', values: { internal: '', plate: '' }, incident: null, photo: null }
    navigate('record')
  },
  expected: (id) => {
    const trip = expectedTrips(state, shift(), routeId, directionId).find((item) => item.tripId === id)
    if (trip) return savePass({
      routeId, directionId, tripId: id, vehicle: trip.vehicle, vehicleType: trip.vehicleType,
    }, 'Paso esperado registrado.')
  },
  correct: (id) => {
    edit = state.passes.find((pass) => pass.id === id)
    navigate('correct')
  },
  rules: () => navigate('rules'),
  'vehicle-type': (type) => {
    draft.vehicleType = type
    render()
    document.querySelector(`[data-action="vehicle-type"][data-id="${type}"]`).focus()
  },
  key: (key) => {
    const value = draft.values.internal
    setVehicle(key === 'Borrar' ? '' : key === '⌫' ? value.slice(0, -1) : value + key)
  },
  microphone: () => {
    setVehicle(draft.vehicleType === 'internal' ? '427' : 'MTR427')
    notify('Micrófono simulado. Verifica la identificación.')
  },
  incident: (incident) => {
    draft.incident = draft.incident === incident ? null : incident
    restoreDraft()
  },
  void: () => {
    const form = document.querySelector('#correct-form')
    if (!form.elements.reason.reportValidity()) return
    document.querySelector('#void-confirm').hidden = false
    document.querySelector('[data-action="confirm-void"]').focus()
  },
  'confirm-void': () => saveCorrection(document.querySelector('#correct-form'), true),
  close: () => {
    document.querySelector('#close-confirm').hidden = false
    document.querySelector('[data-action="confirm-close"]').focus()
  },
  'confirm-close': () => mutate((current) => closeShift(current, shiftId, now()), () => {
    reportId = shiftId
    currentTurn()
    navigate('receipt', 'Turno cerrado.')
  }),
  share: async () => {
    const message = await shareReceipt(state, report())
    if (message) notify(message)
  },
  whatsapp: () => whatsapp(state, report()),
  dismiss: () => notify(''),
}

root.addEventListener('click', async (event) => {
  const button = event.target.closest('[data-action]')
  if (!button || busy || (locked && !button.closest('#pocket-lock'))) return
  try {
    await actions[button.dataset.action](button.dataset.id, button)
  } catch (error) {
    if (error.name !== 'AbortError') notify(error.message)
  }
})

root.addEventListener('input', (event) => {
  if (event.target.id !== 'vehicle') return
  const raw = event.target.value
  const valid = draft.vehicleType === 'internal' ? raw.replace(/\D/g, '') : raw.toUpperCase().replace(/[^A-Z0-9]/g, '')
  if (raw !== valid) setVehicle(valid)
  else draft.values[draft.vehicleType] = raw
})

root.addEventListener('change', (event) => {
  if (event.target.id === 'report-shift') {
    reportId = event.target.value
    render()
    document.querySelector('#report-shift')?.focus()
  }
  if (event.target.id !== 'photo') return
  const [file] = event.target.files
  if (!file) return
  if (!/^image\/(jpeg|png|webp|gif|avif|heic|heif)$/.test(file.type) || file.size > 8 * 1024 * 1024) {
    event.target.value = ''
    notify('Selecciona una foto de hasta 8 MB.')
    return
  }
  draft.photo = file
  restoreDraft()
})

const forms = {
  'start-form': (fields) => mutate((current) => startShift(current, {
    operator: fields.get('operator'), pointId: fields.get('pointId'),
    routeIds: fields.getAll('routes'), demo: fields.has('demo'),
  }, now()), () => {
    currentTurn()
    navigate('board')
  }),
  'record-form': (fields) => savePass({
    routeId, directionId, vehicleType: draft.vehicleType, vehicle: fields.get('vehicle'),
    incident: draft.incident, photo: draft.photo,
  }, `${pointById(shift().pointId).kind === 'dispatch' ? 'Salida registrada' : 'Paso registrado'}.`),
  'correct-form': (_, form) => saveCorrection(form, false),
  'rules-form': (fields) => mutate((current) => changeRules(current, {
    routeId, directionId, headwaySecs: Math.round(Number(fields.get('headway')) * 60),
    lower: Number(fields.get('lower')) / 100, upper: Number(fields.get('upper')) / 100,
  }, now()), () => navigate('board', 'Parámetros guardados.')),
}

root.addEventListener('submit', (event) => {
  const form = event.target
  const handler = forms[form.id]
  if (!handler) return
  event.preventDefault()
  if (!busy) handler(new FormData(form), form)
})

window.addEventListener('online', paintConnection)
window.addEventListener('offline', paintConnection)

try {
  store = await openStore()
  state = await store.read()
  currentTurn()
  render()
  store.onChange(() => refresh().catch(() => notify('No se pudo actualizar la planilla local.')))
  window.setInterval(tick, 1_000)
} catch {
  root.textContent = 'MotiRuta necesita acceso al almacenamiento del navegador para abrir la planilla.'
}

if (import.meta.env.PROD && 'serviceWorker' in navigator) {
  navigator.serviceWorker.register(`./sw.js?v=${__BUILD_ID__}`).catch(() =>
    state && notify('No se pudo preparar la apertura sin conexión.'))
}
