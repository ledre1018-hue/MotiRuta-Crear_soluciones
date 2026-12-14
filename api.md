# BusTrack — Contrato API REST v1

Versión 0.1 · Base `/api/v1`. JSON UTF-8, instantes ISO 8601 UTC e intervalos en segundos. Los IDs de catálogos, planillas y viajes son bigint. Los IDs de pasos y operaciones son UUID. La empresa se resuelve desde la identidad autenticada.

## Implementación inicial

- La autenticación usa una sesión con cookie `JSESSIONID`. Obtén el encabezado y token mediante `GET /auth/csrf`, envíalos con `POST /auth/login` y vuelve a obtener el token después de iniciar sesión. Las escrituras y `POST /auth/logout` requieren ese encabezado y la cookie. `GET /auth/me` devuelve la identidad de la sesión.
- El planillero puede consultar sus vínculos vigentes en `GET /ruta-puntos-control`, buscar vehículos en `GET /vehiculos?q=001` y abrir o recuperar una planilla propia con `POST /planillas`, `GET /planillas/{id}` y `GET /planillas?estado=ABIERTA`. La búsqueda de vehículos está limitada a la empresa.
- El administrador de empresa puede crear vehículos con `POST /vehiculos` y editarlos con `PATCH /vehiculos/{id}`. El detalle se consulta con `GET /vehiculos/{id}`. La placa se guarda en mayúsculas sin espacios ni guiones. El número interno conserva los ceros iniciales.
- Para editar, envía `version` y los campos que cambian. Para desactivar o reactivar envía `activo`. Para borrar un valor opcional, usa una cadena vacía para `tipo` o `0` para `capacidad` y `anio`. Un duplicado o una versión obsoleta devuelve `409`. Los vehículos desactivados se consultan con `GET /vehiculos?activo=false` y conservan sus pasos previos.
- `POST /pasos` acepta el origen `MANUAL` con hora inmediata del servidor. Requiere los UUID de paso y operación. El historial se consulta con `GET /pasos?planillaId=...` o `GET /pasos/{id}`. La clasificación usa la duración exacta y el valor entero de la respuesta muestra los segundos completos.
- `GET /pasos?planillaId=...&rutaPuntoControlId=...` filtra el historial por servicio. El listado incluye `placa` y `numeroInterno`. `GET /ruta-puntos-control/{id}/estado` devuelve la hora del servidor, el último paso válido y el objetivo vigente del servicio asignado.
- `POST /viajes` registra una salida desde una planilla de despacho abierta. `GET /ruta-puntos-control/{id}/esperadas` lista los viajes activos pendientes de paso en un reloj posterior. El registro de pasos acepta un `viajeId` opcional.
- `PATCH /pasos/{id}` corrige vehículo, hora o vínculo. `POST /pasos/{id}/anulaciones` anula un paso. Ambas rutas requieren motivo, versión e `Idempotency-Key`. `GET /pasos/{id}/auditoria` lista los cambios para el administrador de la empresa del paso.
- `POST /sincronizacion/operaciones` acepta lotes de registros, correcciones y anulaciones. Devuelve el resultado de cada operación con su UUID.
- `GET /planillas/{id}/resumen` devuelve los totales de la planilla propia y los agrupa por ruta y sentido. `POST /planillas/{id}/cierre` recibe `version` y devuelve la planilla cerrada. Un reintento con la versión usada para cerrarla devuelve esa misma planilla. Para recuperar un turno, el listado acepta `estado=ABIERTA` o `estado=CERRADA` y el filtro opcional `puntoControlId`.
- Las demás rutas y variantes de los ejemplos forman parte del contrato propuesto.

### Administración de rutas y relojes

Las rutas de esta tabla usan el prefijo `/api/v1/admin` y requieren `ADMIN_EMPRESA`. Los listados devuelven arreglos JSON. Las altas responden `201` y las ediciones completas por `PUT` requieren la última `version`.

| Listado y alta | Edición | Datos |
|---|---|---|
| `GET /rutas`, `POST /rutas` | `PUT /rutas/{id}` | `codigo`, `nombre`, `longitudTotalKm` opcional, `activo` |
| `GET /rutas/{id}/sentidos`, `POST /rutas/{id}/sentidos` | `PUT /sentidos/{id}` | `sentido` al crear, `longitudKm` opcional, `activo` al editar |
| `GET /puntos-control`, `POST /puntos-control` | `PUT /puntos-control/{id}` | `nombre`, `latitud` y `longitud` juntas si se indican, `activo` |
| `GET /sentidos/{id}/vinculos`, `POST /sentidos/{id}/vinculos` | `PUT /vinculos/{id}` | `puntoControlId` al crear, `orden`, `distanciaOrigenKm` opcional, `tipo` (`RELOJ` o `DESPACHO`), `activo` al editar |
| `GET /sentidos/{id}/objetivos`, `POST /sentidos/{id}/objetivos` | `PUT /sentidos/{id}/objetivos/{objetivoId}` | `rutaPuntoControlId` opcional, `segundoInicio`, `segundoFin`, `vigenciaDesde`, `vigenciaHasta` opcional, `intervaloSeg`, velocidad y umbrales opcionales |
| `GET /vinculos/{id}/asignaciones`, `POST /vinculos/{id}/asignaciones` | `PUT /vinculos/{id}/asignaciones/{asignacionId}` | `usuarioId` al crear, `desde`, `hasta` opcional, ambos con zona horaria |

