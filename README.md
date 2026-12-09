# BusTrack

Sistema de gestión y control operativo del transporte público colectivo de Cúcuta y su Área Metropolitana. Digitaliza la planilla del punto de control y permite registrar pasos, medir intervalos entre vehículos y detectar irregularidades del servicio.

BusTrack es el nombre de la demo web de MotiRuta. El [diseño inicial de MotiRuta](README-diseno.md) recoge el diagnóstico y la propuesta con los que empezó el proyecto.

> Estado: versión web para pruebas locales. El planillero puede abrir y cerrar turnos, registrar pasos en línea y consultar el historial y el resumen. El administrador de empresa puede gestionar vehículos, rutas, sentidos y puntos de control, configurar intervalos objetivo y asignar planilleros. Los datos del informe son históricos (aprox. 2022) y las reglas operativas requieren validación en campo.

## 1. Objetivo y alcance

El producto inicial está dirigido al **planillero**. No es una aplicación de navegación para pasajeros ni un sistema de rastreo GPS en esta primera etapa. Regula por intervalos, no por puntualidad frente a un horario fijo.

### MVP

- Autenticación y autorización por empresa y punto de control.
- Administración de empresas, vehículos (placa e interno), rutas, sentidos, puntos e intervalos objetivo por franja horaria.
- Apertura de turno/planilla, registro de salidas y pasos manuales.
- Cálculo de intervalos y semáforo; lista de últimos pasos y próximas llegadas estimadas cuando existan datos suficientes.
- Corrección y anulación de registros con motivo y auditoría.
- Resumen y cierre de planilla por ruta y sentido.
- PWA con almacenamiento local y sincronización cuando regrese la conexión.

Fuera del MVP: GPS continuo, aplicación de pasajeros, optimización automática de flota, sanciones automáticas, exportación GTFS y reportes avanzados.

## 2. Roles propuestos

| Rol | Permisos |
|---|---|
| ADMIN_EMPRESA | Configurar datos de su empresa, asignar planilleros, consultar planillas y auditoría. |
| PLANILLERO | Operar puntos asignados, abrir/cerrar planilla, registrar y corregir pasos. |
| CONSULTA_AMC | Consulta autorizada de reportes (posterior al MVP). |
| CONDUCTOR | Compartir ubicación en una fase posterior. |

La empresa se obtiene de la identidad y permisos del usuario, no se confía en un ID enviado por el cliente. Si un reloj atiende varias empresas, se requiere una asignación explícita por empresa/ruta/sentido.

## 3. Tecnologías recomendadas

| Capa | Tecnología |
|---|---|
| Backend | Java 21 LTS, Spring Boot 4.x, Maven Wrapper |
| Persistencia | Spring Data JPA, PostgreSQL, Flyway |
| Seguridad | Spring Security, BCrypt, JWT de corta duración o sesión segura |
| Frontend | Angular 20, TypeScript, Angular PWA |
| Offline | IndexedDB y cola de operaciones |
| Pruebas | JUnit, Mockito, Testcontainers, pruebas de frontend |
| Infraestructura | Docker Compose, Git/GitHub |
| Más adelante | PostGIS, MapLibre, OpenStreetMap, SSE/WebSocket |

Versiones propuestas, no obligatorias; fijar versiones concretas compatibles al generar los proyectos. Comenzar con un **monolito modular**, no microservicios. PostgreSQL permite incorporar PostGIS cuando se necesiten geometrías.

El registro de pasos usa Spring JDBC para declarar las consultas de secuencia y los bloqueos dentro de la transacción. Spring Security autentica con BCrypt y sesión.
La primera interfaz se sirve desde el mismo Spring Boot con HTML, CSS y JavaScript. El navegador usa la API y la sesión del mismo origen. Esta versión requiere conexión para operar.

```mermaid
flowchart LR
    P[Planillero - Angular PWA] --> API[Spring Boot REST API]
    A[Administrador - Angular] --> API
    P <--> IDB[(IndexedDB)]
    API --> DB[(PostgreSQL)]
```

