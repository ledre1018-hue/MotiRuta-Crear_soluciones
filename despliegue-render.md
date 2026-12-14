# Despliegue en Render (Docker)

BusTrack es un servicio web único: el backend Spring Boot sirve la API y el
frontend estático. En Render se despliega como **Web Service con Docker** +
**PostgreSQL administrado**. Los archivos ya están en el repo:

- `backend/Dockerfile` — build multi-stage (Maven → JRE 21), usuario no-root.
- `backend/docker-entrypoint.sh` — convierte el `DATABASE_URL` de Render al
  `DB_URL` JDBC que usa la app.
- `render.yaml` — Blueprint con el servicio web y la base de datos.
- `server.port=${PORT:8080}` en `application.yml` (Render inyecta `PORT`).

## Antes de empezar

1. **Fusiona el PR #3 a `main`** (ahí están el Dockerfile y el `render.yaml`).
   El Blueprint despliega la rama `main`.
2. Ten la cuenta de GitHub con acceso al repo lista para conectar con Render.

## Pasos en Render

1. En el dashboard de Render: **New + → Blueprint**.
2. Conecta este repositorio y selecciona la rama `main`. Render detecta
   `render.yaml` y crea:
   - Web Service `bustrack` (Docker, plan free, `autoDeploy: true`).
   - PostgreSQL `bustrack-db` (plan free).
3. **Apply**. El primer build tarda unos minutos (descarga Maven en la etapa
   de build). Sigue el progreso en **Logs**.
4. Cuando el deploy esté _live_, Render muestra la URL pública
   `https://bustrack-xxxx.onrender.com`. La sesión usa cookie segura
   (`SESSION_COOKIE_SECURE=true`, ya definido en el Blueprint): se entra
   siempre por HTTPS.

Variables que el Blueprint ya configura (no tocar a mano):
`DATABASE_URL`, `DB_USER`, `DB_PASSWORD` (desde la BD de Render) y
`SESSION_COOKIE_SECURE=true`. **No** definas `SPRING_PROFILES_ACTIVE=demo`
en producción: crearía las cuentas demo (`planillero.demo`/`admin.demo`).

Flyway aplica las migraciones V1–V9 al arrancar sobre la base vacía.
Health check: `GET /actuator/health` → `{"status":"UP"}`.

## Primer administrador (cuenta real, sin demo)

El alta inicial no es por API: se hace desde terminal con el comando
`aprovisionar` del propio JAR. Dos opciones:

**Opción A — Shell de Render** (requiere instancia de pago):
en el servicio web, **Shell** →

```bash
cd /app
java -jar app.jar aprovisionar '--nit=TU-NIT' '--empresa=Nombre empresa' '--usuario=admin.empresa' '--rol=ADMIN_EMPRESA'
```

**Opción B — desde tu máquina contra la BD de Render:** en la página de la
base de datos, copia los datos **externos** (host/puerto/usuario/contraseña)
y ejecuta localmente (desde `backend/target`, tras `mvn package`):

```powershell
$env:DB_URL = 'jdbc:postgresql://HOST_EXTERNO:PUERTO/bustrack'
$env:DB_USER = 'bustrack'; $env:DB_PASSWORD = '***'
java -jar backend/target/backend-0.1.0-SNAPSHOT.jar aprovisionar '--nit=TU-NIT' '--empresa=Nombre empresa' '--usuario=admin.empresa' '--rol=ADMIN_EMPRESA'
```

(Pide la contraseña por consola, ≥12 caracteres.) Luego entra con ese admin
en la web, crea vehículos/rutas/relojes, asigna planilleros (también puedes
crear planilleros con el mismo comando omitiendo `--empresa`).

## Límites del plan free (tenlos presentes)

- El web service **se duerme** tras inactividad (~15 min): la primera visita
  tarda 30–60 s en despertar. Para el piloto serio, plan `starter`.
- La PostgreSQL **free expira a los 30 días** y se borra: antes de vencer,
  sube el plan de la BD o usa un Postgres externo (Neon/Supabase) y cambia
  `DB_URL`/`DB_USER`/`DB_PASSWORD` en Render.
- Sin respaldos automáticos en free: exporta con `pg_dump` desde la página
  de la BD (ver procedimiento de restauración en `README.md` §5).

## Actualizaciones

Con `autoDeploy: true`, cada push a `main` reconstruye y despliega solo.
Para desplegar una rama distinta sin cambiar el Blueprint, edítalo en
**Settings → Build & Deploy → Branch**.

## Problemas frecuentes

| Síntoma | Revisa |
|---|---|
| Log `PSQLException … FATAL` de conexión | Variables `DATABASE_URL`/`DB_USER`/`DB_PASSWORD` del Blueprint; que la BD esté _available_ |
| `Port already in use` / no responde en el puerto | `PORT` lo inyecta Render; la app escucha `${PORT:8080}` — no fijes otro puerto en el dashboard |
| Login entra y rebota a los segundos | `SESSION_COOKIE_SECURE` debe ser `true` solo con HTTPS (URL de Render); en local HTTP usa `false` |
| `/actuator/health` 401 | Debe estar `healthCheckPath` en el servicio; el endpoint está permitido sin sesión |
| Olvidaste la contraseña del admin | Comando `aprovisionar --accion=restablecer` (mismo procedimiento que el alta) |
