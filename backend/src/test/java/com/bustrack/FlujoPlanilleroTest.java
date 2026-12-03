package com.bustrack;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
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
    void abrePlanillaRegistraDosPasosYDeduplicaReintentos() throws Exception {
        var inicio = cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, inicio.statusCode());
        assertTrue(inicio.body().contains("Planilla de pasos"));
        get("/auth/me", 401);
        actualizarCsrf();
        post("/auth/login", Map.of("username", "planillero.demo", "password", "contraseña-incorrecta"), null, 401);
        post("/auth/login", Map.of("username", "PLANILLERO.DEMO", "password", "pruebas-aisladas-123"), null, 200);
        actualizarCsrf();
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
        post("/planillas/" + planillaId + "/cierre", Map.of("version", 999), null, 409);
        var cierre = post("/planillas/" + planillaId + "/cierre", Map.of("version", 0), null, 200);
        assertEquals("CERRADA", cierre.path("estado").asString());
        assertEquals(cierre, post("/planillas/" + planillaId + "/cierre", Map.of("version", 0), null, 200));
        post("/pasos", registro(UUID.randomUUID(), planillaId, ida, vehiculos.get(0)), UUID.randomUUID(), 409);
        assertEquals(0, get("/planillas", 200).path("totalElements").asInt());
        assertEquals(1, get("/planillas?estado=CERRADA&puntoControlId=" + relojId, 200).path("totalElements").asInt());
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
        var solicitud = HttpRequest.newBuilder(uri(ruta)).header("Content-Type", "application/json")
                .header(nombreCsrf, csrf).method("PATCH", HttpRequest.BodyPublishers.ofString(json.writeValueAsString(datos)));
        return enviar(solicitud.build(), estado);
    }

    private HttpRequest solicitudPost(String ruta, Object datos, UUID operacion) {
        var solicitud = HttpRequest.newBuilder(uri(ruta)).header("Content-Type", "application/json")
                .header(nombreCsrf, csrf).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(datos)));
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
