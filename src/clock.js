const zone = 'America/Bogota'
const serverOffset = 7_000
const serverSample = Date.now() + serverOffset
const localSample = performance.now()

export const now = () => Math.round(serverSample + performance.now() - localSample)
export const clockDelta = () => Math.round((now() - Date.now()) / 1_000)

const hour = new Intl.DateTimeFormat('es-CO', {
  timeZone: zone, hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})
const second = new Intl.DateTimeFormat('es-CO', {
  timeZone: zone, hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
})
const date = new Intl.DateTimeFormat('es-CO', {
  timeZone: zone, day: 'numeric', month: 'long', year: 'numeric',
})

export const time = (value, showSeconds = false) =>
  value == null ? '—' : (showSeconds ? second : hour).format(value)
export const dateLabel = (value) => date.format(value)
export const dateInput = (value) => new Date(value - 5 * 3_600_000).toISOString().slice(0, 10)
export const parseLocalTime = (value) => Date.parse(`${value}-05:00`)
