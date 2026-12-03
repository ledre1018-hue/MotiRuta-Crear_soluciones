import { frequencies, operators, points, routes } from '../data/amc.js'

export const reasons = ['Número interno', 'Hora', 'Ruta o sentido', 'Duplicado']
export const incidents = ['Trancón', 'Varada', 'Desvío', 'Lluvia']
export const states = {
  good: 'Bien',
  close: 'Muy junto',
  gap: 'Hueco',
  first: 'Sin anterior',
}
export const routeById = (id) => routes.find((route) => route.id === id)
export const pointById = (id) => points.find((point) => point.id === id)
const lane = ({ routeId, directionId }) => `${routeId}:${directionId}`
const compare = (a, b) => a.at - b.at || a.createdAt - b.createdAt || a.id.localeCompare(b.id)

export function rulesFor(state, routeId, directionId) {
  const frequency = frequencies.find((item) => item.routeId === routeId && item.directionId === directionId)
  return state.settings[lane({ routeId, directionId })] ?? {
    headwaySecs: frequency.headwaySecs, lower: 0.5, upper: 1.5,
  }
}

export function classify(seconds, { headwaySecs, lower, upper }) {
  if (seconds == null) return 'first'
  if (seconds < lower * headwaySecs) return 'close'
  if (seconds > upper * headwaySecs) return 'gap'
  return 'good'
}

function sameOperation(a, b) {
  return a.pointId === b.pointId && lane(a) === lane(b) &&
    (a.demo || b.demo ? a.shiftId === b.shiftId : true)
}

export function classifyPasses(state, scope = state.passes) {
  const visible = new Set(scope.map(({ id }) => id))
  const previous = new Map()
  const classified = []
  for (const pass of state.passes.filter((item) => !item.voided).sort(compare)) {
    const key = `${pass.pointId}:${lane(pass)}:${pass.demo ? pass.shiftId : 'live'}`
    const prior = previous.get(key)
    const minutes = prior ? (pass.at - prior.at) / 60_000 : null
    if (visible.has(pass.id)) {
      const rules = rulesFor(state, pass.routeId, pass.directionId)
      classified.push({ ...pass, minutes, status: classify(prior ? (pass.at - prior.at) / 1_000 : null, rules) })
    }
    previous.set(key, pass)
  }
  return classified.reverse()
}

export function previewPass(state, draft, at) {
  const proposed = { ...draft, at, createdAt: at, id: 'preview' }
  const previous = state.passes.filter((pass) => !pass.voided &&
    sameOperation(pass, proposed) && compare(pass, proposed) < 0).sort(compare).at(-1)
  const rules = rulesFor(state, draft.routeId, draft.directionId)
  const seconds = previous ? (at - previous.at) / 1_000 : null
  return {
    minutes: seconds == null ? null : seconds / 60,
    status: classify(seconds, rules),
    holdUntil: previous && previous.at + rules.headwaySecs * rules.lower * 1_000,
  }
}

export function expectedAt(departure, distanceKm, speedKmh) {
  return departure + (distanceKm / speedKmh) * 3_600_000
}

export function nextDeparture(previous, rules) {
  return previous == null ? null : previous + rules.headwaySecs * 1_000
}

export function vehicleMatches(pass, trip) {
  return lane(pass) === lane(trip) && pass.vehicleType === trip.vehicleType && pass.vehicle === trip.vehicle
}

export function expectedTrips(state, shift, routeId, directionId) {
  const point = pointById(shift.pointId)
  if (point.kind !== 'control') return []
  const departures = shift.demo ? shift.demoDepartures : state.passes.filter((pass) =>
    !pass.demo && !pass.voided && pointById(pass.pointId).kind === 'dispatch' && pass.at >= shift.startedAt - 86_400_000)
  const active = state.passes.filter((pass) => !pass.voided && pass.pointId === point.id &&
    (shift.demo ? pass.shiftId === shift.id : !pass.demo))
  return departures.filter((trip) => trip.routeId === routeId && trip.directionId === directionId &&
    !active.some((pass) => pass.tripId === trip.tripId && vehicleMatches(pass, trip)))
    .map((trip) => ({ ...trip, eta: expectedAt(trip.at, point.distanceKm, routeById(routeId).speedKmh) }))
    .sort((a, b) => a.eta - b.eta)
}