`GET /planilleros` devuelve las cuentas activas de la empresa que se pueden asignar. Las franjas usan segundos del día en Bogotá y admiten `86400` como fin excluido. Las fechas de vigencia también tienen un fin excluido. Un objetivo de punto prevalece sobre el objetivo general del sentido. Una vez iniciada la vigencia de un objetivo, se puede acortar su fecha final a partir del día siguiente e incorporar otra configuración al terminar. Los pasos conservan los valores de la configuración aplicada.

Un punto compartido ya vinculado a la empresa aparece como consultable con `editable: false`. Se puede vincular a otros sentidos de la misma empresa. Un registro ajeno devuelve `404`. Los duplicados, solapamientos y versiones obsoletas devuelven `409`.

## 1. Convenciones y seguridad
La implementación vigente usa sesión con cookie (ver «Implementación inicial»); `Authorization: Bearer <token>` (JWT) queda como variante propuesta no implementada. HTTPS en producción. No confiar en roles ni empresa del payload. ADMIN_EMPRESA (A) y PLANILLERO (P) solo con alcance autorizado. Listados `page=0&size=20` (máximo 100), orden estable; respuesta `{ "items": [], "page": 0, "size": 20, "totalElements": 0 }`. No devolver entidades JPA ni passwordHash. Validación Bean Validation y servicio.

## 2. Catálogos
| Método y ruta | Entrada / filtro | Resultado | Rol |
|---|---|---|---|
| POST /auth/login | username, password | 200 token, expiración, usuario/rol | público |
| GET /auth/me | — | 200 identidad y permisos | A/P |
| GET /empresas | — | 200 empresa autorizada | A |
| GET /vehiculos | q, activo | 200 página | A/P |
| POST /vehiculos | placa, numeroInterno, tipo?, capacidad?, anio? | 201 vehículo | A |
| GET /rutas | activo | 200 página | A/P |
| POST /rutas | codigo,nombre,longitudTotalKm? | 201 ruta | A |
| POST /rutas/{id}/sentidos | sentido,longitudKm? | 201 sentido | A |
| GET /puntos-control | — | 200 página | A/P |
| POST /puntos-control | nombre,latitud?,longitud? | 201 punto | A |
| POST /ruta-sentidos/{id}/puntos | puntoControlId,orden,distanciaOrigenKm?,tipo | 201 vínculo | A |
| GET /ruta-puntos-control | puntoControlId,rutaSentidoId | 200 página | A/P |
| GET /config-intervalos | rutaSentidoId,rutaPuntoControlId | 200 página | A/P |
| POST /config-intervalos | sentido/vínculo, franja, vigencia, intervalo, velocidad, umbrales | 201 configuración | A |
| GET /usuarios | — | 200 página sin secretos | A |
| POST /usuarios | username,password,rol | 201 usuario | A |
| POST /asignaciones-planillero | usuarioId,rutaPuntoControlId,desde,hasta? | 201 asignación | A |

Para vehículos, rutas, usuarios, vínculos y puntos: GET /{recurso}/{id}, PATCH /{recurso}/{id} con campos editables y version; desactivar mediante activo=false, sin DELETE físico. Administrador de empresa no crea otras empresas; aprovisionar por comando o proceso técnico seguro. Revisar permisos sobre reloj compartido: no modificar datos físicos de terceros sin autorización global; inicialmente solo operador técnico puede modificar reloj compartido. GET para P filtra asignaciones y catálogos de su empresa. Configuración histórica se cierra y versiona, no se modifica retroactivamente.

Ejemplo configuración:
```json
{"rutaSentidoId":2,"rutaPuntoControlId":8,"horaInicio":"06:00","horaFin":"08:00","vigenciaDesde":"2026-12-01","vigenciaHasta":null,"intervaloSegundos":240,"velocidadKmH":15.4,"umbralInferior":0.5,"umbralSuperior":1.5}
```
Valores ilustrativos, no programación real. `horaFin` admite 24:00 con parser específico o representación equivalente acordada.

