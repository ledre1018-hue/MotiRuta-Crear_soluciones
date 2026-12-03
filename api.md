# BusTrack — Contrato API REST v1

Versión 0.1 · Base `/api/v1`. JSON UTF-8, instantes ISO 8601 UTC e intervalos en segundos. Los IDs de catálogos, planillas y viajes son bigint. Los IDs de pasos y operaciones son UUID. La empresa se resuelve desde la identidad autenticada.

## Implementación inicial

- La autenticación usa una sesión con cookie `JSESSIONID`. Obtén el encabezado y token mediante `GET /auth/csrf`, envíalos con `POST /auth/login` y vuelve a obtener el token después de iniciar sesión. Las escrituras y `POST /auth/logout` requieren ese encabezado y la cookie. `GET /auth/me` devuelve la identidad de la sesión.
- El planillero puede consultar sus vínculos vigentes en `GET /ruta-puntos-control`, buscar vehículos en `GET /vehiculos?q=001` y abrir o recuperar una planilla propia con `POST /planillas`, `GET /planillas/{id}` y `GET /planillas?estado=ABIERTA`. La búsqueda de vehículos está limitada a la empresa.
- El administrador de empresa puede crear vehículos con `POST /vehiculos` y editarlos con `PATCH /vehiculos/{id}`. El detalle se consulta con `GET /vehiculos/{id}`. La placa se guarda en mayúsculas sin espacios ni guiones. El número interno conserva los ceros iniciales.
- Para editar, envía `version` y los campos que cambian. Para desactivar o reactivar envía `activo`. Para borrar un valor opcional, usa una cadena vacía para `tipo` o `0` para `capacidad` y `anio`. Un duplicado o una versión obsoleta devuelve `409`. Los vehículos desactivados se consultan con `GET /vehiculos?activo=false` y conservan sus pasos previos.
- `POST /pasos` acepta el origen `MANUAL` con hora inmediata del servidor. Requiere los UUID de paso y operación. El historial se consulta con `GET /pasos?planillaId=...` o `GET /pasos/{id}`. La clasificación usa la duración exacta y el valor entero de la respuesta muestra los segundos completos.
- `GET /pasos?planillaId=...&rutaPuntoControlId=...` filtra el historial por servicio. El listado incluye `placa` y `numeroInterno`. `GET /ruta-puntos-control/{id}/estado` devuelve la hora del servidor, el último paso válido y el objetivo vigente del servicio asignado.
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
Authorization: Bearer <token> si se elige JWT; expiración corta, renovación segura y revocación según implementación. HTTPS en producción. No confiar en roles ni empresa del payload. ADMIN_EMPRESA (A) y PLANILLERO (P) solo con alcance autorizado. Listados `page=0&size=20` (máximo 100), orden estable; respuesta `{ "items": [], "page": 0, "size": 20, "totalElements": 0 }`. No devolver entidades JPA ni passwordHash. Validación Bean Validation y servicio.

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
| POST /viajes | vehiculoId,rutaSentidoId | 201 viaje con salida servidor | P autorizado en despacho |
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
Online inmediato omite horaEvento. Si se edita hora, incluir horaEvento y motivoHora. Para offline usar MANUAL_OFFLINE, horaEvento y desfaseMs si se conoce. El interno/placa se busca primero en GET /vehiculos?q=214; enviar vehiculoId real, no confundir con número interno.

```json
{"id":"97a1a8cf-f40c-4d84-8a23-46f326a1a001","planillaId":15,"rutaPuntoControlId":8,"vehiculoId":214,"viajeId":null,"horaEvento":"2026-12-03T12:42:00Z","horaRecepcion":"2026-12-03T12:42:00Z","intervaloRealSegundos":240,"intervaloObjetivoSegundos":240,"estadoIntervalo":"BIEN","estado":"VALIDO","version":0}
```
201 y Location `/api/v1/pasos/{id}`. Resultado calculado definitivamente por servidor. Reintento idéntico 200; para obtener estado recalculado más reciente consultar GET. El frontend muestra vista previa provisional, no decisión oficial.

### 3.2 Corrección y anulación
```json
{"vehiculoId":213,"motivo":"Número interno digitado incorrectamente","version":0}
```
PATCH acepta solo vehiculoId, rutaPuntoControlId, horaEvento, viajeId (null explícito desvincula), motivo y version. Ausencia de campo conserva valor. El servidor valida origen/destino, recalcula y audita. `POST /pasos/{id}/anulaciones` recibe `{ "motivo":"Registro duplicado", "version":1 }`. Usar Idempotency-Key en mutaciones que puedan reintentarse; nunca eliminar físicamente.

### 3.3 Resumen
```json
{"planillaId":15,"estado":"ABIERTA","totalPasosValidos":4,"muyJuntos":1,"huecos":1,"bien":1,"sinReferencia":1,"anulados":0,"grupos":[{"rutaSentidoId":2,"pasosValidos":4,"intervaloPromedioSegundos":260,"muyJuntos":1,"huecos":1,"bien":1,"sinReferencia":1}]}
```
Media ilustrativa para intervalos 480,60,240 segundos. Cierre requiere conexión, cola local vacía, versión y confirmación. El servidor no conoce operaciones que nunca recibió.

## 4. Sincronización offline
MVP: abrir planilla y descargar catálogos online antes del turno. Registrar pasos offline sobre esa planilla; correcciones sobre pasos ya sincronizados pueden entrar a cola con versión. Apertura/despacho offline quedan como ampliación pendiente. No cerrar definitivamente offline.

`POST /sincronizacion/operaciones` procesa un lote ordenado, cada operación en transacción independiente. Límite inicial propuesto 50 operaciones. Si una dependencia falla, marcar DEPENDENCIA_PENDIENTE. El cliente conserva UUID y carga en reintentos.
```json
{"operaciones":[{"operacionId":"e9a3b093-f731-43ad-98bb-8fa22c6c0012","tipo":"REGISTRAR_PASO","dependeDe":[],"payload":{"id":"97a1a8cf-f40c-4d84-8a23-46f326a1a001","planillaId":15,"rutaPuntoControlId":8,"vehiculoId":214,"origen":"MANUAL_OFFLINE","horaEvento":"2026-12-03T12:42:00Z"}}]}
```
```json
{"resultados":[{"operacionId":"e9a3b093-f731-43ad-98bb-8fa22c6c0012","estado":"APLICADA","codigoHttp":201,"recursoId":"97a1a8cf-f40c-4d84-8a23-46f326a1a001"}]}
```
Estados: APLICADA, YA_APLICADA, CONFLICTO, RECHAZADA, DEPENDENCIA_PENDIENTE. Lote válido devuelve 200 aun con conflictos individuales; error de autenticación o formato global devuelve 401/400. CORREGIR_PASO y ANULAR_PASO incluyen pasoId y version. Reconsultar afectados tras sincronizar. Reintento de fallos transitorios; conflictos permanentes requieren intervención. El hash de payload excluye metadatos de transporte variables, pero incluye tipo y datos semánticos.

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
Documentar OpenAPI desde controladores DTO; pruebas MockMvc de 400/401/403/409 y Testcontainers para persistencia, recálculo y concurrencia. El contrato no se ha ejecutado: ajustar nombres/versiones antes de publicar y mantener compatibilidad v1. No enviar datos personales en logs.
