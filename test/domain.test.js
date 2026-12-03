import { test } from 'node:test'
import assert from 'node:assert/strict'
import {
  classify, classifyPasses, closeShift, correctPass, expectedAt, expectedTrips,
  nextDeparture, recordPass, rulesFor, startShift, turnReport,
} from '../src/domain.js'

const date = Date.parse('2026-12-01T12:00:00-05:00')
const initial = () => ({ activeShiftId: null, shifts: [], passes: [], queue: [], settings: {} })
const open = (state, pointId, at = date) => startShift(state, {
  operator: 'Planillero 1', pointId, routeIds: ['TS23', 'TO03'], demo: false,
}, at)
const draft = (vehicle, routeId = 'TS23', directionId = 0) => ({ vehicle, routeId, directionId, vehicleType: 'internal' })

test('los límites son inclusivos y los objetivos dependen del sentido', () => {
  const state = initial()
  const outbound = rulesFor(state, 'TS23', 0)
  assert.equal(outbound.headwaySecs, 210)
  assert.equal(rulesFor(state, 'TS23', 1).headwaySecs, 480)
  assert.equal(classify(104.99, outbound), 'close')
  assert.equal(classify(105, outbound), 'good')
  assert.equal(classify(315, outbound), 'good')
  assert.equal(classify(315.01, outbound), 'gap')
  assert.equal(classify(null, outbound), 'first')
  assert.equal(nextDeparture(date, outbound), date + 210_000)
})

test('separa rutas, puntos y sentidos y cambia el intervalo del siguiente al anular', () => {
  const state = initial()
  const dispatch = open(state, 'centro')
  recordPass(state, dispatch.id, draft('100'), date)
  closeShift(state, dispatch.id, date)
  const control = open(state, 'la-parada')
  recordPass(state, control.id, draft('101'), date)
  recordPass(state, control.id, draft('102', 'TO03'), date + 10_000)
  recordPass(state, control.id, draft('103', 'TS23', 1), date + 15_000)
  const middle = recordPass(state, control.id, draft('104'), date + 30_000)
  const last = recordPass(state, control.id, draft('105'), date + 330_000)
  assert.deepEqual(classifyPasses(state).map((item) => item.status), ['good', 'close', 'first', 'first', 'first', 'first'])
  correctPass(state, control.id, middle.id, 1, {}, 'Duplicado', true, date + 340_000)
  assert.equal(classifyPasses(state).find((item) => item.id === last.id).status, 'gap')
  assert.equal(state.queue.at(-1).type, 'pass.void')
  assert.equal(turnReport(state, control).counts.total, 4)
})

test('vincula salida y paso por viaje y vuelve a esperar si se anula el paso', () => {
  const state = initial()
  const dispatch = open(state, 'centro')
  const trip = recordPass(state, dispatch.id, draft('700'), date)
  closeShift(state, dispatch.id, date)
  const control = open(state, 'la-parada')
  const [expected] = expectedTrips(state, control, 'TS23', 0)
  assert.equal(expected.eta, expectedAt(date, 6.2, 15.4))
  const arrival = recordPass(state, control.id, { ...draft('700'), tripId: trip.tripId }, date + 30_000)
  assert.deepEqual(expectedTrips(state, control, 'TS23', 0), [])
  assert.throws(() => recordPass(state, control.id, { ...draft('700'), tripId: trip.tripId }, date + 31_000))
  correctPass(state, control.id, arrival.id, 1, {}, 'Duplicado', true, date + 45_000)
  assert.equal(expectedTrips(state, control, 'TS23', 0).length, 1)
})