## 4. Estructura del repositorio

El árbol muestra la estructura prevista para el MVP. El backend se encuentra en `backend/` y los documentos de diseño están en la raíz.

```text
BusTrack/
├── README.md
├── .gitignore
├── .env.example
├── compose.yaml
├── backend/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/bustrack/
│       │   ├── auth/
│       │   ├── empresa/
│       │   ├── vehiculo/
│       │   ├── ruta/
│       │   ├── control/
│       │   ├── planilla/
│       │   ├── viaje/
│       │   ├── paso/
│       │   └── shared/
│       ├── main/resources/db/migration/
│       └── test/
├── frontend/
│   └── src/app/
│       ├── core/
│       ├── shared/
│       └── features/
│           ├── auth/
│           ├── admin/
│           └── planillero/
└── docs/
    ├── requisitos.md
    ├── reglas-negocio.md
    ├── modelo-datos.md
    ├── api.md
    ├── backlog.md
    └── prototipos/
```

Dentro de cada módulo backend usar `controller`, `service`, `repository`, `entity`, `dto` según necesidad. Los controladores reciben DTO y delegan; los servicios implementan reglas y transacciones; los repositorios consultan la base de datos. No devolver entidades JPA directamente.

## 5. Arranque y prueba de la versión web

Requiere JDK 21 o posterior y PostgreSQL 16. Comprueba que `JAVA_HOME` apunte al JDK correspondiente. El Maven Wrapper descarga Maven y sus dependencias en el primer uso.

1. Copia `.env.example` a `.env` y define `DB_PASSWORD`. Con Docker activo, ejecuta `docker compose up -d` desde la raíz. Si el puerto 5432 está ocupado, usa otro `DB_PORT` en `.env` y ajusta `DB_URL` en la terminal del backend.

   Si ya tienes PostgreSQL 16, también puedes usar una base vacía y definir `DB_URL`, `DB_USER` y `DB_PASSWORD` en la terminal.

2. Desde la raíz, inicia el perfil de demostración. Usa la misma contraseña de PostgreSQL que en `.env` y elige una contraseña de demostración de al menos 12 caracteres y hasta 72 bytes.

```powershell
$env:DB_PASSWORD = 'contraseña definida en .env'
$env:BUSTRACK_DEMO_PASSWORD = Read-Host 'Contraseña del planillero demo'
$env:BUSTRACK_DEMO_ADMIN_PASSWORD = Read-Host 'Contraseña del administrador demo'
$env:SPRING_PROFILES_ACTIVE = 'demo'
$env:SESSION_COOKIE_SECURE = 'false' # HTTP local
Set-Location backend
.\mvnw.cmd spring-boot:run
```

En Linux o macOS, usa `export` para las variables y ejecuta `sh ./mvnw spring-boot:run` desde `backend/`. En despliegues HTTPS, deja la cookie segura habilitada.

Flyway crea las tablas al arrancar. El perfil `demo` carga al usuario `planillero.demo`, un reloj, una ruta con ida y vuelta y los vehículos ficticios `001` y `002`. La contraseña configurada se usa al crear la cuenta por primera vez. El backend escucha en `http://localhost:8080`.