export function countStatuses(passes) {
  const counts = { total: passes.length, good: 0, close: 0, gap: 0, first: 0 }
  for (const { status } of passes) counts[status] += 1
  return counts
}

export function turnReport(state, shift) {
  if (shift.report) return shift.report
  const passes = classifyPasses(state, state.passes.filter((pass) => pass.shiftId === shift.id))
  return {
    counts: countStatuses(passes),
    breakdown: shift.routeIds.flatMap((routeId) => [0, 1].map((directionId) => ({
      routeId, directionId,
      ...countStatuses(passes.filter((pass) => pass.routeId === routeId && pass.directionId === directionId)),
    }))),
  }
}

export function normalizeVehicle(value, type) {
  const normalized = String(value).trim().toUpperCase()
  if (type === 'internal' && /^[0-9]{1,8}$/.test(normalized)) return normalized
  if (type === 'plate' && /^[A-Z0-9]{3,8}$/.test(normalized)) return normalized
  throw new Error(type === 'internal' ? 'Ingresa de 1 a 8 dígitos.' : 'Ingresa de 3 a 8 letras o números.')
}

export const activeShift = (state) => state.shifts.find((shift) => shift.id === state.activeShiftId)

function requireActive(state, shiftId) {
  const shift = activeShift(state)
  if (!shift || shift.id !== shiftId) throw new Error('El turno cambió. Vuelve a la planilla.')
  return shift
}

function requireLane(shift, routeId, directionId) {
  if (!shift.routeIds.includes(routeId) || ![0, 1].includes(directionId)) {
    throw new Error('Selecciona una ruta y un sentido del turno.')
  }
}

function enqueue(state, shift, type, payload, at) {
  if (!shift.demo) state.queue.push({ id: crypto.randomUUID(), type, shiftId: shift.id, at, payload })
}

export function changeRules(state, shiftId, values, at) {
  const shift = requireActive(state, shiftId)
  requireLane(shift, values.routeId, values.directionId)
  const { headwaySecs, lower, upper } = values
  if (!Number.isFinite(headwaySecs) || headwaySecs <= 0 ||
      !Number.isFinite(lower) || lower <= 0 || lower > 1 ||
      !Number.isFinite(upper) || upper < 1) {
    throw new Error('Revisa el intervalo y los límites del semáforo.')
  }
  if (shift.demo) throw new Error('Los parámetros operativos se cambian desde un turno real.')
  state.settings[lane(values)] = { headwaySecs, lower, upper }
  enqueue(state, shift, 'rules.update', values, at)
}

export function startShift(state, { operator, pointId, routeIds, demo }, at) {
  if (activeShift(state)) throw new Error('Ya existe un turno abierto.')
  if (!operators.includes(operator) || !pointById(pointId) || !routeIds.length ||
      !routeIds.every(routeById)) throw new Error('Selecciona planillero, punto y al menos una ruta.')
  const shift = {
    id: crypto.randomUUID(), operator, pointId, routeIds: [...new Set(routeIds)], demo, startedAt: at,
  }
  if (demo) seedDemo(state, shift)
  state.shifts.push(shift)
  state.activeShiftId = shift.id
  enqueue(state, shift, 'shift.create', shift, at)
  return shift
}

