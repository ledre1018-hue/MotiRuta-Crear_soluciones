# BusTrack — Modelo de datos

Versión 0.1 · Diseño lógico propuesto para PostgreSQL, Spring Data JPA y Flyway. No es una migración ejecutable. La implementación vigente usa Spring JDBC (no JPA) con las migraciones Flyway V1–V9 de `backend/src/main/resources/db/migration`, que sí son ejecutables. Fuentes: sección 6 del informe y README.

## 1. Convenciones
IDs de catálogo bigint identity; UUID generado por cliente para pasos y operaciones. Planillas y viajes bigint asignados por servidor (MVP requiere apertura y despacho online; offline registra pasos sobre planilla existente, véase API). Instantes timestamptz; Java Instant. Horas de franja time y fechas locales date. Distancias numeric(10,3), velocidad numeric(8,3), intervalos segundos integer. Campos de auditoría created_at, updated_at, version en entidades editables. Nombres físicos snake_case. NOT NULL salvo indicación ?. No persistir texto de contraseña. Usar enum Java STRING con CHECK de BD.

## 2. Diagrama ER
```mermaid
erDiagram
 EMPRESA ||--o{ USUARIO : tiene
 EMPRESA ||--o{ VEHICULO : tiene
 EMPRESA ||--o{ RUTA : opera
 RUTA ||--o{ RUTA_SENTIDO : contiene
 RUTA_SENTIDO ||--o{ RUTA_PUNTO_CONTROL : recorre
 PUNTO_CONTROL ||--o{ RUTA_PUNTO_CONTROL : vincula
 RUTA_SENTIDO ||--o{ CONFIG_INTERVALO : configura
 RUTA_PUNTO_CONTROL o|--o{ CONFIG_INTERVALO : especifica
 USUARIO ||--o{ ASIGNACION_PLANILLERO : recibe
 RUTA_PUNTO_CONTROL ||--o{ ASIGNACION_PLANILLERO : habilita
 USUARIO ||--o{ PLANILLA : abre
 PUNTO_CONTROL ||--o{ PLANILLA : agrupa
 VEHICULO ||--o{ VIAJE : realiza
 RUTA_SENTIDO ||--o{ VIAJE : identifica
 VIAJE o|--o{ PASO : vincula
 VEHICULO ||--o{ PASO : identifica
 RUTA_PUNTO_CONTROL ||--o{ PASO : registra
 PLANILLA ||--o{ PASO : contiene
 USUARIO ||--o{ PASO : registra
 CONFIG_INTERVALO o|--o{ PASO : aplica
 PASO ||--o{ AUDITORIA_PASO : conserva
 USUARIO ||--o{ AUDITORIA_PASO : realiza
 USUARIO ||--o{ OPERACION_SYNC : envia
```

## 3. Diccionario de datos
En las siguientes tablas, PK indica clave primaria y FK indica clave foránea; ? permite nulo. Las restricciones entre tablas son obligatorias aunque se implementen inicialmente en servicio transaccional.

| Tabla | Campos y tipos | Restricciones |
|---|---|---|
| empresa | id bigint PK, nombre varchar(150), nit varchar(30)?, activo boolean | NIT único cuando existe |
| usuario | id bigint PK, empresa_id FK, username varchar(80), password_hash varchar(100), rol varchar(30), activo boolean | username global único normalizado; ADMIN_EMPRESA/PLANILLERO en MVP |
| vehiculo | id bigint PK, empresa_id FK, placa varchar(15), numero_interno varchar(20), tipo varchar(20)?, capacidad int?, anio int?, activo boolean | placa única; UNIQUE(empresa_id,numero_interno); capacidad positiva si existe |
| ruta | id bigint PK, empresa_id FK, codigo varchar(30), nombre varchar(150), longitud_total_km numeric?, activo boolean | UNIQUE(empresa_id,codigo); longitud positiva |
| ruta_sentido | id bigint PK, ruta_id FK, sentido varchar(10), longitud_km numeric?, activo boolean | UNIQUE(ruta_id,sentido); IDA/VUELTA |
| punto_control | id bigint PK, empresa_propietaria_id FK?, nombre varchar(120), latitud numeric(9,6)?, longitud numeric(9,6)?, activo boolean | coordenadas ambas o ninguna, rangos válidos; los puntos compartidos se consultan por vínculo |
| ruta_punto_control | id bigint PK, ruta_sentido_id FK, punto_control_id FK, orden int, distancia_origen_km numeric?, tipo varchar(20), activo boolean | UNIQUE(sentido,orden) y UNIQUE(sentido,punto); orden >0, distancia >=0, DESPACHO/RELOJ |
| config_intervalo | id bigint PK, ruta_sentido_id FK, ruta_punto_control_id FK?, hora_inicio time, hora_fin time, vigencia_desde date, vigencia_hasta date?, intervalo_seg int, velocidad_kmh numeric?, umbral_inferior numeric, umbral_superior numeric | intervalos positivos, umbrales 0<inferior<1<superior; punto debe pertenecer al sentido; sin solapamientos por alcance |
| asignacion_planillero | id bigint PK, usuario_id FK, ruta_punto_control_id FK, desde timestamptz, hasta timestamptz? | usuario PLANILLERO, empresa compatible, vigencia no solapada para par |
| planilla | id bigint PK, usuario_id FK, punto_control_id FK, apertura timestamptz, cierre timestamptz?, estado varchar(12), version bigint | ABIERTA/CERRADA; índice único parcial usuario/punto donde ABIERTA; cierre >= apertura |
| viaje | id bigint PK, vehiculo_id FK, ruta_sentido_id y ruta_punto_control_id FK, planilla_id y usuario_id FK, salida timestamptz, fin timestamptz?, estado varchar(15), orden_origen int, distancia_origen_km numeric? | ACTIVO/FINALIZADO, un viaje activo por vehículo y registro del despacho de origen |
| paso | id uuid PK, planilla_id FK, viaje_id FK?, vehiculo_id FK, ruta_punto_control_id FK, usuario_id FK, hora_evento timestamptz, hora_recepcion timestamptz, origen varchar(15), estado varchar(12), config_intervalo_id FK?, intervalo_real_seg int?, objetivo_seg int?, umbral_inferior numeric?, umbral_superior numeric?, estado_intervalo varchar(20), version bigint, desfase_ms bigint?, motivo_hora text? | MANUAL/MANUAL_OFFLINE (GPS futuro); VALIDO/ANULADO; intervalo no negativo, objetivo positivo; coherencia de planilla/usuario/vehículo/viaje |
| auditoria_paso | id bigint PK, paso_id FK, usuario_id FK?, tipo varchar(25), motivo text, datos_antes jsonb?, datos_despues jsonb, fecha timestamptz | CORRECCION/ANULACION/RECALCULO; usuario nulo solo para proceso automático identificado |
| operacion_sync | id uuid PK, usuario_id FK, tipo varchar(30), hash_payload varchar(64), resultado jsonb, fecha_recepcion timestamptz | UUID único; verificar dueño antes de devolver resultado; retención definida antes de piloto |

