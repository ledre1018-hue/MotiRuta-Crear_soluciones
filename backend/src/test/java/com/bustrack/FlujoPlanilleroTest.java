package com.bustrack;

import java.io.ByteArrayInputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "BUSTRACK_TEST_DB_URL", matches = ".+")
@ActiveProfiles("demo")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "BUSTRACK_DEMO_PASSWORD=pruebas-aisladas-123",
        "BUSTRACK_DEMO_ADMIN_PASSWORD=pruebas-admin-123",
        "server.servlet.session.cookie.secure=false"
})
class FlujoPlanilleroTest {
    @LocalServerPort
    int puerto;

    @Autowired
    RelojPrueba reloj;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    @Autowired
    PasswordEncoder codificador;

    private final HttpClient cliente = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    private String nombreCsrf;
    private String csrf;

    @DynamicPropertySource
    static void configurarBase(DynamicPropertyRegistry registro) {
        registro.add("spring.datasource.url", () -> System.getenv("BUSTRACK_TEST_DB_URL"));
        registro.add("spring.datasource.username", () -> System.getenv("BUSTRACK_TEST_DB_USER"));
        registro.add("spring.datasource.password", () -> System.getenv("BUSTRACK_TEST_DB_PASSWORD"));
    }

    @Test
    void publicaElManifiestoYLosIconosInstalablesSinSesion() throws Exception {
        var base = URI.create("http://localhost:" + puerto);
        var manifiesto = cliente.send(HttpRequest.newBuilder(base.resolve("/manifest.webmanifest")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, manifiesto.statusCode());
        var salud = cliente.send(HttpRequest.newBuilder(base.resolve("/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, salud.statusCode());
        assertEquals("UP", json.readTree(salud.body()).path("status").asString());
        assertTrue(salud.headers().firstValue("Content-Security-Policy").orElse("").contains("default-src 'self'"));
        var iconos = json.readTree(manifiesto.body()).path("icons");
        assertEquals(List.of("192x192", "512x512"), iconos.valueStream().map(icono -> icono.path("sizes").asString()).toList());

        for (var icono : iconos) {
            String ruta = icono.path("src").asString();
            var respuesta = cliente.send(HttpRequest.newBuilder(base.resolve(ruta)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, respuesta.statusCode());
            assertEquals("image/png", respuesta.headers().firstValue("Content-Type").orElse(""));
            var imagen = ImageIO.read(new ByteArrayInputStream(respuesta.body()));
            assertEquals(icono.path("sizes").asString(), imagen.getWidth() + "x" + imagen.getHeight());
        }
    }

    @Test
    void aplicaLasMigracionesConFlywayAlArrancar() {
        var versiones = jdbc.sql("""
                SELECT version FROM flyway_schema_history
                WHERE success AND version IS NOT NULL
                """).query(String.class).list();
        assertTrue(versiones.containsAll(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9")),
                () -> "Migraciones registradas por Flyway: " + versiones);
    }

    @Test
    void revocaLaSesionAlCambiarLaVersionDeLaCuenta() throws Exception {
        String usuario = "revision.sesion";
        var original = Map.of("username", usuario, "password", "clave original de prueba");
        var renovada = Map.of("username", usuario, "password", "clave renovada de prueba");
        jdbc.sql("""
                INSERT INTO usuario (empresa_id, username, password_hash, rol)
                SELECT empresa_id, :usuario, :hash, 'PLANILLERO' FROM usuario WHERE username = 'planillero.demo'
                """).param("usuario", usuario).param("hash", codificador.encode(original.get("password"))).update();
        try {
            actualizarCsrf();
            post("/auth/login", original, null, 200);
            get("/auth/me", 200);

            jdbc.sql("UPDATE usuario SET password_hash = :hash, version = version + 1 WHERE username = :usuario")
                    .param("hash", codificador.encode(renovada.get("password"))).param("usuario", usuario).update();
            get("/auth/me", 401);
            get("/vehiculos", 401);
            actualizarCsrf();
            post("/auth/login", original, null, 401);
            post("/auth/login", renovada, null, 200);
            get("/auth/me", 200);

            jdbc.sql("UPDATE usuario SET activo = false, version = version + 1 WHERE username = :usuario")
                    .param("usuario", usuario).update();
            get("/auth/me", 401);
            actualizarCsrf();
            post("/auth/login", renovada, null, 401);
        } finally {
            jdbc.sql("DELETE FROM usuario WHERE username = :usuario").param("usuario", usuario).update();
        }
    }

    @Test
    void sincronizaPasosTardiosConReintentosYConflictosPorOperacion() throws Exception {
        reloj.instante.set(Instant.parse("2026-12-06T12:00:00Z"));
        try {
            verificarSincronizacion();
        } finally {
            reloj.instante.set(Instant.parse("2026-12-03T12:00:00Z"));
        }
    }

    private void verificarSincronizacion() throws Exception {
        actualizarCsrf();
        post("/sincronizacion/operaciones", Map.of("operaciones", List.of()), null, 401);
        post("/auth/login", Map.of("username", "admin.demo", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        long ruta = post("/admin/rutas", Map.of("codigo", "PRUEBA-OFFLINE", "nombre", "Ruta sin conexión", "activo", true), null, 201)
                .path("id").asLong();
        long sentido = post("/admin/rutas/" + ruta + "/sentidos", Map.of("sentido", "IDA"), null, 201).path("id").asLong();
        long usuario = get("/admin/planilleros", 200).get(0).path("id").asLong();
        var punto = prepararPuntoDespacho(sentido, usuario, "Reloj sin conexión", "RELOJ", 1, 0);
        post("/admin/sentidos/" + sentido + "/objetivos", Map.of("segundoInicio", 0, "segundoFin", 86400,
                "vigenciaDesde", "2026-12-06", "intervaloSeg", 240), null, 201);
        post("/auth/login", Map.of("username", "planillero.demo", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();

        long planilla = post("/planillas", Map.of("puntoControlId", punto.path("puntoControlId").asLong()), null, 201)
                .path("id").asLong();
        var vehiculo = get("/vehiculos?q=001", 200).path("items").get(0);
        reloj.instante.set(Instant.parse("2026-12-06T12:00:01Z"));
        post("/pasos", registro(UUID.randomUUID(), planilla, punto, vehiculo), UUID.randomUUID(), 201);
        reloj.instante.set(Instant.parse("2026-12-06T12:08:01Z"));
        var siguiente = post("/pasos", registro(UUID.randomUUID(), planilla, punto, vehiculo), UUID.randomUUID(), 201);
        assertEquals("HUECO", siguiente.path("estadoIntervalo").asString());
        String rutaSiguiente = "/pasos/" + siguiente.path("id").asString();

        UUID paso = UUID.randomUUID(), operacion = UUID.randomUUID(), rechazada = UUID.randomUUID();
        var tardio = new java.util.HashMap<>(registro(paso, planilla, punto, vehiculo));
        tardio.put("origen", "MANUAL_OFFLINE");
        tardio.put("horaEvento", "2026-12-06T07:04:01-05:00");
        tardio.put("desfaseMs", 125L);
        var entrada = Map.of("operacionId", operacion, "tipo", "REGISTRAR_PASO", "payload", tardio);
        var lote = Map.of("operaciones", List.of(
                Map.of("operacionId", rechazada, "tipo", "REGISTRAR_PASO", "payload", Map.of("id", UUID.randomUUID())),
                entrada,
                Map.of("operacionId", UUID.randomUUID(), "dependeDe", List.of(rechazada), "tipo", "ANULAR_PASO",
                        "payload", Map.of("pasoId", paso, "version", 0, "motivo", "Dependencia rechazada"))));
        var resultado = post("/sincronizacion/operaciones", lote, null, 200).path("resultados");
        assertEquals(List.of("RECHAZADA", "APLICADA", "DEPENDENCIA_PENDIENTE"),
                resultado.valueStream().map(item -> item.path("estado").asString()).toList());
        var incorporado = get("/pasos/" + paso, 200);
        assertEquals("2026-12-06T12:04:01Z", incorporado.path("horaEvento").asString());
        assertEquals("2026-12-06T12:08:01Z", incorporado.path("horaRecepcion").asString());
        assertEquals(240, get(rutaSiguiente, 200).path("intervaloRealSegundos").asInt());
        assertEquals("BIEN", get(rutaSiguiente, 200).path("estadoIntervalo").asString());

        tardio.put("horaEvento", "2026-12-06T12:04:01Z");
        tardio.put("desfaseMs", 500L);
        assertEquals("YA_APLICADA", post("/sincronizacion/operaciones", Map.of("operaciones", List.of(entrada)), null, 200)
                .path("resultados").get(0).path("estado").asString());
        assertEquals(125L, jdbc.sql("SELECT desfase_ms FROM paso WHERE id = :id").param("id", paso).query(Long.class).single());
        tardio.put("horaEvento", "2026-12-06T12:05:01Z");
        assertEquals("UUID_CONFLICT", post("/sincronizacion/operaciones", Map.of("operaciones", List.of(entrada)), null, 200)
                .path("resultados").get(0).path("codigo").asString());

        UUID anular = UUID.randomUUID();
        var anulacion = Map.of("operacionId", anular, "tipo", "ANULAR_PASO", "dependeDe", List.of(operacion),
                "payload", Map.of("pasoId", paso, "version", 0, "motivo", "Duplicado detectado sin conexión"));
        assertEquals("APLICADA", post("/sincronizacion/operaciones", Map.of("operaciones", List.of(anulacion)), null, 200)
                .path("resultados").get(0).path("estado").asString());
        assertEquals("YA_APLICADA", post("/sincronizacion/operaciones", Map.of("operaciones", List.of(anulacion)), null, 200)
                .path("resultados").get(0).path("estado").asString());
        assertEquals(480, get(rutaSiguiente, 200).path("intervaloRealSegundos").asInt());

        post("/planillas/" + planilla + "/cierre", Map.of("version", 0), null, 200);
        tardio.put("id", UUID.randomUUID());
        var cerrado = Map.of("operacionId", UUID.randomUUID(), "tipo", "REGISTRAR_PASO", "payload", tardio);
        assertEquals("PLANILLA_CERRADA", post("/sincronizacion/operaciones", Map.of("operaciones", List.of(cerrado)), null, 200)
                .path("resultados").get(0).path("codigo").asString());
    }

    @Test
    void registraSalidasYEstimaLlegadasConDatosDelServicio() throws Exception {
        reloj.instante.set(Instant.parse("2026-12-05T11:59:00Z"));
        try {
            verificarDespacho();
        } finally {
            reloj.instante.set(Instant.parse("2026-12-03T12:00:00Z"));
        }
    }

    private void verificarDespacho() throws Exception {
        actualizarCsrf();
        post("/auth/login", Map.of("username", "admin.demo", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        long ruta = post("/admin/rutas", Map.of("codigo", "PRUEBA-SALIDA", "nombre", "Ruta de despacho", "activo", true), null, 201)
                .path("id").asLong();
        long sentido = post("/admin/rutas/" + ruta + "/sentidos", Map.of("sentido", "IDA"), null, 201).path("id").asLong();
        long usuario = get("/admin/planilleros", 200).get(0).path("id").asLong();
        var origen = prepararPuntoDespacho(sentido, usuario, "Despacho de pruebas", "DESPACHO", 1, 0);
        var relojSeis = prepararPuntoDespacho(sentido, usuario, "Reloj a seis km", "RELOJ", 2, 6);
        var relojSinDistancia = prepararPuntoDespacho(sentido, usuario, "Reloj sin distancia", "RELOJ", 3, null);
        var relojSinVelocidad = prepararPuntoDespacho(sentido, usuario, "Reloj sin velocidad", "RELOJ", 4, 9);
        post("/admin/sentidos/" + sentido + "/objetivos", Map.of("segundoInicio", 0, "segundoFin", 86400,
                "vigenciaDesde", "2026-12-05", "intervaloSeg", 240, "velocidadKmh", 15), null, 201);
        post("/admin/sentidos/" + sentido + "/objetivos", Map.of("segundoInicio", 0, "segundoFin", 86400,
                "vigenciaDesde", "2026-12-05", "intervaloSeg", 240, "rutaPuntoControlId", relojSinVelocidad.path("id").asLong()), null, 201);
        post("/auth/login", Map.of("username", "planillero.demo", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();

        long planillaSalida = post("/planillas", Map.of("puntoControlId", origen.path("puntoControlId").asLong()), null, 201)
                .path("id").asLong();
        long planillaPaso = post("/planillas", Map.of("puntoControlId", relojSeis.path("puntoControlId").asLong()), null, 201)
                .path("id").asLong();
        reloj.instante.set(Instant.parse("2026-12-05T12:00:00Z"));
        var vehiculos = get("/vehiculos?q=00", 200).path("items");
        var datos = Map.of("planillaId", planillaSalida, "rutaSentidoId", sentido, "vehiculoId", vehiculos.get(0).path("id").asLong());
        UUID operacion = UUID.randomUUID();
        post("/viajes", Map.of("planillaId", planillaPaso, "rutaSentidoId", sentido, "vehiculoId", vehiculos.get(0).path("id").asLong()), operacion, 403);
        var salida = post("/viajes", datos, operacion, 201);
        long viaje = salida.path("id").asLong();
        assertEquals("2026-12-05T12:00:00Z", salida.path("salida").asString());
        assertEquals(salida, post("/viajes", datos, operacion, 200));
        assertEquals("UUID_CONFLICT", post("/pasos", registro(UUID.randomUUID(), planillaPaso, relojSeis, vehiculos.get(0)), operacion, 409)
                .path("code").asString());

        String esperadas = "/ruta-puntos-control/" + relojSeis.path("id").asLong() + "/esperadas";
        assertEquals("2026-12-05T12:24:00Z", get(esperadas, 200).path("items").get(0).path("eta").asString());
        assertTrue(get("/ruta-puntos-control/" + relojSinDistancia.path("id").asLong() + "/esperadas", 200)
                .path("items").get(0).path("eta").isNull());
        assertTrue(get("/ruta-puntos-control/" + relojSinVelocidad.path("id").asLong() + "/esperadas", 200)
                .path("items").get(0).path("eta").isNull());
        assertEquals(0, get("/ruta-puntos-control/" + origen.path("id").asLong() + "/esperadas", 200).path("totalElements").asInt());
        assertEquals("2026-12-05T12:04:00Z", get("/ruta-puntos-control/" + origen.path("id").asLong() + "/estado", 200)
                .path("proximaSalidaSugerida").asString());

        reloj.instante.set(Instant.parse("2026-12-05T12:24:00Z"));
        var manual = post("/pasos", registro(UUID.randomUUID(), planillaPaso, relojSeis, vehiculos.get(0)), UUID.randomUUID(), 201);
        assertTrue(manual.path("viajeId").isNull());
        assertEquals(1, get(esperadas, 200).path("totalElements").asInt());
        var asociado = new java.util.HashMap<>(registro(UUID.randomUUID(), planillaPaso, relojSeis, vehiculos.get(1)));
        asociado.put("viajeId", viaje);
        assertEquals("VIAJE_INCOMPATIBLE", post("/pasos", asociado, UUID.randomUUID(), 400).path("code").asString());
        asociado.put("vehiculoId", vehiculos.get(0).path("id").asLong());
        var paso = post("/pasos", asociado, UUID.randomUUID(), 201);
        String pasoUrl = "/pasos/" + paso.path("id").asString();
        assertEquals(viaje, get(pasoUrl, 200).path("viajeId").asLong());
        assertEquals(0, get(esperadas, 200).path("totalElements").asInt());
        assertEquals("VIAJE_INCOMPATIBLE", patch(pasoUrl, Map.of("version", 0, "horaEvento", "2026-12-05T11:59:30Z",
                "motivo", "Antes de la salida"), UUID.randomUUID(), 400).path("code").asString());

        var cambio = new java.util.HashMap<String, Object>();
        cambio.put("version", 0);
        cambio.put("vehiculoId", vehiculos.get(1).path("id").asLong());
        cambio.put("motivo", "El paso corresponde a otro vehículo");
        assertEquals("VIAJE_INCOMPATIBLE", patch(pasoUrl, cambio, UUID.randomUUID(), 400).path("code").asString());
        cambio.put("viajeId", null);
        assertTrue(patch(pasoUrl, cambio, UUID.randomUUID(), 200).path("viajeId").isNull());
        assertEquals(1, get(esperadas, 200).path("totalElements").asInt());

        var datosSinPlanilla = Map.of("rutaSentidoId", sentido, "vehiculoId", vehiculos.get(0).path("id").asLong());
        UUID nuevaOperacion = UUID.randomUUID();
        var nuevaSalida = post("/viajes", datosSinPlanilla, nuevaOperacion, 201);
        assertEquals(planillaSalida, nuevaSalida.path("planillaId").asLong());
        assertEquals(nuevaSalida.path("id").asLong(), get(esperadas, 200).path("items").get(0).path("viajeId").asLong());
        assertEquals("FINALIZADO", jdbc.sql("SELECT estado FROM viaje WHERE id = :id").param("id", viaje).query(String.class).single());
        post("/planillas/" + planillaSalida + "/cierre", Map.of("version", 0), null, 200);
        post("/viajes", datos, UUID.randomUUID(), 409);
        assertEquals(nuevaSalida, post("/viajes", datosSinPlanilla, nuevaOperacion, 200));
        assertEquals(salida, post("/viajes", datos, operacion, 200));
        post("/planillas/" + planillaPaso + "/cierre", Map.of("version", 0), null, 200);
    }

    private JsonNode prepararPuntoDespacho(long sentido, long usuario, String nombre, String tipo, int orden,
                                          Integer distancia) throws Exception {
        var punto = post("/admin/puntos-control", Map.of("nombre", nombre, "activo", true), null, 201);
        var datos = new java.util.HashMap<String, Object>();
        datos.put("puntoControlId", punto.path("id").asLong());
        datos.put("orden", orden);
        datos.put("tipo", tipo);
        if (distancia != null) datos.put("distanciaOrigenKm", distancia);
        var vinculo = post("/admin/sentidos/" + sentido + "/vinculos", datos, null, 201);
        post("/admin/vinculos/" + vinculo.path("id").asLong() + "/asignaciones",
                Map.of("usuarioId", usuario, "desde", "2026-12-05T06:59:00-05:00"), null, 201);
        return vinculo;
    }

    @Test
    void administraVehiculosConPermisosVersionYValidacionDeEmpresa() throws Exception {
        var datos = Map.of("placa", " test-031 ", "numeroInterno", "0031", "tipo", "Bus",
                "capacidad", 30, "anio", 2024);
        actualizarCsrf();
        post("/auth/login", Map.of("username", "admin.demo", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        assertEquals("ADMIN_EMPRESA", get("/auth/me", 200).path("rol").asString());
        post("/vehiculos", Map.of("placa", "?!", "numeroInterno", "INV"), null, 400);
        var vehiculo = post("/vehiculos", datos, null, 201);
        String ruta = "/vehiculos/" + vehiculo.path("id").asLong();
        assertEquals("TEST031", vehiculo.path("placa").asString());
        assertEquals("0031", vehiculo.path("numeroInterno").asString());
        assertEquals(30, vehiculo.path("capacidad").asInt());
        assertEquals(0, vehiculo.path("version").asLong());
        assertEquals(1, get("/vehiculos?q=test-031", 200).path("totalElements").asInt());
        post("/vehiculos", Map.of("placa", "TEST031", "numeroInterno", "DISTINTO"), null, 409);
        post("/vehiculos", Map.of("placa", "OTR031", "numeroInterno", "0031"), null, 409);

        long ajeno = jdbc.sql("""
                WITH empresa_ajena AS (INSERT INTO empresa (nombre) VALUES ('Empresa ajena en pruebas') RETURNING id)
                INSERT INTO vehiculo (empresa_id, placa, numero_interno)
                SELECT id, 'OTR031', '0031' FROM empresa_ajena RETURNING id
                """).query(Long.class).single();
        get("/vehiculos/" + ajeno, 404);
        patch("/vehiculos/" + ajeno, Map.of("version", 0, "activo", false), 404);

        var editado = patch(ruta, Map.of("version", 0, "tipo", "", "capacidad", 0, "numeroInterno", "0032"), 200);
        assertEquals("0032", editado.path("numeroInterno").asString());
        assertTrue(editado.path("tipo").isNull());
        assertTrue(editado.path("capacidad").isNull());
        assertEquals(2024, editado.path("anio").asInt());
        patch(ruta, Map.of("version", 0, "activo", false), 409);

        post("/auth/login", Map.of("username", "planillero.demo", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();
        assertEquals(1, get("/vehiculos?q=TEST031", 200).path("totalElements").asInt());
        post("/vehiculos", datos, null, 403);
        patch(ruta, Map.of("version", 1, "activo", false), 403);

        post("/auth/login", Map.of("username", "admin.demo", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        assertFalse(patch(ruta, Map.of("version", 1, "activo", false), 200).path("activo").asBoolean());
        assertEquals(0, get("/vehiculos?q=TEST031", 200).path("totalElements").asInt());
        assertEquals(1, get("/vehiculos?activo=false&q=TEST031", 200).path("totalElements").asInt());
        assertTrue(patch(ruta, Map.of("version", 2, "activo", true), 200).path("activo").asBoolean());
        patch(ruta, Map.of("version", 3, "activo", false), 200);
    }

    @Test
    void administraRedConRelojEnAmbosSentidosYRespetaLaEmpresa() throws Exception {
        actualizarCsrf();
        post("/auth/login", Map.of("username", "admin.demo", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        var datosRuta = Map.of("codigo", " prueba-red ", "nombre", "Ruta de pruebas", "activo", true);
        var ruta = post("/admin/rutas", datosRuta, null, 201);
        assertEquals("PRUEBA-RED", ruta.path("codigo").asString());
        post("/admin/rutas", datosRuta, null, 409);
        String rutaUrl = "/admin/rutas/" + ruta.path("id").asLong();
        enviarCambio("PUT", rutaUrl, Map.of("codigo", "PRUEBA-RED", "nombre", "Ruta editada", "activo", true, "version", 0), 200);
        enviarCambio("PUT", rutaUrl, Map.of("codigo", "PRUEBA-RED", "nombre", "Desactualizada", "activo", true, "version", 0), 409);
        var ida = post(rutaUrl + "/sentidos", Map.of("sentido", "IDA"), null, 201);
        var vuelta = post(rutaUrl + "/sentidos", Map.of("sentido", "VUELTA"), null, 201);
        post(rutaUrl + "/sentidos", Map.of("sentido", "IDA"), null, 409);
        assertEquals(2, get(rutaUrl + "/sentidos", 200).size());
        var idaUrl = "/admin/sentidos/" + ida.path("id").asLong();
        var vueltaUrl = "/admin/sentidos/" + vuelta.path("id").asLong();
        post("/admin/puntos-control", Map.of("nombre", "Coordenadas incompletas", "latitud", 7, "activo", true), null, 400);
        var punto = post("/admin/puntos-control", Map.of("nombre", "Reloj de pruebas", "activo", true), null, 201);
        var datosVinculo = Map.of("puntoControlId", punto.path("id").asLong(), "orden", 1, "tipo", "RELOJ", "distanciaOrigenKm", 0);
        var vinculo = post(idaUrl + "/vinculos", datosVinculo, null, 201);
        var regreso = post(vueltaUrl + "/vinculos", datosVinculo, null, 201);
        post(idaUrl + "/vinculos", datosVinculo, null, 409);
        assertEquals(1, get(vueltaUrl + "/vinculos", 200).size());
        String vinculoUrl = "/admin/vinculos/" + vinculo.path("id").asLong();
        var cambio = Map.of("orden", 2, "tipo", "RELOJ", "version", 0, "activo", false);
        assertFalse(enviarCambio("PUT", vinculoUrl, cambio, 200).path("activo").asBoolean());
        enviarCambio("PUT", vinculoUrl, cambio, 409);
        String puntoUrl = "/admin/puntos-control/" + punto.path("id").asLong();
        assertTrue(enviarCambio("PUT", puntoUrl, Map.of("nombre", "Reloj editado", "activo", true, "version", 0), 200)
                .path("editable").asBoolean());

        long ajeno = jdbc.sql("""
                WITH ajena AS (INSERT INTO empresa (nombre) VALUES ('Empresa ajena de red') RETURNING id)
                INSERT INTO punto_control (nombre, empresa_propietaria_id)
                SELECT 'Punto externo', id FROM ajena RETURNING id
                """).query(Long.class).single();
        assertFalse(get("/admin/puntos-control", 200).toString().contains("Punto externo"));
        post(idaUrl + "/vinculos", Map.of("puntoControlId", ajeno, "orden", 4, "tipo", "RELOJ"), null, 404);
        enviarCambio("PUT", "/admin/puntos-control/" + ajeno,
                Map.of("nombre", "No permitido", "activo", true, "version", 0), 404);

        var puntoCinco = post("/admin/puntos-control", Map.of("nombre", "Reloj a cinco km", "activo", true), null, 201);
        post(idaUrl + "/vinculos", Map.of("puntoControlId", puntoCinco.path("id").asLong(), "orden", 3,
                "tipo", "RELOJ", "distanciaOrigenKm", 5), null, 201);
        var puntoTres = post("/admin/puntos-control", Map.of("nombre", "Reloj a tres km", "activo", true), null, 201);
        assertEquals("DISTANCIA_NO_MONOTONA", post(idaUrl + "/vinculos",
                Map.of("puntoControlId", puntoTres.path("id").asLong(), "orden", 4, "tipo", "RELOJ", "distanciaOrigenKm", 3),
                null, 400).path("code").asString());

        var general = Map.<String, Object>of("segundoInicio", 0, "segundoFin", 86400,
                "vigenciaDesde", "2026-12-03", "intervaloSeg", 360);
        String objetivosUrl = vueltaUrl + "/objetivos";
        post(objetivosUrl, general, null, 201);
        post(objetivosUrl, general, null, 409);
        var especifico = Map.<String, Object>of("segundoInicio", 0, "segundoFin", 86400, "vigenciaDesde", "2026-12-03",
                "intervaloSeg", 420, "rutaPuntoControlId", regreso.path("id").asLong());
        var objetivo = post(objetivosUrl, especifico, null, 201);
        post(idaUrl + "/objetivos", especifico, null, 400);
        assertEquals(2, get(objetivosUrl, 200).size());
        String objetivoUrl = objetivosUrl + "/" + objetivo.path("id").asLong();
        var datosObjetivo = new java.util.HashMap<>(especifico);
        datosObjetivo.put("version", 0);
        datosObjetivo.put("intervaloSeg", 450);
        enviarCambio("PUT", objetivoUrl, datosObjetivo, 409);
        datosObjetivo.put("intervaloSeg", 420);
        datosObjetivo.put("vigenciaHasta", "2026-12-04");
        assertEquals("2026-12-04", enviarCambio("PUT", objetivoUrl, datosObjetivo, 200).path("vigenciaHasta").asString());
        enviarCambio("PUT", objetivoUrl, datosObjetivo, 409);
        var futuro = new java.util.HashMap<>(especifico);
        futuro.put("vigenciaDesde", "2026-12-04");
        var siguiente = post(objetivosUrl, futuro, null, 201);
        futuro.put("version", 0);
        futuro.put("intervaloSeg", 450);
        assertEquals(450, enviarCambio("PUT", objetivosUrl + "/" + siguiente.path("id").asLong(),
                futuro, 200).path("intervaloSeg").asInt());

        var planillero = get("/admin/planilleros", 200).get(0);
        long regresoId = regreso.path("id").asLong();
        String asignacionesUrl = "/admin/vinculos/" + regresoId + "/asignaciones";
        var vigencia = Map.of("usuarioId", planillero.path("id").asLong(), "desde", "2026-12-03T06:00:00-05:00");
        var asignacion = post(asignacionesUrl, vigencia, null, 201);
        assertEquals("planillero.demo", asignacion.path("username").asString());
        post(asignacionesUrl, vigencia, null, 409);
        assertEquals(1, get(asignacionesUrl, 200).size());

        post("/auth/login", Map.of("username", "planillero.demo", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();
        get("/admin/rutas", 403);
        post("/admin/rutas", datosRuta, null, 403);
        assertEquals(420, get("/ruta-puntos-control/" + regresoId + "/estado", 200)
                .path("intervaloObjetivoSegundos").asInt());
        long planilla = post("/planillas", Map.of("puntoControlId", punto.path("id").asLong()), null, 201).path("id").asLong();
        var inicioPaso = Map.of("id", UUID.randomUUID(), "planillaId", planilla,
                "rutaPuntoControlId", regresoId, "vehiculoId", get("/vehiculos?q=001", 200).path("items").get(0).path("id").asLong(),
                "origen", "MANUAL");
        UUID operacion = UUID.randomUUID();
        post("/pasos", inicioPaso, operacion, 201);

        post("/auth/login", Map.of("username", "admin.demo", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        String asignacionUrl = asignacionesUrl + "/" + asignacion.path("id").asLong();
        var acotar = Map.of("desde", "2026-12-03T06:00:00-05:00", "hasta", "2026-12-03T06:59:00-05:00", "version", 0);
        assertEquals(1, enviarCambio("PUT", asignacionUrl, acotar, 200).path("version").asInt());
        enviarCambio("PUT", asignacionUrl, acotar, 409);
        post("/auth/login", Map.of("username", "planillero.demo", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();
        get("/ruta-puntos-control/" + regresoId + "/estado", 403);
        post("/pasos", inicioPaso, operacion, 200);
        var pasoSinPermiso = new java.util.HashMap<>(inicioPaso);
        pasoSinPermiso.put("id", UUID.randomUUID());
        post("/pasos", pasoSinPermiso, UUID.randomUUID(), 403);
        assertEquals(planilla, get("/planillas?estado=ABIERTA", 200).path("items").get(0).path("id").asLong());
        post("/planillas/" + planilla + "/cierre", Map.of("version", 0), null, 200);
    }

    @Test
    void abrePlanillaRegistraDosPasosYDeduplicaReintentos() throws Exception {
        reloj.instante.set(Instant.parse("2026-12-03T12:00:00Z"));
        var inicio = cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, inicio.statusCode());
        assertTrue(inicio.body().contains("Planilla de pasos"));
        get("/auth/me", 401);
        actualizarCsrf();
        assertEquals("DATOS_INVALIDOS", post("/auth/login", Map.of("username", "planillero.demo"), null, 400).path("code").asString());
        post("/auth/login", Map.of("username", "planillero.demo", "password", "contraseña-incorrecta"), null, 401);
        post("/auth/login", Map.of("username", "PLANILLERO.DEMO", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();
        assertEquals("ENCABEZADO_REQUERIDO", post("/pasos", Map.of(), null, 400).path("code").asString());
        assertEquals("PLANILLERO", get("/auth/me", 200).path("rol").asString());

        var vinculos = get("/ruta-puntos-control", 200).path("items");
        assertEquals(2, vinculos.size());
        var ida = vinculos.get(0);
        var vuelta = vinculos.get(1);
        assertEquals("IDA", ida.path("sentido").asString());
        assertEquals("VUELTA", vuelta.path("sentido").asString());
        var vehiculos = get("/vehiculos?q=00", 200).path("items");
        assertEquals(2, vehiculos.size());
        assertEquals("001", vehiculos.get(0).path("numeroInterno").asString());
        long relojId = ida.path("puntoControlId").asLong();

        post("/planillas", Map.of("puntoControlId", 999999), null, 403);
        var planilla = post("/planillas", Map.of("puntoControlId", relojId), null, 201);
        long planillaId = planilla.path("id").asLong();
        assertEquals(0, get("/planillas/" + planillaId + "/resumen", 200).path("grupos").size());
        post("/planillas", Map.of("puntoControlId", relojId), null, 409);
        assertEquals(1, get("/planillas", 200).path("totalElements").asInt());

        reloj.instante.set(Instant.parse("2026-12-03T12:00:01Z"));
        var paso1 = registro(UUID.randomUUID(), planillaId, ida, vehiculos.get(0));
        var primero = post("/pasos", paso1, UUID.randomUUID(), 201);
        assertEquals("SIN_REFERENCIA", primero.path("estadoIntervalo").asString());

        reloj.instante.set(Instant.parse("2026-12-03T12:03:00Z"));
        var otroSentido = post("/pasos", registro(UUID.randomUUID(), planillaId, vuelta, vehiculos.get(1)),
                UUID.randomUUID(), 201);
        assertEquals("SIN_REFERENCIA", otroSentido.path("estadoIntervalo").asString());
        assertEquals(480, otroSentido.path("intervaloObjetivoSegundos").asInt());

        reloj.instante.set(Instant.parse("2026-12-03T12:04:01Z"));
        var paso2 = registro(UUID.randomUUID(), planillaId, ida, vehiculos.get(1));
        UUID operacion = UUID.randomUUID();
        var segundo = post("/pasos", paso2, operacion, 201);
        assertEquals(240, segundo.path("intervaloRealSegundos").asInt());
        assertEquals(240, segundo.path("intervaloObjetivoSegundos").asInt());
        assertEquals("BIEN", segundo.path("estadoIntervalo").asString());
        assertEquals(segundo, post("/pasos", paso2, operacion, 200));
        assertEquals(segundo, post("/pasos", paso2, UUID.randomUUID(), 200));
        var incompatible = registro(UUID.fromString(segundo.path("id").asString()), planillaId, ida, vehiculos.get(0));
        post("/pasos", incompatible, operacion, 409);
        post("/pasos", incompatible, UUID.randomUUID(), 409);
        assertEquals(segundo, get("/pasos/" + segundo.path("id").asString(), 200));
        assertEquals(3, get("/pasos?planillaId=" + planillaId, 200).path("totalElements").asInt());

        long vehiculoAjeno = jdbc.sql("""
                WITH otra AS (INSERT INTO empresa (nombre) VALUES ('Otra DEMO') RETURNING id)
                INSERT INTO vehiculo (empresa_id, placa, numero_interno)
                SELECT id, 'OTRO001', '001' FROM otra RETURNING id
                """).query(Long.class).single();
        post("/pasos", Map.of("id", UUID.randomUUID(), "planillaId", planillaId,
                "rutaPuntoControlId", ida.path("id").asLong(), "vehiculoId", vehiculoAjeno, "origen", "MANUAL"),
                UUID.randomUUID(), 400);
        assertEquals(0, get("/vehiculos?q=OTRO", 200).path("totalElements").asInt());

        reloj.instante.set(Instant.parse("2026-12-03T12:08:01Z"));
        UUID posterior = UUID.fromString("ffffffff-ffff-4fff-8fff-ffffffffffff");
        var cargaPosterior = registro(posterior, planillaId, ida, vehiculos.get(0));
        UUID operacionPosterior = UUID.randomUUID();
        var original = post("/pasos", cargaPosterior, operacionPosterior, 201);
        assertEquals("BIEN", original.path("estadoIntervalo").asString());
        UUID anterior = UUID.fromString("00000000-0000-4000-8000-000000000001");
        var cargaAnterior = registro(anterior, planillaId, ida, vehiculos.get(1));
        UUID operacionAnterior = UUID.randomUUID();
        var solicitud = solicitudPost("/pasos", cargaAnterior, operacionAnterior);
        var primera = cliente.sendAsync(solicitud, HttpResponse.BodyHandlers.ofString());
        var segunda = cliente.sendAsync(solicitud, HttpResponse.BodyHandlers.ofString());
        CompletableFuture.allOf(primera, segunda).join();
        assertEquals(List.of(200, 201),
                List.of(primera.join().statusCode(), segunda.join().statusCode()).stream().sorted().toList(),
                () -> primera.join().body() + " / " + segunda.join().body());
        var recalculado = get("/pasos/" + posterior, 200);
        assertEquals(0, recalculado.path("intervaloRealSegundos").asInt());
        assertEquals("MUY_JUNTO", recalculado.path("estadoIntervalo").asString());
        assertEquals(1, recalculado.path("version").asInt());
        assertEquals(original, post("/pasos", cargaPosterior, operacionPosterior, 200));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM auditoria_paso WHERE paso_id = :id AND tipo = 'RECALCULO'")
                .param("id", posterior).query(Long.class).single());
        assertEquals(5, get("/pasos?planillaId=" + planillaId, 200).path("totalElements").asInt());

        var historialIda = get("/pasos?planillaId=" + planillaId + "&rutaPuntoControlId=" + ida.path("id").asLong(), 200);
        assertEquals(4, historialIda.path("totalElements").asInt());
        assertEquals("001", historialIda.path("items").get(0).path("numeroInterno").asString());
        var estado = get("/ruta-puntos-control/" + ida.path("id").asLong() + "/estado", 200);
        assertEquals(240, estado.path("intervaloObjetivoSegundos").asInt());
        assertEquals("2026-12-03T12:08:01Z", estado.path("ultimoPaso").asString());
        get("/ruta-puntos-control/999999/estado", 403);
        var resumen = get("/planillas/" + planillaId + "/resumen", 200);
        assertEquals(5, resumen.path("totalPasosValidos").asInt());
        assertEquals(2, resumen.path("sinReferencia").asInt());
        assertEquals(1, resumen.path("muyJuntos").asInt());
        double promedioIda = resumen.path("grupos").valueStream().filter(grupo -> grupo.path("sentido").asString().equals("IDA"))
                .findFirst().orElseThrow().path("intervaloPromedioSegundos").asDouble();
        assertEquals(160.0, promedioIda);
        verificarCambiosDePaso(planillaId, vuelta, vehiculos.get(0), segundo, otroSentido, anterior, posterior);
        assertEquals(segundo, post("/pasos", paso2, UUID.randomUUID(), 200));
        post("/planillas/" + planillaId + "/cierre", Map.of("version", 999), null, 409);
        var cierre = post("/planillas/" + planillaId + "/cierre", Map.of("version", 0), null, 200);
        assertEquals("CERRADA", cierre.path("estado").asString());
        assertEquals(cierre, post("/planillas/" + planillaId + "/cierre", Map.of("version", 0), null, 200));
        post("/pasos", registro(UUID.randomUUID(), planillaId, ida, vehiculos.get(0)), UUID.randomUUID(), 409);
        post("/pasos/" + posterior + "/anulaciones", Map.of("motivo", "Turno cerrado", "version", 2), UUID.randomUUID(), 409);
        assertEquals(0, get("/planillas", 200).path("totalElements").asInt());
        assertEquals(1, get("/planillas?estado=CERRADA&puntoControlId=" + relojId, 200).path("totalElements").asInt());
    }

    private void verificarCambiosDePaso(long planillaId, JsonNode vuelta, JsonNode vehiculo,
                                       JsonNode segundo, JsonNode otroSentido, UUID anterior, UUID posterior) throws Exception {
        reloj.instante.set(Instant.parse("2026-12-03T12:10:01Z"));
        UUID nuevaVuelta = UUID.randomUUID();
        var siguiente = post("/pasos", registro(nuevaVuelta, planillaId, vuelta, vehiculo), UUID.randomUUID(), 201);
        assertEquals(421, siguiente.path("intervaloRealSegundos").asInt());
        String ruta = "/pasos/" + segundo.path("id").asString();
        String rutaOtro = "/pasos/" + otroSentido.path("id").asString();
        UUID clave = UUID.randomUUID();
        var cambio = Map.of("rutaPuntoControlId", vuelta.path("id").asLong(), "vehiculoId", vehiculo.path("id").asLong(),
                "motivo", "Se digitó el sentido y el vehículo equivocados", "version", 0);
        patch(ruta, Map.of("motivo", "", "version", 0), clave, 400);
        patch(ruta, Map.of("rutaPuntoControlId", 999999, "motivo", "Otro reloj", "version", 0), clave, 403);
        patch(ruta, Map.of("horaEvento", "2026-12-03T12:20:00Z", "motivo", "Hora futura", "version", 0), clave, 400);
        var solicitud = solicitudCambio("PATCH", ruta, cambio, clave);
        var primera = cliente.sendAsync(solicitud, HttpResponse.BodyHandlers.ofString());
        var segunda = cliente.sendAsync(solicitud, HttpResponse.BodyHandlers.ofString());
        CompletableFuture.allOf(primera, segunda).join();
        assertEquals(200, primera.join().statusCode(), () -> primera.join().body());
        assertEquals(200, segunda.join().statusCode(), () -> segunda.join().body());
        var movido = json.readTree(primera.join().body());
        assertEquals(movido, json.readTree(segunda.join().body()));
        assertEquals(vuelta.path("id").asLong(), movido.path("rutaPuntoControlId").asLong());
        assertEquals(vehiculo.path("id").asLong(), movido.path("vehiculoId").asLong());
        assertEquals(480, movido.path("intervaloObjetivoSegundos").asInt());
        assertEquals(61, movido.path("intervaloRealSegundos").asInt());
        assertEquals(480, get("/pasos/" + anterior, 200).path("intervaloRealSegundos").asInt());
        assertEquals(360, get("/pasos/" + nuevaVuelta, 200).path("intervaloRealSegundos").asInt());
        assertEquals(movido, patch(ruta, cambio, clave, 200));
        assertEquals("UUID_CONFLICT", patch(ruta, Map.of("motivo", "Otra carga", "version", 0), clave, 409).path("code").asString());
        assertEquals("VERSION_CONFLICT", patch(ruta, cambio, UUID.randomUUID(), 409).path("code").asString());

        var ajuste = patch("/pasos/" + posterior, Map.of("horaEvento", "2026-12-03T07:09:01-05:00",
                "motivo", "Hora incorrecta", "version", 1), UUID.randomUUID(), 200);
        assertEquals("2026-12-03T12:09:01Z", ajuste.path("horaEvento").asString());
        assertEquals(60, ajuste.path("intervaloRealSegundos").asInt());

        UUID operacionAnular = UUID.randomUUID();
        var motivo = Map.of("motivo", "Paso duplicado", "version", 0);
        var anulado = post(rutaOtro + "/anulaciones", motivo, operacionAnular, 200);
        assertEquals("ANULADO", anulado.path("estado").asString());
        assertEquals(anulado, post(rutaOtro + "/anulaciones", motivo, operacionAnular, 200));
        post(rutaOtro + "/anulaciones", Map.of("motivo", "Ya anulado", "version", 1), UUID.randomUUID(), 409);
        var sinReferencia = get(ruta, 200);
        assertTrue(sinReferencia.path("intervaloRealSegundos").isNull());
        assertEquals("SIN_REFERENCIA", sinReferencia.path("estadoIntervalo").asString());
        assertEquals(2, sinReferencia.path("version").asInt());
        var resumen = get("/planillas/" + planillaId + "/resumen", 200);
        assertEquals(5, resumen.path("totalPasosValidos").asInt());
        assertEquals(1, resumen.path("anulados").asInt());
        get(ruta + "/auditoria", 403);

        post("/auth/login", Map.of("username", "admin.demo", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        // El administrador de la empresa puede consultar la operación del planillero (solo lectura).
        get("/planillas/" + planillaId, 200);
        get("/planillas/" + planillaId + "/resumen", 200);
        get("/pasos?planillaId=" + planillaId, 200);
        get(ruta, 200);
        var eventos = get(ruta + "/auditoria?size=1", 200);
        assertEquals(2, eventos.path("totalElements").asInt());
        assertEquals("RECALCULO", eventos.path("items").get(0).path("tipo").asString());
        var correccion = get(ruta + "/auditoria?size=1&page=1", 200).path("items").get(0);
        assertEquals("CORRECCION", correccion.path("tipo").asString());
        assertEquals(cambio.get("motivo"), correccion.path("motivo").asString());
        assertEquals("planillero.demo", correccion.path("username").asString());
        assertEquals(segundo.path("rutaPuntoControlId").asLong(), correccion.path("datosAntes").path("ruta_punto_control_id").asLong());
        assertEquals(vuelta.path("id").asLong(), correccion.path("datosDespues").path("ruta_punto_control_id").asLong());
        var eventoAnulacion = get(rutaOtro + "/auditoria", 200).path("items").get(0);
        assertEquals("ANULACION", eventoAnulacion.path("tipo").asString());
        assertEquals("ANULADO", eventoAnulacion.path("datosDespues").path("estado").asString());
        patch(ruta, cambio, UUID.randomUUID(), 403);

        jdbc.sql("""
                WITH otra AS (INSERT INTO empresa (nombre) VALUES ('Empresa ajena de auditoría') RETURNING id)
                INSERT INTO usuario (empresa_id, username, password_hash, rol)
                SELECT otra.id, 'admin.auditoria.ajena', u.password_hash, u.rol FROM otra CROSS JOIN usuario u
                WHERE u.username = 'admin.demo'
                """).update();
        post("/auth/login", Map.of("username", "admin.auditoria.ajena", "password", "pruebas-admin-123"), null, 200);
        actualizarCsrf();
        get(ruta + "/auditoria", 404);
        get("/planillas/" + planillaId + "/resumen", 404);
        post("/auth/login", Map.of("username", "planillero.demo", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();
    }

    private Map<String, Object> registro(UUID id, long planilla, JsonNode vinculo, JsonNode vehiculo) {
        return Map.of("id", id, "planillaId", planilla, "rutaPuntoControlId", vinculo.path("id").asLong(),
                "vehiculoId", vehiculo.path("id").asLong(), "origen", "MANUAL");
    }

    private void actualizarCsrf() throws Exception {
        var token = get("/auth/csrf", 200);
        nombreCsrf = token.path("headerName").asString();
        csrf = token.path("token").asString();
    }

    private JsonNode get(String ruta, int estado) throws Exception {
        return enviar(HttpRequest.newBuilder(uri(ruta)).GET().build(), estado);
    }

    private JsonNode post(String ruta, Object datos, UUID operacion, int estado) throws Exception {
        return enviar(solicitudPost(ruta, datos, operacion), estado);
    }

    private JsonNode patch(String ruta, Object datos, int estado) throws Exception {
        return enviarCambio("PATCH", ruta, datos, estado);
    }

    private JsonNode patch(String ruta, Object datos, UUID operacion, int estado) throws Exception {
        return enviar(solicitudCambio("PATCH", ruta, datos, operacion), estado);
    }

    private JsonNode enviarCambio(String metodo, String ruta, Object datos, int estado) throws Exception {
        return enviar(solicitudCambio(metodo, ruta, datos, null), estado);
    }

    private HttpRequest solicitudPost(String ruta, Object datos, UUID operacion) {
        return solicitudCambio("POST", ruta, datos, operacion);
    }

    private HttpRequest solicitudCambio(String metodo, String ruta, Object datos, UUID operacion) {
        var solicitud = HttpRequest.newBuilder(uri(ruta)).header("Content-Type", "application/json")
                .header(nombreCsrf, csrf).method(metodo, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(datos)));
        if (operacion != null) {
            solicitud.header("Idempotency-Key", operacion.toString());
        }
        return solicitud.build();
    }

    private JsonNode enviar(HttpRequest solicitud, int esperado) throws Exception {
        var respuesta = cliente.send(solicitud, HttpResponse.BodyHandlers.ofString());
        assertEquals(esperado, respuesta.statusCode(), () -> solicitud.uri() + " " + respuesta.body());
        return json.readTree(respuesta.body());
    }

    private URI uri(String ruta) {
        return URI.create("http://localhost:" + puerto + "/api/v1" + ruta);
    }

    @TestConfiguration
    static class Configuracion {
        @Bean
        @Primary
        RelojPrueba relojPrueba() {
            return new RelojPrueba();
        }
    }

    static class RelojPrueba extends Clock {
        final AtomicReference<Instant> instante = new AtomicReference<>(Instant.parse("2026-12-03T12:00:00Z"));

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }

        @Override
        public Instant instant() {
            return instante.get();
        }
    }
}
