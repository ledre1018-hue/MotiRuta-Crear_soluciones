# BusTrack — Backlog y plan de desarrollo

Versión 0.1 · Los sprints son bloques de entrega. P0 imprescindible, P1 importante, P2 posterior.

## Estado para continuar

Última actualización: 2026-12-11.

La versión de demostración sirve una interfaz web desde Spring Boot y usa PostgreSQL 16. El administrador gestiona vehículos, rutas, relojes, objetivos y asignaciones. El planillero registra pasos durante un turno en línea. La interfaz actual usa HTML, CSS y JavaScript.

| Trabajo | Estado | Disponible y pendiente |
|---|---|---|
| T01–T05 · Fundamentos | Implementado | PR #2 fusionado a `main`; Flyway aplica nueve migraciones al arrancar sobre PostgreSQL 16 vacío y el workflow de CI (Java 21 + PostgreSQL 16) pasó en la rama feature y en el merge. Queda la validación del proceso con planilleros. |
| HU01 · Acceso y permisos | Implementado | Inicio y cierre de sesión, BCrypt, CSRF y acceso según empresa, rol y asignación. El operador técnico puede crear cuentas, restablecer contraseñas y desactivar cuentas desde la terminal. Los cambios revocan el acceso de sesiones abiertas y se protege al último administrador activo. |
| HU02 · Catálogos | Implementado | Alta, consulta, edición, desactivación y reactivación de vehículos, rutas, sentidos, puntos de control y vínculos. Los puntos compartidos se consultan y vinculan dentro del alcance de la empresa. |
| HU03 · Objetivos y asignaciones | Implementado | El administrador configura franjas y vigencias por sentido o punto y asigna planilleros activos a los vínculos. Se validan solapamientos y versiones. La planilla usa la asignación vigente y la prioridad de punto sobre sentido. |
| HU04–HU05 · Planilla y pasos | Flujo en línea implementado | Apertura de turno, búsqueda por placa o interno, registro manual con hora del servidor, historial, cálculo de intervalos y reintentos sin duplicar. Se incorporó el logo y se ajustaron la planilla y el historial para pantallas estrechas. Queda probar la experiencia visual y táctil en móvil. |
| HU06 · Despacho y llegadas | Implementado en línea | Salidas desde una planilla de despacho asignada, llegadas estimadas en relojes posteriores y asociación opcional del paso a un viaje. Quedan la revisión visual y la validación en campo. |
| HU07 · Corrección y anulación | Implementado en línea | El planillero corrige vehículo, hora o servicio del mismo reloj, y anula con motivo y versión. Se recalculan los sucesores y el administrador de la empresa consulta la auditoría. Queda la revisión visual en navegador. |
| HU08 · Resumen y cierre | Flujo en línea implementado | Resumen por ruta y sentido, confirmación del cierre y bloqueo de nuevos pasos en un turno cerrado. La interfaz bloquea el cierre si queda un registro por confirmar en esa pestaña. Falta probar el cierre desde varios dispositivos. |
| HU09 · Operación sin conexión | Implementado, pendiente de validar en dispositivo | PWA, catálogo local y cola en IndexedDB para registrar, corregir o anular pasos. La sincronización reintenta con el mismo UUID, conserva conflictos y bloquea el cierre con operaciones locales por resolver. |
| HU10 · Piloto | Preparación iniciada | Se verificó la restauración ficticia y se preparó la instalación de la PWA con iconos de 192 y 512 px y un aviso de reapertura sin conexión. Quedan el ensayo en un teléfono real y la coordinación con la empresa. |

### Verificación y punto de partida

