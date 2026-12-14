# BusTrack — Resultado QA

**Fecha:** 14 de diciembre de 2026
**Alcance:** pruebas del proyecto en `main`, auditoría de código, smoke manual contra la aplicación y revisión de la rama `origin/solucion-secundaria`.
**Veredicto general:** `main` es la única línea sana y mergeable (ya es la base). `solucion-secundaria` **no debe mergearse**.

---

## 1. Resumen ejecutivo

| Rama / versión | Estado QA | ¿A `main`? |
|---|---|---|
| `main` @ `e32c1cd` (incluye `feature/bustrack-publicacion`, PR #2) | ✅ 19/19 pruebas en PostgreSQL 16 limpio + CI verde | **Es la base canónica** |
| `feature/bustrack-publicacion` (histórica) | ✅ Ya fusionada vía PR #2; rama borrada en remoto | Ya está en `main` |
| `origin/solucion-secundaria` @ `1a136a2` | 🔴 Crítica de seguridad/higiene, sin código (solo BD) | **NO mergear tal cual** |

---

## 2. Evidencia ejecutada

### 2.1 Pruebas automatizadas (backend)

| Suite | Comando / entorno | Resultado |
|---|---|---|
| Unitarias `CalculadorIntervaloTest` | `.\mvnw.cmd test "-Dtest=CalculadorIntervaloTest"` (JDK 21) | ✅ 11/11 |
| Integración `FlujoPlanilleroTest` + unitarias | `mvnw verify` con PostgreSQL 16.9 local limpio (Flyway V1–V9 desde cero) | ✅ **Tests run: 19, Failures: 0, Errors: 0** |
| Empaquetado | Mismo `verify` | ✅ JAR `backend-0.1.0-SNAPSHOT.jar` generado |

Notas de entorno (honestidad de la evidencia): los dos primeros intentos de integración fallaron por el entorno local (el servidor PostgreSQL de prueba moría al cerrar la shell que lo lanzaba y la BD por defecto no existía). Al levantarlo en sesión persistente, con BD fresca, la suite pasó completa. No es un fallo de la aplicación.

### 2.2 CI en GitHub

- 2 corridas del workflow `Backend`: **ambas `success`**
  - `feature/bustrack-publicacion` — 2026-12-11 22:06Z (Java 21 + PostgreSQL 16)
  - `main` (merge PR #2) — 2026-12-11 22:07Z
- La rama `solucion-secundaria` **no dispara CI** (el workflow solo corre en pull requests y en push a `main`).

### 2.3 Smoke manual contra la app (perfil `demo`, puerto 18080)

| Caso | Resultado |
|---|---|
| `GET /api/v1/vehiculos` sin sesión | `401 SESION_REQUERIDA` |
| Login sin token CSRF | `403` (CSRF exigido) |
| Login clave incorrecta | `401` |
| Login `PLANILLERO.DEMO` (mayúsculas) + CSRF | `200` (username normalizado) |
| `GET /vehiculos?q=001` autenticado | `200`, 1 resultado (DEMO001) |
| `GET /vehiculos?q=' OR 1=1--` | `200`, 0 resultados (sin inyección; consulta parametrizada) |
| `GET /ruta-puntos-control` planillero | `200`, ítems asignados |
| `GET /admin/rutas` como planillero | `403 ROL_NO_PERMITIDO` |
| `POST /vehiculos` como planillero | `403 ROL_NO_PERMITIDO` |
| `POST /pasos` sin `Idempotency-Key` | `400` (mensaje por defecto de Spring, sin `code`) |
| `POST /pasos` `{}` con idempotency | `400` validación (sin `code`, ver hallazgo P2-1) |
| `POST /pasos` JSON roto | `400` (sin `code`) |
| `GET /vehiculos?size=99999` y `?page=-1` | `400 PAGINA_INVALIDA` |
| `GET /pasos/{uuid-inexistente}` | `404 PASO_NO_ENCONTRADO` |
| `GET /pasos/no-es-uuid` | `400` (sin `code`) |
| Logout y luego `GET /auth/me` | `204`, luego `401` (sesión revocada) |
| `/swagger-ui.html`, `/actuator/health`, `/nonexistent.js` sin sesión | `401` (nada expuesto) |
| Headers en respuesta 401 | `application/problem+json`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`; **sin CSP** |

### 2.4 Frontend

- `node --check` sin errores en los 6 archivos JS (`app.js`, `api.js`, `catalogo.js`, `red.js`, `offline.js`, `sw.js`).
- Sin `innerHTML`/`eval`/`document.write` en estáticos (render con `textContent`/`createElement`).
- Sin tests JS ni `package.json` en el repo.

### 2.5 Inspección de la rama `solucion-secundaria`

El commit `1a136a2` (14-dic-2026, autor Thejos11) no contiene código: solo 3 binarios SQLite (`data/motiruta.db` 196608 bytes, `motiruta.db-wal` 4128272 bytes, `motiruta.db-shm` 32768 bytes) sobre el padre `e32c1cd` (= `main`).

Inspección sobre copia temporal de la BD (SQLite, `integrity_check ok`, FK ok), sin volcar valores:

- 14 tablas: `empresa` (11), `usuario` (3), `vehiculo` (88), `ruta` (22), `ruta_sentido` (44), `punto_control` (14), `ruta_punto_control` (146), `config_intervalo` (220), `planilla` (12), `viaje` (96), `paso` (72), `auditoria_paso` (0), `novedad` (2), `gps_posicion` (18, fuente `SIMULADOR`), `sesion` (1).
- Material sensible en git: `password_hash` de 3 usuarios (formato scrypt, longitud 178 — incompatible con BCrypt de `main`) y `token_hash` de 1 sesión (creada 2026-12-12, expirada 2026-12-13).
- Datos operativos del 12-dic-2026 (~44 min de pasos): evidencia de que *otra* aplicación corrió, no un entregable revisable.
- Esquema divergente e incompatible con `main`: token-sesión vs sesión Spring; roles `DESPACHADOR`/`COORDINADOR_AMC` vs 2 roles; `paso` id entero + uuid vs uuid PK; `planilla` por `ruta_punto_control + fecha_jornada` vs usuario+punto; `config_intervalo` con flag `vigente` sin vigencias desde/hasta; tablas `gps_posicion`/`novedad` que `main` no tiene.

---

## 3. Veredicto por rama/versión

### 3.1 `main` @ `e32c1cd` — ✅ base canónica

Incluye la funcionalidad fusionada desde `feature/bustrack-publicacion` (PR #2):

- `b02e427` — demo web inicial (auth por sesión, catálogos, planilla/pasos, cálculo de intervalos).
- `59d5eac` — administración de rutas, relojes, objetivos y asignaciones.
- `f4c662c` — Flyway verificado + CI con PostgreSQL 16.
- `9644485` — operación completa: despacho/viajes, sincronización offline (HU09), corrección/anulación, preparación piloto.
- `c45a385` — gestión de cuentas (alta CLI, restablecer, desactivar) para el piloto HU10.

CI verde en la rama feature y en el merge. **Recomendación:** mantener `main` como única línea; crear `develop`/`feature/*` desde ahí si se formaliza el flujo.

### 3.2 `origin/solucion-secundaria` @ `1a136a2` — 🔴 NO mergeable

Motivos:

1. **Sin código ni tests:** imposible de probar/revisar; el título “solución completa” no se corresponde con el contenido del commit.
2. **Secretos en el historial:** hashes de contraseña y token de sesión quedan permanentes en git. Tratar como comprometidos si fueron reales/reutilizados: rotar credenciales de esa solución.
3. **Higiene de repositorio:** binarios `-wal`/`-shm` son artefactos de runtime no portables (snapshot dependiente de checkpoint); ensucian el historial para siempre (~4,4 MB).
4. **Segunda plataforma incompatible:** SQLite con esquema propio vs PostgreSQL/Flyway; mergearla introduciría un motor paralelo sin vía de migración.
5. **Sin CI:** la rama nunca pasó por el workflow.

**Camino de rescate (conceptual, no por merge):** mantenerla en cuarentena de solo lectura o borrarla tras extraer ideas; llevar a backlog las funcionalidades que `main` no tiene —`novedad` (RF21/HU15), `gps_posicion` simulador (HU11), roles `DESPACHADOR`/`COORDINADOR_AMC`— para implementarlas nativamente en PostgreSQL/Flyway si producto las valida. Si algún dato semilla (rutas/empresas) fuera valioso, exportarlo como CSV/SQL saneado y revisado (sin hashes, tokens ni placas), con procedencia y permiso documentados; no importar la BD ciega.

---

## 4. Hallazgos en `main`

### P1 — Antes del piloto

**P1-1. Formato de errores inconsistente (confirmado en smoke).**
Los errores de validación Bean Validation, binding, header faltante (`Idempotency-Key`) y conversión de tipos devuelven el ProblemDetail por defecto de Spring: inglés genérico (“Invalid request content.”, “Failed to read request”) y **sin campo `code`**. Los errores de negocio (`ErrorApi`) sí incluyen `code` estable y detalle en español. El frontend (`api.js`) lee `json.code`, así que estos casos llegan al usuario sin código y con texto en inglés.
*Corrección:* `@RestControllerAdvice` que mapee `MethodArgumentNotValidException`, `MissingRequestHeaderException`, `HttpMessageNotReadableException` y `MethodArgumentTypeMismatchException` a `ErrorApi` con códigos estables y mensaje en español.

**P1-2. Login sin throttling ni auditoría de intentos.**
`AuthController.java` / `Seguridad.java`: el login es `permitAll` con BCrypt (mitiga, pero no hay límite de intentos por IP/usuario, lockout/backoff, ni registro de fallos) pese a que `api.md` contempla `429`.
*Corrección:* rate-limit por IP+usuario con `429` y `Retry-After`, y bitácora de autenticaciones fallidas/exitosas.

**P1-3. Contrato de admin vs implementación (resumen de planilla).**
`api.md` declara `GET /planillas/{id}/resumen` para ADMIN/PLANILLERO, pero `Planillas.resumen()` exige `PLANILLERO` y `propia()` filtra por `usuario_id` del llamante: el admin de empresa no puede consultarlo (403/404). Igual con `Pasos.consultar()` (solo dueño) aunque la auditoría admin por empresa sí funciona.
*Corrección:* decidir —lectura admin por empresa— e implementarla, o corregir `api.md`. No dejar la discrepancia.

**P1-4. Falso verde local en `verify`.**
Sin `BUSTRACK_TEST_DB_URL/USER/PASSWORD`, `mvnw verify` termina en BUILD SUCCESS con las 8 pruebas de integración **omitidas** (`@EnabledIfEnvironmentVariable`). En CI sí se ejecutan (el workflow define las variables), pero un desarrollador puede creer que todo pasó.
*Corrección:* en el perfil/CI, fallar si la integración fue omitida; documentarlo en el README de pruebas.

### P2 — Correcciones funcionales y deuda técnica

**P2-1. Service Worker con caché “cache-first” y versión manual** (`sw.js`: `'bustrack-app-v2'`).
Si se despliega JS/HTML nuevo sin bumpear la constante, los clientes PWA quedan con assets viejos indefinidamente (también la portada cacheada puede quedar incompatible con una API nueva).
*Corrección:* versionar desde el build (hash/fingerprint en el nombre o constante generada) o network-first para navegaciones.

**P2-2. `offline.js` con promesas frágiles.**
`usar()` no escucha `transaction.onerror` (la promesa puede no resolverse nunca ante un error); `resolverOperacion()` hace un `put` asíncrono dentro de `onsuccess` devolviendo la solicitud de lectura. IndexedDB en versión 1 sin ruta de migración.
*Corrección:* `onerror`/`onabort` en cada transacción y tests de la cola.

**P2-3. Frontend monolítico y sin tests.**
`app.js` 1015 líneas (~47 KB) y `red.js` 322 + `index.html` 20 KB en un solo archivo cada uno; no hay `package.json`, lint ni tests JS (solo se verificó sintaxis con `node --check`).
*Corrección:* dividir por feature y añadir tests `node --test` al menos para cola offline/sincronización y cálculo de vistas previas.

**P2-4. Sin validación de monotonicidad orden↔distancia en vínculos.**
`RedOperativa.crearVinculo/actualizarVinculo` no comprueban que la distancia crezca con el orden; una mala configuración produce ETA `null` silencioso en `Viajes.esperadas()` (CASE defensivo).
*Corrección:* validar en servicio (y, si aplica, en BD) que las distancias sean no decrecientes por sentido.

**P2-5. Contraseña de login: caracteres vs bytes.**
`Credenciales` usa `@Size(max=72)` caracteres pero el controlador rechaza >72 *bytes* con 401: una contraseña multibyte válida en caracteres puede dar 400 o 401 según el caso.
*Corrección:* unificar regla (p. ej. validar bytes en el DTO/servicio) y mensaje consistente.

**P2-6. Sin Content-Security-Policy.**
Verificado en smoke: hay `nosniff` y `X-Frame-Options: DENY`, pero no CSP. Para una app estática autocontenida es barato añadir `default-src 'self'`.
(Además, `GET /` con `Accept: application/json` devuelve 406; en navegador no ocurre.)

**P2-7. Tests de integración acoplados a una BD compartida.**
`FlujoPlanilleroTest` usa una sola BD/contexto, códigos fijos (`PRUEBA-RED`, `TEST031`, `PRUEBA-OFFLINE`…) y aserciones sobre el estado demo mutado por otros tests. Riesgo: repetir la suite sobre la misma BD puede dar 409 por duplicados (inferido del código; no se ejecutó doble corrida sobre BD sucia). CI usa BD fresca por corrida, lo cual mitiga.
*Corrección:* sufijos únicos o reset entre tests; a mediano plazo Testcontainers asignando BD por corrida (ya insinuado en README).

**P2-8. Duplicidades menores en el núcleo (`Pasos.java`, 405 líneas).**
Doble `exigirVinculo` en `registrar` y doble `consultar` en `modificar` (consultas redundantes); el servicio concentra registro, corrección, anulación, recálculo, listado y estado.
*Corrección:* extraer validador/consultas y dividir responsabilidades (no es un bug: los bloqueos por vínculo serializan y el recálculo del sucesor es correcto).

### P3 — Innecesario e higiene

**P3-1. Assets pesados para uso en campo.**
`logo-bustrack.png` 986 KB e `icono-512.png` 225 KB servidos como estáticos: desproporcionados para el contexto (planillero con conectividad pobre, RNF02).
*Corrección:* redimensionar/comprimir (objetivo <100 KB el logo; WebP si aplica).

**P3-2. `.gitignore` sin artefactos de BD.**
No ignora `data/*.db*` ni `*.sqlite*` — causa raíz de que la secundaria pudiera commitear una BD con WAL/SHM.
*Corrección:* añadir patrones y, si se desea, un hook que rechace binarios grandes.

**P3-3. Documentación desactualizada respecto a la implementación.**
- `README.md` §3: Angular 20/JPA/JWT aparecen como recomendados/propuestos frente a la realidad (HTML/JS estático, Spring JDBC, sesión+BCrypt); el propio README lo aclara en §3 (párrafo final), pero la tabla induce a error.
- `README.md` §12: casillas de Sprint 1–4 sin marcar pese a estar implementadas (login, CRUD, offline…).
- `api.md` §1 (Bearer/JWT) y §6 (“el contrato no se ha ejecutado”) desactualizados frente a la sesión implementada; endpoints de catálogo de §2 solo parcialmente implementados.
- `modelo-datos.md`: se presenta como diseño JPA “no ejecutable”, cuando las migraciones V1–V9 sí existen y corren.
- `backlog.md`: T01–T05 figuran “En revisión” pese al merge del PR #2.
*Corrección:* pasada de docs con fuente de verdad única (README § estado + backlog) marcando lo propuesto vs implementado.

**P3-4. Observabilidad prometida pero ausente.**
`api.md` §6 propone documentar OpenAPI desde controladores (no existe) y no hay endpoint de salud/monitorización (sin actuator en dependencias; smoke: `/actuator/health` → 401 genérico).
*Corrección:* actuator mínimo (`health`, `info`) protegido, o endpoint de salud propio.

**P3-5. Arranque local poco descubrible.**
`compose.yaml` solo levanta PostgreSQL (sin servicio backend) y `.env.example` trae solo `DB_PASSWORD`/`DB_PORT`; el resto de variables (`DB_URL`, `SESSION_COOKIE_SECURE`, contraseñas demo) hay que reconstruirlas desde el README.
*Corrección:* completar `.env.example` comentado y valorar un servicio `backend` en compose (perfil demo).

*Positivo a conservar (verificado):* idempotencia real por UUID+hash con `pg_advisory_xact_lock`; control optimista aplicado en el SQL de actualización (`WHERE version = :version`); bloqueos ordenados de vínculos que serializan el recálculo; `System.out` solo en el CLI de aprovisionamiento; `pom.xml` sin dependencias muertas; la app no expone rutas fuera de la lista blanca de estáticos.

---

## 5. Funcionalidades faltantes (contra requisitos/backlog)

- **HU10 sin validar en dispositivo real:** modo avión, legibilidad al sol, uso con una mano, dos clientes y restauración en teléfono; hasta ahora simulado en DOM/API (backlog) y HTTP de escritorio (este QA). Es el paso crítico antes del piloto.
- **RF21 `novedad`:** existe en el esquema de la secundaria, no en `main` (prioridad media, HU15).
- **Corrección tras cierre:** bloqueada con `409`; el procedimiento excepcional autorizado está pendiente de validar con la empresa.
- **Duplicados operativos y turnos que cruzan medianoche:** política pendiente (RN10); hoy un paso a 0 s se clasifica `MUY_JUNTO` sin aviso específico de duplicado.
- **Rendimiento/accesibilidad no medidos:** objetivo RNF02 (p95 < 1 s) y controles ≥44×44 px / contraste (RNF01) sin medición ni tests.
- **Respaldo/restauración:** procedimiento documentado en README y ensayado según backlog, pero sin automatización en el repo; RPO/RTO por acordar.
- **Post-MVP (fuera de alcance declarado):** GPS/trazas (HU11), reportes avanzados y GTFS (HU12/HU14), consulta AMC (HU13), apertura y despacho offline (HU16; hoy solo pasos sobre planilla abierta online).

---

## 6. Recomendación de merge y plan de acción sugerido

**Merge:**
- `main`: ✅ línea única sana. Ramificar desde ahí (`develop`/`feature/*`).
- `feature/bustrack-publicacion`: ✅ ya integrada; nada que hacer.
- `origin/solucion-secundaria`: ❌ **no mergear**. Cuarentena + rotación de credenciales + `.gitignore` de BDs; rescate solo conceptual vía backlog.

**Orden sugerido de correcciones:**

1. *Higiene/seguridad inmediata:* tratar credenciales de la secundaria como comprometidas; añadir `data/*.db*`/`*.sqlite*` a `.gitignore`; decidir destino de la rama (cuarentena/borrado con purga).
2. *Bloqueantes de piloto:* unificar formato de errores (P1-1); throttling/auditoría de login (P1-2); resolver contrato admin/resumen (P1-3); versionado del SW (P2-1); comprimir logo/iconos (P3-1).
3. *Sprint QA:* que `verify` no dé verde con integración omitida (P1-4); tests JS de cola offline (P2-2/P2-3); validación de distancias monótonas (P2-4); CSP y salud (P2-6/P3-4).
4. *Cierre documental y piloto:* limpiar contradicciones README/api/modelo/backlog (P3-3) y ejecutar HU10 en teléfono real con acta (modo avión, sol, dos clientes, acceso/auditoría, restauración).

---

## 7. Limitaciones de esta revisión

- No se ejecutaron pruebas en navegador/dispositivo real, de carga/rendimiento ni de accesibilidad.
- La suite de integración se ejecutó una vez sobre BD fresca (19/19); no se verificó una segunda corrida sobre la misma BD.
- De `solucion-secundaria` no existe código que probar: solo se inspeccionó su BD (estructura y conteos agregados, sin exponer valores).
- El trabajo se hizo sobre la copia local en `main` sin modificar código del repositorio (artefactos temporales en la carpeta de temporales del entorno).
