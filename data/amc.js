// Valores iniciales de la tabla 5-18 del diagnóstico AMC, circa 2022.
export const routes = [
  { id: 'TS23', operator: 'Trasan', speedKmh: 15.4, headways: [210, 480], outboundRange: [180, 240] },
  { id: 'TO03', operator: 'Transoriental', speedKmh: 15, headways: [240, 660] },
  { id: 'CD01', operator: 'Corta Distancia', speedKmh: 14.6, headways: [300, 1020] },
  { id: 'GS07', operator: 'Guasimales', speedKmh: 18, headways: [240, 900] },
]

export const directions = ['Ida', 'Vuelta']

export const points = [
  { id: 'la-parada', name: 'Reloj La Parada', detail: 'Corredor Villa del Rosario', distanceKm: 6.2, kind: 'control' },
  { id: 'centro', name: 'Despacho Centro', detail: 'Terminal', distanceKm: 0, kind: 'dispatch' },
]

export const operators = ['Planillero 1', 'Planillero 2', 'Planillero 3']

export const frequencies = routes.flatMap(({ id, headways }) =>
  headways.map((headway, directionId) => ({
    routeId: id,
    directionId,
    tripId: `${id}-${directionId}-patron`,
    headwaySecs: headway,
    startTime: null,
    endTime: null,
    exactTimes: 0,
  })),
)