- La última ejecución local de Maven `verify` compiló para Java 21 usando JDK 23, aplicó V1–V9 con Flyway sobre PostgreSQL 16 vacío, completó 19 pruebas sin omisiones y empaquetó el backend. Las pruebas incluyen revocación de sesiones, descarga pública del manifiesto y sus iconos, sincronización tardía, reintentos, conflictos, despacho, auditoría, permisos, versiones y cierre de turno. [Pruebas de integración](backend/src/test/java/com/bustrack/FlujoPlanilleroTest.java) · [Pruebas de cálculo](backend/src/test/java/com/bustrack/paso/CalculadorIntervaloTest.java)
- Se verificó el cliente JavaScript contra la API real en un DOM de prueba. El administrador creó vehículos y configuró una ruta, un sentido, un punto, un objetivo y una asignación. La planilla mostró el objetivo del nuevo servicio asignado. Queda pendiente una revisión visual en navegador. [Inicio de la demo y reproducción de pruebas](README.md#5-arranque-y-prueba-de-la-versión-web)
- La demo quedó detenida y se verificó que el puerto 8080 estaba libre. El flujo se puede reproducir con `admin.demo` y `planillero.demo` siguiendo el README. [Contrato de la API implementada](api.md#implementación-inicial)

### Siguiente trabajo sugerido

1. Validar la PWA en navegador y dispositivo real, incluido reinicio en modo avión, y preparar el piloto (HU10).
2. Revisar el PR de entrega (T01) y consultar su ejecución de GitHub Actions (T05) en la pestaña de comprobaciones.

### Registro al cerrar una tarea

En la misma entrega, actualiza la fila del trabajo afectado y añade una entrada bajo **Entregas recientes**. Incluye la fecha, la tarea, qué quedó funcionando, cómo lo verificaste, qué quedó pendiente y dónde retomar. Indica las comprobaciones que no pudiste ejecutar y enlaza el PR o los archivos útiles cuando existan.

### Entregas recientes

- **2026-12-11 · Gestión de cuentas (HU01).** Se completaron la desactivación y el restablecimiento por NIT y usuario. Maven verificó que la API rechaza sesiones anteriores a un cambio de contraseña o a una desactivación. La validación de la PWA en un teléfono real y el piloto siguen pendientes. [Operación de cuentas](README.md#desactivar-cuentas-y-restablecer-contraseñas)
- **2026-12-09 · Alta de cuentas para el piloto (HU01).** El operador técnico puede aprovisionar cuentas fuera del perfil `demo` mediante el comando `aprovisionar`. El comando usa BCrypt y alta transaccional. Se probó en PostgreSQL el primer administrador, el planillero, el rechazo de duplicados y el acceso por rol. La gestión posterior de cuentas queda pendiente. [Instrucciones de alta](README.md#crear-cuentas-para-un-entorno-sin-demo)
- **2026-12-09 · Preparación de la PWA (HU10).** Se añadieron los iconos de instalación y se distingue entre catálogo guardado y planilla lista para reabrir sin señal. La confirmación requiere una copia vigente del turno y un service worker que controle la página. Pasaron 18 pruebas. Chrome volvió a cerrarse por permisos en este entorno. Queda el ensayo en un teléfono real. [Ensayo previo al piloto](README.md#ensayo-previo-al-piloto-hu10)
- **2026-12-09 · Preparación del piloto (HU10).** Se restauró un respaldo ficticio en PostgreSQL 16. El backend arrancó y Flyway validó las nueve migraciones. Coincidieron el historial y el resumen por API, y los registros de pasos, auditoría y operaciones de sincronización en la base. Quedan las pruebas de dispositivo y el piloto autorizado. [Ensayo previo al piloto](README.md#ensayo-previo-al-piloto-hu10)
- **2026-12-09 · Operación sin conexión (HU09).** Se añadió la PWA, el catálogo local y la cola de operaciones en IndexedDB. El servidor conserva la hora del paso offline y recalcula los intervalos afectados. Pasaron 17 pruebas con PostgreSQL 16. La interfaz, con DOM e IndexedDB simulados y API real, recuperó la cola al reiniciar, pidió una nueva sesión tras expirar, sincronizó y mostró el conflicto causado por el cierre del turno. Chrome falló al iniciar en este entorno por permisos. Quedan la comprobación de instalación y persistencia en un navegador real y el piloto. [Guía de uso](README.md#trabajar-sin-conexión) · [API](api.md#4-sincronización-offline)
- **2026-12-09 · Despacho y llegadas estimadas (HU06).** El planillero registra salidas y selecciona viajes esperados en un reloj posterior. Se comprobó la ETA de 24 minutos para 6 km a 15 km/h, la ausencia de ETA sin distancia o velocidad, el reintento con el mismo UUID y el paso con o sin viaje. Maven `verify` completó 16 pruebas con PostgreSQL 16. El cliente se verificó en un DOM de prueba contra la API real. Quedan la revisión visual y la validación en campo. [Flujo de uso](README.md#registrar-salidas-y-consultar-llegadas-estimadas) · [API](api.md#34-despacho-y-esperadas)
- **2026-12-09 · Corrección y anulación auditadas (HU07).** Desde el historial se puede corregir o anular un paso de una planilla abierta. La API valida motivo, versión y asignaciones, recalcula origen y destino y registra el antes y el después. Pasaron las 15 pruebas con PostgreSQL 16. Se probó el cliente contra la API real con un DOM de prueba, incluida una respuesta perdida y el reintento sin duplicar la auditoría. Chrome no inició en el entorno de ejecución, por lo que queda pendiente revisar la presentación en navegador. [Flujo de uso](README.md#corregir-o-anular-un-paso) · [API](api.md#32-corrección-y-anulación)
- **2026-12-09 · Flyway y CI (T04–T05).** Se verificó el arranque con una base PostgreSQL 16.10 vacía y se añadió una prueba que consulta el historial de Flyway. Maven `verify` completó 15 pruebas y generó el JAR. El workflow prepara una base PostgreSQL 16 para cada ejecución en GitHub Actions y usa JDK 21. Se validó su YAML localmente. Queda pendiente la primera ejecución en GitHub. [Workflow del backend](.github/workflows/backend.yml)
- **2026-12-03 · Red operativa (HU02–HU03).** Se habilitó **Rutas y relojes** en el panel de administración. La prueba HTTP con PostgreSQL cubrió la creación de ambos sentidos, un punto común, los conflictos de versión y de vigencia, el objetivo específico y el cierre de una planilla tras vencer la asignación. Quedan por verificar Flyway y la presentación en navegador. [API de administración](api.md#administración-de-rutas-y-relojes)
- **2026-12-03 · Ajuste visual de la demo (HU04–HU05, HU08).** Se incorporó el logo al acceso, la navegación y el icono de pestaña. Se actualizó la paleta, se adelantó el formulario de registro en la planilla y se distinguieron por color los totales del resumen. Pasaron 13 pruebas con PostgreSQL y se comprobó el flujo del cliente JavaScript con la API real. El logo respondió HTTP 200 antes de iniciar sesión. Queda pendiente revisar el diseño en navegador porque la sesión de depuración se cerró durante la prueba.
- **2026-12-03 · Publicación de la demo (T01).** La rama `feature/bustrack-publicacion` incorpora el código, las pruebas, las migraciones y la documentación. El README de `main` se conserva como [diseño inicial](README-diseno.md). La verificación funcional de referencia es la ejecución de 13 pruebas registrada arriba. Quedan pendientes la revisión del PR, Flyway en una base vacía y la integración continua.
- **2026-12-03 · Preparación para GitHub (T01).** Se revisó el conjunto local de código, configuración de ejemplo, migraciones, pruebas y documentación para compartirlo. Quedan pendientes la lectura de las ramas del repositorio remoto y la publicación una vez disponible el acceso a GitHub.
- **2026-12-03 · Documentación de continuidad.** Se consolidó el estado de la demo, la última verificación y las dependencias para retomar HU02, HU03 y HU07. Se estableció el registro que acompaña cada entrega.

## Sprint 0 — Fundamentos
| ID | Tarea | Dependencia | Terminado cuando |
|---|---|---|---|
| T01 | Crear repo, main/develop, .gitignore, docs | — | PR inicial revisado |
| T02 | Inicializar Java 21/Spring Boot, Angular 20 PWA, PostgreSQL Compose | T01 | backend/frontend arrancan localmente |
| T03 | Validar proceso real con planilleros y empresa | — | acta, dudas y acuerdos con permiso |
| T04 | Revisar DER, definir migraciones, semilla DEMO | T02 | migraciones reproducibles y test de BD |
| T05 | Configurar CI y pruebas | T02 | build/tests automáticos en PR |

## Sprint 1 — Catálogos y permisos
### HU01 (P0) — Acceso seguro (RF01–02)
Como usuario quiero iniciar sesión para acceder solo a lo autorizado. Tareas: usuario/empresa, BCrypt, seguridad, login DTO, guards Angular, pruebas de permisos cruzados. Aceptación: usuario inactivo o contraseña incorrecta no entra; P no modifica catálogos; A no accede a otra empresa.

### HU02 (P0) — Catálogos (RF03–05)
Como administrador quiero registrar vehículos, rutas, sentidos y relojes. Tareas: migraciones, repositorios, servicios, DTO, CRUD y pantallas. Aceptación: placa duplicada rechazada, interno único por empresa, mismo reloj en distintos sentidos, desactivación conserva pasos.

### HU03 (P0) — Configuración y asignaciones (RF06–07)
Como administrador quiero configurar objetivos y asignar servicios. Tareas: configuración por vigencia/franja, precedencia punto/sentido, asignaciones y validaciones. Aceptación: no solapamientos en mismo alcance, objetivos distintos ida/vuelta, permisos por vínculo. Dependencia HU01–02.

## Sprint 2 — Núcleo operativo
### HU04 (P0) — Apertura de planilla (RF08)
Como planillero quiero abrir una planilla de mi reloj. Aceptación: solo reloj autorizado, no dos planillas abiertas del mismo usuario/reloj; acceso a planilla actual. Dependencia HU03.

### HU05 (P0) — Registro de paso (RF10–12)
Como planillero quiero registrar una buseta con pocos toques y ver intervalo. Tareas: servicio puro de clasificación, tests CP01–06, endpoint, idempotencia, bloqueo transaccional, búsqueda interno/placa, pantalla principal y teclado. Aceptación: primer paso SIN_REFERENCIA, H=240/h=60 MUY_JUNTO, h=240 BIEN, h=480 HUECO, sentidos separados, UUID duplicado no crea otra fila. Dependencia HU04.

### HU06 (P1) — Despacho y esperadas (RF09,RF13)
Como planillero quiero conocer las próximas busetas estimadas. Tareas: viaje, registro salida, ETA y lista de esperadas. Aceptación: ETA solo con salida/distancia/velocidad; paso sin viaje permitido; no etiquetar atraso por ETA. Dependencia HU02–05.

## Sprint 3 — Corrección y cierre
### HU07 (P0) — Corrección/anulación (RF14–15,RF20)
Como planillero quiero corregir errores conservando evidencia. Tareas: versión, auditoría, recálculo de origen/destino, pantalla de corrección. Aceptación: motivo obligatorio, versión obsoleta 409, no borrado, CP07–08 correctos. Dependencia HU05.

### HU08 (P0) — Resumen y cierre (RF16–17)
Como planillero quiero consultar estadísticas y cerrar el turno. Tareas: agregaciones por sentido, media, totales, UI, cierre transaccional. Aceptación: totales excluyen anulados, media excluye SIN_REFERENCIA, cierre bloqueado por pendientes locales, no admite nuevos pasos ordinarios. Dependencia HU07.

## Sprint 4 — Offline y piloto
### HU09 (P0) — Operación offline (RF18–19)
Como planillero quiero registrar pasos cuando no tenga señal. Tareas: cache de PWA, catálogo local, IndexedDB, cola UUID, sincronización al reconectar, conflictos y renovación de sesión. Diseñar idempotencia desde HU05, no dejarla para el final. Aceptación: reinicio no pierde pasos; reintentos no duplican; llegada tardía recalcula; conflictos visibles; sin credenciales almacenadas; cierre confirmado solo online. Apertura de planilla online inicialmente. Dependencia HU05,HU07,HU08.

### HU10 (P0) — Piloto controlado
Como equipo quiero validar BusTrack con una ruta y reloj reales autorizados. Tareas: pruebas de dispositivo, sol, dos clientes, modo avión, respaldo/restauración, permisos, formación y acta de resultados. Aceptación: criterios acordados con empresa, incidentes documentados y sin defectos críticos abiertos. Dependencia HU09 y validación T03.

## Posterior al MVP
| ID | Historia | Prioridad |
|---|---|---|
| HU11 | GPS y trazados con PostGIS/MapLibre | P2 |
| HU12 | Reportes avanzados, tiempos por tramo y exportación | P2 |
| HU13 | Consulta AMC con permisos explícitos | P2 |
| HU14 | GTFS y frecuencias | P2 |
| HU15 | Novedades, conductores y turnos ampliados tras validar | P2 |
| HU16 | Apertura y despacho offline con IDs de cliente y resolución de dependencias | P2 / revisar con empresa |

## Definition of Ready
Historia con actor, valor, criterios verificables, reglas vinculadas, dependencias y dudas identificadas. No asumir reglas reales no confirmadas.

## Definition of Done
- Código revisado y fusionado a develop mediante PR.
- Tests unitarios/integración relevantes pasan; build frontend/backend reproducible.
- DTO y permisos revisados; migraciones Flyway aplican en BD limpia.
- UI accesible y estados de carga/error/empty/offline según alcance.
- API y documentos actualizados, sin secretos ni datos reales de prueba.
- Demostración funcional y aceptación de criterios; incidencias registradas.
- Fila de trabajo y registro de entrega actualizados en este backlog.

## Tablero Kanban sugerido
Pendiente → Listo → En desarrollo → Revisión → Pruebas → Terminado. WIP propuesto: máximo dos tareas de desarrollo simultáneas por persona, ajustar al tamaño del equipo. Ramas feature/HU05-registro-paso; commits `feat: register vehicle passage`, `test: cover interval boundaries`. No asignar personas ni fechas hasta conocer equipo y disponibilidad.