function seedDemo(state, shift) {
  shift.demoDepartures = []
  for (const [index, routeId] of shift.routeIds.entries()) {
    for (const directionId of [0, 1]) {
      const rules = rulesFor(state, routeId, directionId)
      const demoTime = shift.startedAt - index * 800
      const gap = rules.headwaySecs * 1_000
      const base = 420 + index * 40 + directionId * 20
      for (const [position, elapsed] of [2.25, 1.25, 0.9].entries()) {
        const at = Math.round(demoTime - elapsed * gap)
        state.passes.push({
          id: crypto.randomUUID(), tripId: crypto.randomUUID(), shiftId: shift.id, demo: true,
          pointId: shift.pointId, routeId, directionId, vehicleType: 'internal',
          vehicle: String(base + position), at, createdAt: at, revision: 1,
        })
      }
      for (const [index, offset] of [-7, 2, 5].entries()) {
        const travel = expectedAt(0, pointById(shift.pointId).distanceKm, routeById(routeId).speedKmh)
        shift.demoDepartures.push({
          tripId: crypto.randomUUID(), routeId, directionId, vehicleType: 'internal',
          vehicle: String(base + 3 + index), at: Math.round(demoTime + offset * 60_000 - travel),
        })
      }
    }
  }
}

export function recordPass(state, shiftId, draft, at) {
  const shift = requireActive(state, shiftId)
  requireLane(shift, draft.routeId, draft.directionId)
  const vehicle = normalizeVehicle(draft.vehicle, draft.vehicleType)
  const point = pointById(shift.pointId)
  const match = expectedTrips(state, shift, draft.routeId, draft.directionId)
    .find((trip) => draft.tripId ? trip.tripId === draft.tripId : vehicleMatches({ ...draft, vehicle }, trip))
  if (draft.tripId && !match) throw new Error('Ese vehículo esperado ya se registró.')
  const pass = {
    ...draft, vehicle, id: crypto.randomUUID(), shiftId, pointId: shift.pointId,
    tripId: point.kind === 'dispatch' ? crypto.randomUUID() : match?.tripId ?? null,
    demo: shift.demo, at, createdAt: at, revision: 1,
  }
  state.passes.push(pass)
  enqueue(state, shift, 'pass.create', pass, at)
  return pass
}

export function correctPass(state, shiftId, passId, revision, updates, reason, voided, at) {
  const shift = requireActive(state, shiftId)
  const index = state.passes.findIndex((pass) => pass.id === passId && pass.shiftId === shiftId && !pass.voided)
  const previous = state.passes[index]
  if (!previous || previous.revision !== revision) throw new Error('El paso cambió. Ábrelo de nuevo.')
  if (!reasons.includes(reason)) throw new Error('Selecciona un motivo de corrección.')
  if (!voided) {
    if (reason === 'Duplicado') throw new Error('Usa «Anular paso» para un duplicado.')
    requireLane(shift, updates.routeId, updates.directionId)
    if (!Number.isFinite(updates.at) || updates.at > at) throw new Error('Ingresa una hora válida del paso.')
    if (!shift.demo && updates.at < shift.startedAt) throw new Error('La hora debe pertenecer al turno.')
    updates = { ...updates, vehicle: normalizeVehicle(updates.vehicle, updates.vehicleType) }
  }
  const corrected = {
    ...previous, ...(voided ? {} : updates), voided, revision: revision + 1,
    audit: [...(previous.audit ?? []), {
      reason, operator: shift.operator, at, voided,
      previous: {
        vehicle: previous.vehicle, vehicleType: previous.vehicleType, at: previous.at,
        routeId: previous.routeId, directionId: previous.directionId, tripId: previous.tripId,
      },
    }],
  }
  if (!voided && pointById(shift.pointId).kind === 'control' && !vehicleMatches(previous, corrected)) {
    corrected.tripId = expectedTrips(state, shift, corrected.routeId, corrected.directionId)
      .find((trip) => vehicleMatches(corrected, trip))?.tripId ?? null
  }
  state.passes[index] = corrected
  enqueue(state, shift, voided ? 'pass.void' : 'pass.update', corrected, at)
}

export function closeShift(state, shiftId, at) {
  const shift = requireActive(state, shiftId)
  shift.report = turnReport(state, shift)
  shift.closedAt = at
  state.activeShiftId = null
  enqueue(state, shift, 'shift.close', { closedAt: at, report: shift.report }, at)
  return shift
}