3. Abre [BusTrack local](http://localhost:8080/). Ingresa como `planillero.demo`, elige **Reloj DEMO** y el sentido **Ida**, y abre una planilla.
4. Busca el interno `001` y registra su paso. En una base recién creada debe aparecer **Sin referencia**. Busca `002` y regístralo en el mismo sentido. Si los registras seguidos, verás **Muy junto** frente al objetivo de **4 min**.
5. Cambia a **Vuelta** para ver su objetivo de **8 min** y un historial independiente. Abre **Resumen del turno**, comprueba los dos pasos y confirma **Cerrar planilla**. Puedes volver a consultar el resumen o abrir otro turno.

Si el navegador pierde la respuesta del registro, **Reintentar** usa los mismos identificadores y evita duplicados. El intento queda en la pestaña incluso si se recarga. Mientras el registro esté por confirmar, la pantalla impide cerrar la planilla. El [contrato de API](api.md) documenta los endpoints disponibles.

### Agregar un vehículo al catálogo

Si defines `BUSTRACK_DEMO_ADMIN_PASSWORD`, el perfil `demo` crea la cuenta `admin.demo` en la empresa ficticia. La contraseña debe tener al menos 12 caracteres y ocupar como máximo 72 bytes. Se aplica al crear la cuenta por primera vez.

Ingresa como `admin.demo` y pulsa **Agregar vehículo**. Escribe la placa y el interno, y pulsa **Guardar vehículo**. La unidad aparecerá en la búsqueda de la planilla al volver a entrar como planillero. Para desactivarla o reactivarla, abre **Editar** y cambia **Estado**. Los pasos previos conservan su vínculo con el vehículo.

### Configurar rutas, relojes y asignaciones

Entra como `admin.demo` y abre **Rutas y relojes**. Crea una ruta y un punto de control. Selecciona la ruta, agrega un sentido y vincula el punto indicando su orden y tipo. Puedes usar el mismo punto en ida y vuelta con órdenes y distancias propios.

En **Objetivos del sentido**, agrega un intervalo general o selecciona un punto vinculado para darle prioridad en su franja. En **Asignaciones**, selecciona el punto del sentido y el planillero con su vigencia. Al volver a ingresar como planillero, la planilla muestra los servicios asignados que están activos.

### Pruebas

Ejecuta `.\mvnw.cmd verify` en Windows o `sh ./mvnw verify` en Linux/macOS desde `backend/`. Para incluir las pruebas de integración, configura `BUSTRACK_TEST_DB_URL`, `BUSTRACK_TEST_DB_USER` y `BUSTRACK_TEST_DB_PASSWORD` con una base de pruebas vacía por ejecución. Flyway aplica las migraciones al arrancar Spring Boot. Las pruebas usan el perfil `demo` y escriben datos en esa base. Si `BUSTRACK_TEST_DB_URL` no está definida, Maven ejecuta solo las pruebas unitarias.

El [workflow de GitHub Actions](.github/workflows/backend.yml) dispone una base PostgreSQL 16 nueva para cada ejecución y usa Java 21 para compilar, ejecutar las pruebas y empaquetar el backend en cada pull request y cada push a `main`.

## 6. Modelo de datos inicial

| Entidad | Campos clave |
|---|---|
| Empresa | id, nombre, nit |
| Usuario | id, empresaId, username, passwordHash, rol, activo |
| Vehiculo | id, empresaId, placa, numeroInterno, tipo, activo |
| Ruta | id, empresaId, codigo, nombre, longitudTotalKm, activo |
| RutaSentido | id, rutaId, sentido, longitudKm (opcional) |
| PuntoControl | id, nombre, ubicación opcional |
| RutaPuntoControl | id, rutaSentidoId, puntoControlId, orden, distanciaOrigenKm, tipo |
| ConfigIntervalo | id, rutaSentidoId, rutaPuntoControlId opcional, inicio, fin, intervaloMin, velocidadKmH, vigencia |
| AsignacionPlanillero | usuarioId, rutaPuntoControlId |
| Planilla | id, usuarioId, puntoControlId, apertura, cierre, estado |
| Viaje | id, vehiculoId, rutaSentidoId, salida, estado |
| Paso | id UUID, planillaId, viajeId opcional, vehiculoId, rutaPuntoControlId, horaEvento, horaRecepcion, origen, estado |
| AuditoriaPaso | id, pasoId, usuarioId, motivo, datosAntes, datosDespues, fecha |
| Novedad | id, viajeId, tipo, nota, hora (opcional en MVP) |

La separación `PuntoControl` / `RutaPuntoControl` permite que un reloj atienda varias rutas y sentidos, con distancias distintas. Permitir pasos sin viaje identificado para el piloto, marcándolos pendientes de asociación: no inventar una salida para calcular ETA. La asignación de conductor queda pendiente de validar.

```mermaid
erDiagram
    EMPRESA ||--o{ VEHICULO : posee
    EMPRESA ||--o{ USUARIO : administra
    EMPRESA ||--o{ RUTA : opera
    RUTA ||--o{ RUTA_SENTIDO : contiene
    RUTA_SENTIDO ||--o{ RUTA_PUNTO_CONTROL : recorre
    PUNTO_CONTROL ||--o{ RUTA_PUNTO_CONTROL : integra
    RUTA_SENTIDO ||--o{ CONFIG_INTERVALO : configura
    RUTA_PUNTO_CONTROL o|--o{ CONFIG_INTERVALO : particulariza
    USUARIO ||--o{ PLANILLA : abre
    PUNTO_CONTROL ||--o{ PLANILLA : corresponde
    VEHICULO ||--o{ VIAJE : realiza
    RUTA_SENTIDO ||--o{ VIAJE : corresponde
    VIAJE o|--o{ PASO : vincula
    VEHICULO ||--o{ PASO : registra
    PLANILLA ||--o{ PASO : agrupa
    RUTA_PUNTO_CONTROL ||--o{ PASO : ubica
    PASO ||--o{ AUDITORIA_PASO : conserva
```

Restricciones: placa única normalizada, interno único por empresa, código de ruta único por empresa, orden de puntos por sentido, valores positivos de intervalos y velocidades, franjas no superpuestas para la misma configuración y registros referencialmente consistentes. No borrar datos históricos físicamente. Indexar pasos por ruta-punto, estado y hora de evento; usar UUID para deduplicar reintentos.

## 7. Reglas de negocio (núcleo del sistema)

### RN01 — Intervalo real

`intervalo = horaPasoActual - horaPasoAnterior`, en minutos (usar segundos para evitar errores de redondeo). El anterior es el último paso válido del mismo servicio (empresa, ruta, sentido y punto), incluso si pertenece a una planilla anterior. No comparar rutas ni sentidos distintos.

### RN02 — Semáforo

| Condición | Estado |
|---|---|
| No hay paso anterior o configuración válida | SIN_REFERENCIA |
| h < 0.5 × H | MUY_JUNTO |
| 0.5 × H ≤ h ≤ 1.5 × H | BIEN |
| h > 1.5 × H | HUECO |

`H` es el intervalo objetivo y `h` el real. Umbrales parametrizables, no oficiales. Ejemplo: H = 4 min; 1 min es MUY_JUNTO, 4 min BIEN y 8 min HUECO. Exactamente 2 y 6 min son BIEN. Usar etiquetas además del color. No usar «atrasada» o «a tiempo» como equivalentes de estos estados.

### RN03 — Intervalo objetivo

Resolver por ruta, sentido, vigencia y franja correspondiente a la hora del evento; priorizar configuración específica del punto si existe. Si no hay configuración, mostrar SIN_REFERENCIA. El intervalo medio histórico no sustituye al objetivo direccional.

### RN04 — Tiempos esperados

`ETA = horaSalida + (distanciaDesdeOrigenKm / velocidadKmH) × 60 minutos`.

`proximaSalidaSugerida = ultimaSalida + H`.

La ETA es una estimación, no un horario obligatorio. Solo calcular si existen salida, distancia y velocidad válidas. La lista de esperadas del prototipo debe mostrar «sin estimación» en ausencia de esos datos. Registrar una salida en despacho como viaje y, si corresponde, como paso inicial, sin duplicar eventos.

### RN05 — Correcciones y anulaciones

Permitir corregir interno/placa, hora, ruta/sentido o marcar duplicado, con motivo obligatorio. Verificar permisos y coherencia con el viaje; si cambia la ruta, resolver la asociación o dejarla pendiente. Conservar valores anteriores y usuario responsable. Recalcular el paso modificado y su sucesor en las secuencias de origen y destino cuando aplique. Anular de forma lógica.

### RN06 — Hora y sincronización

Guardar instantes en UTC (`Instant` / `timestamptz`), presentar en `America/Bogota`. En línea usar hora del servidor para registro inmediato; si se edita manualmente, conservar la hora declarada y el motivo. Offline registrar hora del dispositivo, origen y desfase conocido; el servidor no debe reemplazar la hora histórica por la de recepción. Marcar horas sospechosas para revisión.

### RN07 — Cierre de planilla

Estados propuestos: ABIERTA, CERRADA. Impedir nuevos registros ordinarios tras cierre. No confirmar cierre definitivo con operaciones pendientes; sincronizar primero. Correcciones posteriores requieren un procedimiento autorizado y auditado. El resumen agrupa por ruta y sentido: pasos válidos, intervalo promedio (excluye SIN_REFERENCIA), muy juntos y huecos. El indicador de pendientes debe ser visible.

### RN08 — Cálculos de planeación (no necesarios para registrar un paso)

- Tiempo de recorrido total: `T = L / V × 60`.
- Ciclo: `C = T × (1 + holgura)` (10 % inicial, editable).
- Intervalo medio armónico: `H = 2 / (1/i_ida + 1/i_vuelta)`.
- Flota estimada: `N = C / H`; si se necesita una cantidad entera mínima bajo este modelo, usar techo.

Son aproximaciones históricas; no imponerlas como programación real. Dividir T/2 supone simetría, no verificada. El informe contiene una diferencia de 1 vehículo entre totales de flota (1.156/1.157), pendiente de conciliación.

## 8. Pantallas del planillero

| Pantalla | Comportamiento |
|---|---|
| Planilla del punto | Punto, ruta, selector ida/vuelta, intervalo objetivo, tiempo desde último paso, esperadas, últimos pasos, estado offline y botón Registrar paso. |
| Registrar paso | Seleccionar interno o placa, teclado grande, hora automática editable, vista previa del intervalo frente al anterior, confirmar. |
| Corregir registro | Mostrar datos actuales, elegir tipo de error, corregir con motivo o anular, recalcular. |
| Planilla del día / turno | Total de pasos, muy juntos, huecos, resumen por ruta/sentido, pendientes y cierre. |

Priorizar diseño móvil, contraste alto, botones grandes, uso con una mano y pocos toques. La vista previa es orientativa: el resultado definitivo se recalcula en el backend. El mockup muestra datos ilustrativos, no registros reales.

## 9. Contrato REST propuesto

Prefijo `/api/v1`. Usar paginación para listados y DTO de errores consistente (Problem Details).

| Método | Endpoint | Propósito |
|---|---|---|
| POST | /auth/login | Autenticar |
| GET/POST | /empresas | Consultar/crear según permisos globales definidos |
| GET/POST | /vehiculos | Listar/crear |
| GET/POST | /rutas | Listar/crear |
| GET/POST | /puntos-control | Listar/crear |
| GET/POST | /config-intervalos | Consultar/configurar |
| POST | /planillas | Abrir turno |
| GET | /planillas/{id} | Consultar planilla |
| POST | /viajes | Registrar salida |
| POST | /pasos | Registrar paso |
| GET | /pasos?planillaId=... | Listar pasos |
| PATCH | /pasos/{id} | Corregir con motivo |
| POST | /pasos/{id}/anulaciones | Anular con motivo |
| GET | /planillas/{id}/resumen | Consultar resumen |
| POST | /planillas/{id}/cierre | Cerrar turno |
| POST | /sincronizacion/operaciones | Sincronizar cola offline |

Completar endpoints de detalle/edición/desactivación de catálogos según necesidad. Aprovisionar la primera empresa y administrador mediante mecanismo seguro; no exponer creación global a administradores de empresa.

Ejemplo `POST /api/v1/pasos` (IDs y horas ilustrativos):

```json
{
  "id": "97a1a8cf-f40c-4d84-8a23-46f326a1a001",
  "planillaId": 15,
  "rutaPuntoControlId": 8,
  "vehiculoId": 214,
  "origen": "MANUAL"
}
```

Respuesta inicial `201 Created` (ejemplo para objetivo configurado de 4 minutos):

```json
{
  "id": "97a1a8cf-f40c-4d84-8a23-46f326a1a001",
  "horaEvento": "2026-12-03T12:42:00Z",
  "intervaloRealSegundos": 240,
  "intervaloObjetivoSegundos": 240,
  "estadoIntervalo": "BIEN"
}
```

En offline se añade horaEvento declarada y metadatos del dispositivo. El mismo UUID con contenido idéntico devuelve el resultado existente; contenido incompatible devuelve 409. Usar 400 para datos inválidos, 401 sin autenticación, 403 sin permiso, 404 recurso inexistente y 409 para conflictos de estado. Las actualizaciones pueden devolver 200 con cuerpo o 204 sin cuerpo.

## 10. Estrategia offline y concurrencia

1. Descargar catálogos y configuración autorizados antes del turno.
2. Persistir evento y cola en IndexedDB de forma atómica con UUID de operación.
3. Mostrar estado PENDIENTE y semáforo provisional.
4. Reintentar en orden al recuperar conexión, con backoff; incluir dependencias entre operaciones. En el piloto inicial, abrir planilla y descargar catálogos online; la apertura y el despacho offline se reservan para una ampliación si se valida su necesidad.
5. El servidor verifica permisos, idempotencia y restricciones; devuelve resultado por operación.
6. Recalcular intervalos por hora del evento, no por orden de recepción. Serializar cambios sobre la misma secuencia mediante bloqueo transaccional o mecanismo equivalente y definir desempate estable para horas iguales.
7. Marcar conflictos para revisión, nunca descartar silenciosamente registros. La planilla no se considera cerrada hasta confirmación del servidor.

No depender únicamente de Background Sync: también sincronizar al abrir la aplicación y al recuperar conectividad. No guardar contraseñas ni secretos en IndexedDB; minimizar datos locales y definir política de acceso offline, caducidad y borrado al cerrar sesión. El servidor conserva autoridad sobre permisos y resultados definitivos.

## 11. Pruebas mínimas de aceptación

| Caso | Resultado esperado |
|---|---|
| H=4, h=1 min | MUY_JUNTO |
| H=4, h=2 o 6 min | BIEN |
| H=4, h=8 min | HUECO |
| Primer paso / objetivo ausente | SIN_REFERENCIA |
| Pasos de ida y vuelta en un reloj | Se calculan por separado |
| Anular paso intermedio | Recalcula intervalo del siguiente |
| Insertar paso offline anterior al último | Recalcula secuencia afectada |
| Reenviar UUID idéntico | No crea duplicado |
| Cambiar UUID existente con contenido distinto | Conflicto 409 |
| Usuario de otra empresa sin asignación | Acceso denegado |
| Cerrar con pendientes | No confirma cierre |
| ETA sin distancia o salida | Sin estimación |

Ejecutar tests backend con `./mvnw test` (Windows: `.\mvnw.cmd test`) y frontend con `npm test`, según runner configurado. Añadir integración con PostgreSQL real mediante Testcontainers. Probar dos dispositivos y pérdida de conexión en piloto.

## 12. Hoja de ruta — orden recomendado

### Sprint 0 — Base y validación

- [ ] Crear repositorio, README, tablero y entorno local.
- [ ] Guardar informe y prototipos en documentación (si hay permiso).
- [ ] Validar flujo con planilleros; conseguir una planilla real con permiso.
- [ ] Definir roles, alcance multiempresa, puntos y configuración de una ruta piloto.
- [x] Crear DER y primera migración Flyway.

### Sprint 1 — Catálogos y seguridad

- [ ] Login y autorización por empresa/punto.
- [ ] CRUD de empresa (aprovisionamiento), vehículos, rutas, sentidos y puntos.
- [ ] Configuración de intervalos y asignaciones.
- [ ] Tests de permisos y validación.

### Sprint 2 — Núcleo operativo (primer flujo completo)

- [ ] Abrir planilla, registrar salida y paso.
- [x] Servicio de cálculo de intervalos con pruebas unitarias.
- [x] Pantallas Planilla del punto y Registrar paso.
- [x] Validar el flujo en línea con datos ficticios.

### Sprint 3 — Correcciones y cierre

- [ ] Auditoría, corrección, anulación y recálculo.
- [x] Resumen y cierre de planilla.
- [ ] Tests de concurrencia y orden de eventos.

### Sprint 4 — Offline y piloto

- [ ] IndexedDB, cola idempotente y sincronización.
- [ ] Probar en móvil, sin señal y con dos dispositivos.
- [ ] Validar reglas con una empresa y una ruta real.

### Posterior al MVP

- [ ] GPS, trazas, velocidad por tramo, mapas y ETA avanzada.
- [ ] Reportes para empresa/AMC y exportación GTFS.

Los sprints son bloques de trabajo propuestos, no estimaciones de tiempo. Cada bloque debe entregar funcionalidad probada.

## 13. Flujo Git

Al cerrar cada tarea, actualiza el [estado para continuar y el registro de entregas](backlog.md#estado-para-continuar) con el avance, la verificación y lo que queda pendiente.

Ramas `main` (estable), `develop` (integración) y `feature/...` (tareas). Pull request con revisión y tests antes de fusionar. No subir `.env`, credenciales, `node_modules`, `target` ni datos personales de pruebas.

```bash
git add .
git commit -m "docs: define BusTrack MVP and development roadmap"
git branch -M main
git switch -c develop
git switch -c feature/project-bootstrap
```

Ejemplos de commits: `feat: register vehicle passage`, `test: cover headway thresholds`, `fix: recalculate intervals after correction`.

## 14. Pendientes y fuentes

- El informe técnico identifica 114 rutas autorizadas y 93 con datos históricos. No asumir vigencia en producción.
- Confirmar procedimiento real de despacho, roles, relojes, planilla, cierre y correcciones; consultar resoluciones vigentes y trazas del AMC.
- Verificar intervalos por sentido y franja; los valores 60 min pueden ser límites de medición. No cargar como reglas oficiales sin revisión.
- El CSV citado en el informe no se recibió. Usar datos de prueba separados y claramente identificados; no inventar rutas reales ni distancias.
- Validar tratamiento de datos personales, permisos, retención y requisitos legales antes del piloto real.
- Definir reglas de detección de duplicados operativos (distintas operaciones sobre un mismo vehículo), turnos que cruzan medianoche y autorización de correcciones tras cierre.

**Fuentes de requisitos:** `BusTrack_Informe_Tecnico.pdf`, 2 de diciembre de 2026, secciones 3, 5–8 y anexo A; cuatro imágenes de prototipos y notas aportadas por el equipo. Las etiquetas BIEN/MUY_JUNTO/HUECO de las notas actualizadas prevalecen sobre las etiquetas de puntualidad del borrador anterior. Las tecnologías, endpoints, esquema extendido, permisos y política de sincronización de este README son propuestas de diseño para validar, no información oficial.

## 15. Primer objetivo de programación

Conseguir que un planillero abra una planilla para un punto, registre el paso de dos vehículos de la misma ruta y sentido y reciba del backend el intervalo real y el semáforo correcto. No comenzar por mapas ni GPS. Implementar el caso de uso con pruebas antes de ampliar el sistema.

## 16. Documentación complementaria

- [Requisitos](requisitos.md)
- [Reglas de negocio](reglas-negocio.md)
- [Modelo de datos](modelo-datos.md)
- [Contrato API](api.md)
- [Backlog](backlog.md)

Los documentos detallados refinan las decisiones iniciales del README; en caso de discrepancia, revisar la regla específica antes de implementar. La apertura online previa al turno es una simplificación propuesta para el piloto, no un requisito confirmado.
