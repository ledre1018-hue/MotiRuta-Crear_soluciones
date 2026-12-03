---
name: motiruta-planillero
description: Implementa y verifica el MVP de MotiRuta para planilleros de Cúcuta y su Área Metropolitana. Úsala para cambiar intervalos por sentido, pasos, despachos, correcciones, cierre, PWA offline o la interfaz operativa.
---

# Planillero de MotiRuta

## Operación por intervalos

- Calcula `h = t_paso - t_paso_anterior` en el mismo punto, ruta y sentido, usando pasos activos en orden cronológico. El primer paso queda sin clasificación. Al corregir o anular, vuelve a calcular los intervalos afectados y conserva una bitácora con motivo y autor.
- Cada sentido tiene su propio objetivo `H`. En 35 de 93 rutas del diagnóstico del AMC, Ida y Vuelta difieren en más de 50 %.
- Usa umbrales configurables. «Bien» incluye `0,5 × H` y `1,5 × H`. Bajo el límite inferior, muestra «Muy junto» y sugiere retener. Sobre el superior, muestra «Hueco» y permite registrar una novedad.
- Para un despacho, sugiere la próxima salida con `t_salida_anterior + H`. Para una llegada, calcula `t_salida + (d / V) × 60` con distancia en km, velocidad en km/h y duración en minutos. El aviso de retraso aparece cuando la espera supera cinco minutos.
- Usa identificadores estables de ruta, sentido, viaje y punto. Conserva el intervalo objetivo en segundos y deja espacio para asociar ventanas de servicio y un viaje patrón para `frequencies.txt` de GTFS (`trip_id`, `start_time`, `end_time`, `headway_secs`, `exact_times=0`).

## Datos iniciales

Valores de ejemplo del diagnóstico AMC compartidos para el MVP. El README sitúa esa base alrededor de 2022.

| Ruta | Operador | Ida (min) | Vuelta (min) | Velocidad (km/h) |
| --- | --- | ---: | ---: | ---: |
| TS23 | Trasan | 3–4 | 8 | 15,4 |
| TO03 | Transoriental | 4 | 11 | 15,0 |
| CD01 | Corta Distancia | 5 | 17 | 14,6 |
| GS07 | Guasimales | 4 | 15 | 18,0 |

- Reloj La Parada · km 6,2 del origen, corredor Villa del Rosario.
- Despacho Centro, terminal.
- TS23 Ida arranca con un objetivo configurable de 3,5 min y conserva el rango original. Identifica los vehículos de demostración como simulados.

## Experiencia operativa

Identidad «Cúcuta en vía». Prioriza una mano, contraste al sol, objetivos táctiles amplios y etiquetas junto a los colores. Diseña a 390 px y adapta la planilla a tres columnas en escritorio. Usa carbón `#161616`, acento de marca `#D92D20`, fondo `#F5F7F7` y tarjetas blancas con borde. Píldoras de servicio según estado: Bien `#15803D`/`#DCFCE7`, Muy junto `#B91C1C`/`#FEE2E2`, Hueco `#B45309`/`#FEF3C7`. Sin conexión usa `#FEF08A`. Referencia visual y prioridad de activos exportados disponibles en el repositorio. [Stitch](https://stitch.google.com/projects/3522856333280000395)

1. Inicio rápido con planillero, punto y rutas del turno.
2. Planilla del punto con hora, estado offline, modo candado de bolsillo, rutas rápidas, Ida/Vuelta, porcentaje Bien, métricas, esperadas y últimos pasos.
3. Registro por número interno o placa con teclado grande, micrófono simulado, vista previa del semáforo, novedad rápida y foto.
4. Corrección con motivo obligatorio para editar o anular. Motivos iniciales: Número interno, Hora, Ruta o sentido, Duplicado.
5. Planilla del día con KPIs y desglose por ruta y sentido, cierre/relevo y comprobante compartible.

Persiste cada cambio junto con su operación pendiente, con un identificador estable para sincronización futura y reintentos. La cola permanece pendiente hasta que exista una confirmación del servidor. Mantén disponible el modo sin conexión tras la primera carga. Muestra la diferencia entre hora local y hora oficial simulada y usa la hora de Bogotá en pantalla y en el cierre. Sigue el flujo Git en [AGENTS.md](../../../AGENTS.md).