## 3. Operación
| Método y ruta | Entrada | Respuesta | Rol |
|---|---|---|---|
| POST /planillas | puntoControlId | 201 planilla abierta | P |
| GET /planillas/{id} | — | 200 planilla | A/P |
| GET /planillas?estado=ABIERTA | filtros | 200 página | A/P |
| POST /viajes | vehiculoId,rutaSentidoId,planillaId? | 201 viaje con salida del servidor / 200 reintento | P autorizado en despacho |
| GET /pasos | planillaId?,rutaPuntoControlId?,desde?,hasta? | 200 página autorizada | A/P |
| POST /pasos | registro descrito abajo | 201 / 200 reintento | P |
| GET /pasos/{id} | — | 200 paso | A/P |
| PATCH /pasos/{id} | campos a corregir,motivo,version | 200 paso recalculado | P autorizado |
| POST /pasos/{id}/anulaciones | motivo,version | 200 paso anulado | P autorizado |
| GET /planillas/{id}/resumen | — | 200 totales y grupos | A/P |
| POST /planillas/{id}/cierre | version | 200 planilla cerrada | P propietario |
| GET /ruta-puntos-control/{id}/estado | — | 200 objetivo, último paso, tiempo servidor | A/P |
| GET /ruta-puntos-control/{id}/esperadas | — | 200 viajes con ETA o sin estimación | A/P |
| GET /pasos/{id}/auditoria | — | 200 historial paginado | A |

### 3.1 Registrar paso
```http
POST /api/v1/pasos
Content-Type: application/json
Idempotency-Key: e9a3b093-f731-43ad-98bb-8fa22c6c0012
```
```json
{"id":"97a1a8cf-f40c-4d84-8a23-46f326a1a001","planillaId":15,"rutaPuntoControlId":8,"vehiculoId":214,"viajeId":null,"origen":"MANUAL"}
```
El registro inmediato usa `MANUAL` y omite `horaEvento` y `desfaseMs`. Un registro sin conexión usa `MANUAL_OFFLINE`, incluye `horaEvento` con la hora del dispositivo y admite `desfaseMs` como dato informativo. La hora debe corresponder al turno abierto y ser anterior o igual a la recepción. La corrección de una hora ya registrada usa `PATCH` con motivo.

```json
{"id":"97a1a8cf-f40c-4d84-8a23-46f326a1a001","planillaId":15,"rutaPuntoControlId":8,"vehiculoId":214,"viajeId":null,"horaEvento":"2026-12-03T12:42:00Z","horaRecepcion":"2026-12-03T12:42:00Z","intervaloRealSegundos":240,"intervaloObjetivoSegundos":240,"estadoIntervalo":"BIEN","estado":"VALIDO","version":0}
```
201 y Location `/api/v1/pasos/{id}`. Resultado calculado definitivamente por servidor. Reintento idéntico 200; para obtener estado recalculado más reciente consultar GET. El frontend muestra vista previa provisional, no decisión oficial.

### 3.2 Corrección y anulación
```json
{"vehiculoId":213,"motivo":"Número interno digitado incorrectamente","version":0}
```
Los campos editables son `vehiculoId`, `rutaPuntoControlId`, `horaEvento` y `viajeId`. Omitir un campo conserva su valor. Usa `"viajeId":null` para desvincular un viaje de forma explícita. El vínculo destino debe estar asignado al planillero y pertenecer al mismo reloj. Indica la hora con zona horaria y dentro del turno abierto.

`POST /pasos/{id}/anulaciones` recibe `{ "motivo":"Registro duplicado", "version":1 }` y conserva el paso con estado `ANULADO`. Ambas operaciones requieren el encabezado `Idempotency-Key` con un UUID. Repetir la misma clave y carga devuelve el resultado original. Una versión obsoleta devuelve `409 VERSION_CONFLICT`. Consulta `GET /pasos/{id}` para recuperar el estado actual.

`GET /pasos/{id}/auditoria` admite `page` y `size`. Cada evento contiene `id`, `tipo`, `motivo`, `usuarioId`, `username`, `fecha`, `datosAntes` y `datosDespues`. Los dos estados conservan los nombres de columna del registro histórico. Un paso fuera de la empresa devuelve `404`.

### 3.3 Resumen
```json
{"planillaId":15,"estado":"ABIERTA","totalPasosValidos":4,"muyJuntos":1,"huecos":1,"bien":1,"sinReferencia":1,"anulados":0,"grupos":[{"rutaSentidoId":2,"pasosValidos":4,"intervaloPromedioSegundos":260,"muyJuntos":1,"huecos":1,"bien":1,"sinReferencia":1}]}
```
Media ilustrativa para intervalos 480,60,240 segundos. Cierre requiere conexión, cola local vacía, versión y confirmación. El servidor no conoce operaciones que nunca recibió.

### 3.4 Despacho y esperadas