Opcional posterior: novedad(id, viaje_id, tipo, nota, hora, usuario_id); geometría PostGIS en ruta_sentido; conductor y asignación vehículo/turno tras validar datos. Auditoría de configuración y cierre: tabla de eventos administrativos con actor, recurso, antes/después, motivo y fecha, propuesta transversal.

## 4. Relaciones e integridad
- Un usuario pertenece a una empresa; un reloj físico puede servir a varias empresas. En MVP cada planilla tiene propietario de una empresa y solo incluye vínculos autorizados de esa empresa.
- Un paso pertenece a un reloj de su planilla y a un servicio autorizado; un viaje, si existe, coincide con vehículo y sentido.
- Un cambio de configuración crea una nueva vigencia; no sobreescribe parámetros históricos de pasos.
- No usar cascade REMOVE sobre catálogos, viajes, planillas o pasos históricos. Asociaciones JPA ManyToOne LAZY; DTO de respuesta separado.
- Restricciones de solapamiento: validar transaccionalmente y bloquear ámbito de configuración; considerar exclusion constraints de PostgreSQL en migración. Representar fin de día sin perder el último instante: permitir 24:00 en BD mediante representación de segundos del día 0..86400 si Java LocalTime no lo admite; ajustar el tipo de franja en la migración.

## 5. Índices recomendados
- paso(ruta_punto_control_id, hora_evento, id) WHERE estado='VALIDO': búsquedas de anterior/siguiente.
- paso(planilla_id, hora_evento, id): historial y resumen.
- viaje(ruta_sentido_id, estado, salida): esperadas.
- config_intervalo(ruta_sentido_id, ruta_punto_control_id, vigencia_desde): resolución.
- asignacion_planillero(usuario_id, ruta_punto_control_id): permisos.
- auditoria_paso(paso_id, fecha): trazabilidad.

## 6. Transacciones críticas
Registro/corrección/anulación: comprobar idempotencia y permisos, bloquear filas ruta_punto_control afectadas en orden ascendente, comprobar planilla y versión, persistir, recalcular afectados, auditar, guardar resultado idempotente y confirmar. Cierre: bloquear planilla, revisar estado y versión; el registro concurrente también debe bloquear planilla según orden global acordado (planilla primero, vínculos después; si operación afectara varias planillas, orden por ID). Pruebas de concurrencia en PostgreSQL, no solo H2.

## 7. Migraciones y semillas
V1: empresa, usuario, vehículo, ruta y sentido. V2: relojes, vínculos, configuraciones y asignaciones. V3: planilla, paso y auditoría. V4: operaciones idempotentes e índices adicionales. V5: propiedad de los puntos vinculados a una sola empresa. V6: versiones de objetivos y asignaciones. V7: operaciones idempotentes de corrección y anulación. V8: viajes, salidas idempotentes y vínculo opcional entre viaje y paso. V9: origen manual sin conexión y desfase informado por el dispositivo. La semilla de desarrollo incluye empresa DEMO, ruta DEMO01 IDA/VUELTA, reloj DEMO, intervalo 240/480 s y dos vehículos ficticios. Usar Flyway para aplicar las migraciones.

## 8. Decisiones pendientes
Confirmar si un planillero trabaja para varias empresas, si una ruta repite reloj, si existe viaje por ciclo o sentido, duración y cierre de turno, resolución de eventos tardíos y retención. Este esquema supone operación offline con planilla ya abierta online; ampliar a apertura offline requeriría UUID para planillas/viajes y resolución de dependencias. No se diseñó esa ampliación como requisito confirmado.