`POST /viajes` requiere una planilla abierta en un vínculo `DESPACHO` del sentido indicado y asignado al planillero, un vehículo activo de su empresa y un UUID en `Idempotency-Key`. Si solo hay una planilla elegible, puedes omitir `planillaId`. La hora de salida se toma del servidor. Una nueva salida finaliza el viaje activo anterior del mismo vehículo. `GET /ruta-puntos-control/{id}/estado` devuelve también `ultimaSalida` y `proximaSalidaSugerida` en el despacho, con valores nulos cuando faltan datos.

`GET /ruta-puntos-control/{id}/esperadas` admite `page` y `size`. Cada elemento devuelve `viajeId`, `vehiculoId`, `placa`, `numeroInterno`, `salida` y `eta`. Incluye viajes activos del mismo sentido sin paso válido en ese punto, posterior al despacho. La `eta` se calcula con la diferencia entre las distancias del punto y del despacho, y con la velocidad vigente al salir en hora de Bogotá. Una configuración específica del punto prevalece sobre la general. Si faltan datos, `eta` es `null`. La lista ordena primero por ETA y luego por salida.

Al registrar o corregir un paso asociado, el viaje debe corresponder al vehículo y al sentido. La hora del paso debe estar dentro del viaje. Un paso sin viaje sigue entrando en el cálculo de intervalos.

## 4. Sincronización offline
El planillero abre la planilla y descarga el catálogo en línea. Puede registrar pasos sin conexión sobre ese turno y encolar correcciones y anulaciones de pasos ya consultados, con su versión. La apertura, el despacho y el cierre requieren conexión.

`POST /sincronizacion/operaciones` procesa hasta 50 operaciones por lote en el orden recibido, cada una en su propia transacción. Si una dependencia está pendiente, devuelve `DEPENDENCIA_PENDIENTE`. El cliente conserva UUID y carga en reintentos.
```json
{"operaciones":[{"operacionId":"e9a3b093-f731-43ad-98bb-8fa22c6c0012","tipo":"REGISTRAR_PASO","dependeDe":[],"payload":{"id":"97a1a8cf-f40c-4d84-8a23-46f326a1a001","planillaId":15,"rutaPuntoControlId":8,"vehiculoId":214,"origen":"MANUAL_OFFLINE","horaEvento":"2026-12-03T12:42:00Z"}}]}
```
```json
{"resultados":[{"operacionId":"e9a3b093-f731-43ad-98bb-8fa22c6c0012","estado":"APLICADA","codigoHttp":201,"recursoId":"97a1a8cf-f40c-4d84-8a23-46f326a1a001"}]}
```
Los estados son `APLICADA`, `YA_APLICADA`, `CONFLICTO`, `RECHAZADA` y `DEPENDENCIA_PENDIENTE`. Un lote válido devuelve 200 con `codigo` y `detalle` en las operaciones que requieren revisión. Los errores de autenticación o formato global devuelven 401 o 400. Para `CORREGIR_PASO` y `ANULAR_PASO`, incluye `pasoId` y `version` en `payload`. La hora del evento es parte de la carga semántica. El desfase y el cambio de zona horaria que conserva el mismo instante no cambian la idempotencia.

## 5. Errores
Formato `application/problem+json`:
```json
{"type":"about:blank","title":"Conflicto de versión","status":409,"detail":"El registro fue modificado por otro usuario.","code":"VERSION_CONFLICT","instance":"/api/v1/pasos/97a1a8cf-f40c-4d84-8a23-46f326a1a001"}
```
| HTTP | Uso |
|---|---|
| 200 | consulta, actualización o reintento exitoso |
| 201 | recurso creado |
| 400 | JSON/campo inválido, hora o intervalo inválido |
| 401 | credenciales ausentes/inválidas |
| 403 | acción no permitida |
| 404 | recurso inexistente o fuera de alcance cuando se evita revelar existencia |
| 409 | versión obsoleta, UUID incompatible, planilla cerrada, duplicidad única |
| 429 | límite de solicitudes, respetar Retry-After |
| 500/503 | fallo interno/temporal; no mostrar stack trace |

Códigos estables adicionales: VEHICULO_INCOMPATIBLE, PUNTO_NO_ASIGNADO, PLANILLA_CERRADA, CONFIG_SOLAPADA, UUID_CONFLICT. Sin configuración de intervalo no es error: SIN_REFERENCIA.

## 6. Implementación y pruebas
Documentar OpenAPI desde controladores DTO; pruebas MockMvc de 400/401/403/409 y Testcontainers para persistencia, recálculo y concurrencia. El contrato de «Implementación inicial» ya se ejecuta y está cubierto por pruebas de integración; el resto permanece como propuesta: ajustar nombres/versiones antes de publicar cualquier endpoint nuevo y mantener compatibilidad v1. No enviar datos personales en logs.
