package com.bustrack.paso;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.control.ServiciosAsignados;
import com.bustrack.planilla.Planillas;
import com.bustrack.shared.ErrorApi;
import com.bustrack.shared.Pagina;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
class Pasos {
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final String CAMPOS = """
            p.id, p.planilla_id, p.ruta_punto_control_id, p.vehiculo_id, NULL::bigint AS viaje_id,
            p.hora_evento, p.hora_recepcion,
            p.intervalo_real_seg AS intervalo_real_segundos, p.objetivo_seg AS intervalo_objetivo_segundos,
            p.estado_intervalo, p.estado, p.version
            """;

    private final JdbcClient jdbc;
    private final Planillas planillas;
    private final ServiciosAsignados servicios;
    private final Clock reloj;
    private final ObjectMapper json;

    Pasos(JdbcClient jdbc, Planillas planillas, ServiciosAsignados servicios, Clock reloj, ObjectMapper json) {
        this.jdbc = jdbc;
        this.planillas = planillas;
        this.servicios = servicios;
        this.reloj = reloj;
        this.json = json;
    }

    @Transactional
    Resultado registrar(Identidad usuario, UUID operacion, RegistroPaso datos) {
        usuario.exigirPlanillero();
        bloquearUuid(1, operacion);
        bloquearUuid(2, datos.id());
        var planilla = planillas.propia(usuario, datos.planillaId(), true);
        servicios.exigirVinculo(usuario, datos.rutaPuntoControlId(), planilla.puntoControlId(), OffsetDateTime.now(reloj));
        String hash = huella(datos);

        var porOperacion = jdbc.sql("""
                SELECT usuario_id, hash_payload, resultado::text FROM operacion_sync WHERE id = :id
                """).param("id", operacion).query(Reintento.class).optional();
        if (porOperacion.isPresent()) {
            return restaurar(usuario, hash, porOperacion.get());
        }
        var porPaso = jdbc.sql("""
                SELECT usuario_id, hash_payload, resultado::text FROM operacion_sync WHERE paso_id = :id
                ORDER BY fecha_recepcion, id LIMIT 1
                """).param("id", datos.id()).query(Reintento.class).optional();
        if (porPaso.isPresent()) {
            var resultado = restaurar(usuario, hash, porPaso.get());
            guardarOperacion(usuario, operacion, hash, resultado.paso(), OffsetDateTime.now(reloj));
            return resultado;
        }
        if (!planilla.estado().equals("ABIERTA")) {
            throw new ErrorApi(HttpStatus.CONFLICT, "PLANILLA_CERRADA", "La planilla está cerrada.");
        }
        var vehiculo = jdbc.sql("""
                SELECT id FROM vehiculo WHERE id = :id AND empresa_id = :empresa AND activo
                FOR SHARE
                """).param("id", datos.vehiculoId()).param("empresa", usuario.empresaId())
                .query(Long.class).optional();
        if (vehiculo.isEmpty()) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VEHICULO_INCOMPATIBLE",
                    "Seleccione un vehículo activo de su empresa.");
        }
        jdbc.sql("SELECT id FROM ruta_punto_control WHERE id = :id FOR UPDATE")
                .param("id", datos.rutaPuntoControlId()).query(Long.class).single();
        var ahora = OffsetDateTime.now(reloj).truncatedTo(ChronoUnit.MICROS);
        var vinculo = servicios.exigirVinculo(usuario, datos.rutaPuntoControlId(), planilla.puntoControlId(), ahora);
        if (ahora.isBefore(planilla.apertura())) {
            throw new ErrorApi(HttpStatus.CONFLICT, "HORA_FUERA_DE_TURNO",
                    "La hora del servidor es anterior a la apertura de la planilla.");
        }
        var config = objetivo(vinculo, ahora);
        var anterior = jdbc.sql("""
                SELECT hora_evento FROM paso WHERE ruta_punto_control_id = :vinculo AND estado = 'VALIDO'
                  AND (hora_evento, id) < (:hora, :id)
                ORDER BY hora_evento DESC, id DESC LIMIT 1
                """).param("vinculo", vinculo.id()).param("hora", ahora).param("id", datos.id())
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class)).optional();
        Duration intervalo = anterior.map(hora -> Duration.between(hora, ahora)).orElse(null);
        var paso = insertar(usuario, datos, ahora, config, intervalo);
        recalcularSucesor(usuario, paso);
        guardarOperacion(usuario, operacion, hash, paso, ahora);
        return new Resultado(paso, true);
    }

    Paso consultar(Identidad usuario, UUID id) {
        return jdbc.sql("SELECT " + CAMPOS + """
                 FROM paso p WHERE p.id = :id AND p.usuario_id = :usuario
                """).param("id", id).param("usuario", usuario.id()).query(Paso.class).optional()
                .orElseThrow(() -> new ErrorApi(HttpStatus.NOT_FOUND, "PASO_NO_ENCONTRADO", "No se encontró el paso."));
    }

    Pagina<PasoListado> listar(Identidad usuario, long planillaId, Long vinculo, int page, int size) {
        planillas.propia(usuario, planillaId, false);
        int offset = Pagina.desplazamiento(page, size);
        String filtro = " WHERE p.planilla_id = :planilla AND (CAST(:vinculo AS bigint) IS NULL OR p.ruta_punto_control_id = :vinculo)";
        var items = jdbc.sql("SELECT " + CAMPOS + """
                , v.placa, v.numero_interno FROM paso p JOIN vehiculo v ON v.id = p.vehiculo_id
                """ + filtro + " ORDER BY p.hora_evento DESC, p.id DESC LIMIT :size OFFSET :offset")
                .param("planilla", planillaId).param("vinculo", vinculo).param("size", size).param("offset", offset)
                .query(PasoListado.class).list();
        long total = jdbc.sql("SELECT count(*) FROM paso p" + filtro)
                .param("planilla", planillaId).param("vinculo", vinculo).query(Long.class).single();
        return new Pagina<>(items, page, size, total);
    }

    EstadoVinculo estadoVinculo(Identidad usuario, long id) {
        usuario.exigirPlanillero();
        var ahora = OffsetDateTime.now(reloj);
        var vinculo = servicios.exigirVinculo(usuario, id, null, ahora);
        var objetivo = objetivo(vinculo, ahora).objetivo();
        var ultimo = jdbc.sql("""
                SELECT hora_evento FROM paso WHERE ruta_punto_control_id = :vinculo AND estado = 'VALIDO'
                ORDER BY hora_evento DESC, id DESC LIMIT 1
                """).param("vinculo", vinculo.id()).query((rs, row) -> rs.getObject(1, OffsetDateTime.class))
                .optional().orElse(null);
        return new EstadoVinculo(ahora, ultimo, objetivo == null ? null : objetivo.segundos());
    }

    private Configuracion objetivo(ServiciosAsignados.Vinculo vinculo, OffsetDateTime ahora) {
        var local = ahora.atZoneSameInstant(BOGOTA);
        return jdbc.sql("""
                SELECT id, intervalo_seg, umbral_inferior, umbral_superior FROM config_intervalo
                WHERE ruta_sentido_id = :sentido
                  AND (ruta_punto_control_id IS NULL OR ruta_punto_control_id = :vinculo)
                  AND :fecha >= vigencia_desde AND (vigencia_hasta IS NULL OR :fecha < vigencia_hasta)
                  AND :segundo >= segundo_inicio AND :segundo < segundo_fin
                ORDER BY ruta_punto_control_id NULLS LAST LIMIT 1
                """).param("vinculo", vinculo.id()).param("sentido", vinculo.rutaSentidoId())
                .param("fecha", local.toLocalDate()).param("segundo", local.toLocalTime().toSecondOfDay())
                .query((rs, row) -> new Configuracion(rs.getLong("id"), new CalculadorIntervalo.Objetivo(
                        rs.getInt("intervalo_seg"), rs.getBigDecimal("umbral_inferior"), rs.getBigDecimal("umbral_superior"))))
                .optional().orElse(new Configuracion(null, null));
    }

    private Paso insertar(Identidad usuario, RegistroPaso datos, OffsetDateTime ahora,
                          Configuracion config, Duration intervalo) {
        var objetivo = config.objetivo();
        var estado = CalculadorIntervalo.clasificar(intervalo, objetivo);
        return jdbc.sql("""
                INSERT INTO paso AS p (id, planilla_id, ruta_punto_control_id, vehiculo_id, usuario_id,
                    hora_evento, hora_recepcion, origen, config_intervalo_id, intervalo_real_seg, objetivo_seg,
                    umbral_inferior, umbral_superior, estado_intervalo)
                VALUES (:id, :planilla, :vinculo, :vehiculo, :usuario, :hora, :hora, :origen,
                    :config, :real, :objetivo, :inferior, :superior, :estado)
                RETURNING
                """ + CAMPOS)
                .param("id", datos.id()).param("planilla", datos.planillaId())
                .param("vinculo", datos.rutaPuntoControlId()).param("vehiculo", datos.vehiculoId())
                .param("usuario", usuario.id()).param("hora", ahora).param("origen", datos.origen())
                .param("config", config.id()).param("real", intervalo == null ? null : intervalo.getSeconds())
                .param("objetivo", objetivo == null ? null : objetivo.segundos())
                .param("inferior", objetivo == null ? null : objetivo.inferior())
                .param("superior", objetivo == null ? null : objetivo.superior())
                .param("estado", estado.name()).query(Paso.class).single();
    }

    private void recalcularSucesor(Identidad usuario, Paso paso) {
        var siguiente = jdbc.sql("SELECT " + CAMPOS + """
                 , p.umbral_inferior, p.umbral_superior FROM paso p
                WHERE p.ruta_punto_control_id = :vinculo AND p.estado = 'VALIDO'
                  AND (p.hora_evento, p.id) > (:hora, :id)
                ORDER BY p.hora_evento, p.id LIMIT 1
                """).param("vinculo", paso.rutaPuntoControlId()).param("hora", paso.horaEvento()).param("id", paso.id())
                .query((rs, row) -> {
                    Integer objetivo = rs.getObject("intervalo_objetivo_segundos", Integer.class);
                    var snapshot = objetivo == null ? null : new CalculadorIntervalo.Objetivo(objetivo,
                            rs.getBigDecimal("umbral_inferior"), rs.getBigDecimal("umbral_superior"));
                    return new Sucesor(rs.getObject("id", UUID.class),
                            rs.getObject("hora_evento", OffsetDateTime.class),
                            rs.getObject("intervalo_real_segundos", Long.class),
                            EstadoIntervalo.valueOf(rs.getString("estado_intervalo")), snapshot);
                }).optional();
        if (siguiente.isEmpty()) {
            return;
        }
        var sucesor = siguiente.get();
        var real = Duration.between(paso.horaEvento(), sucesor.hora());
        var estado = CalculadorIntervalo.clasificar(real, sucesor.objetivo());
        if (Objects.equals(sucesor.real(), real.getSeconds()) && sucesor.estado() == estado) {
            return;
        }
        jdbc.sql("""
                WITH antes AS MATERIALIZED (SELECT p.* FROM paso p WHERE p.id = :id),
                despues AS (
                    UPDATE paso p SET intervalo_real_seg = :real, estado_intervalo = :estado, version = p.version + 1
                    FROM antes WHERE p.id = antes.id RETURNING p.*
                )
                INSERT INTO auditoria_paso (paso_id, usuario_id, tipo, motivo, datos_antes, datos_despues, fecha)
                SELECT antes.id, :usuario, 'RECALCULO', 'Cambió el paso anterior de la secuencia',
                       to_jsonb(antes), to_jsonb(despues), :fecha FROM antes JOIN despues USING (id)
                """).param("id", sucesor.id()).param("real", real.getSeconds()).param("estado", estado.name())
                .param("usuario", usuario.id()).param("fecha", paso.horaRecepcion()).update();
    }

    private void bloquearUuid(int ambito, UUID id) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:ambito, hashtext(:id))")
                .param("ambito", ambito).param("id", id.toString()).query((rs, row) -> true).single();
    }

    private Resultado restaurar(Identidad usuario, String hash, Reintento reintento) {
        if (reintento.usuarioId() != usuario.id() || !hash.equals(reintento.hashPayload())) {
            throw new ErrorApi(HttpStatus.CONFLICT, "UUID_CONFLICT", "El identificador ya está en uso.");
        }
        return new Resultado(json.readValue(reintento.resultado(), Paso.class), false);
    }

    private void guardarOperacion(Identidad usuario, UUID operacion, String hash, Paso paso, OffsetDateTime ahora) {
        jdbc.sql("""
                INSERT INTO operacion_sync (id, usuario_id, tipo, paso_id, hash_payload, resultado, fecha_recepcion)
                VALUES (:id, :usuario, 'REGISTRAR_PASO', :paso, :hash, CAST(:resultado AS jsonb), :fecha)
                """).param("id", operacion).param("usuario", usuario.id()).param("paso", paso.id())
                .param("hash", hash).param("resultado", json.writeValueAsString(paso)).param("fecha", ahora).update();
    }

    private String huella(RegistroPaso datos) {
        String carga = String.join("|", "REGISTRAR_PASO", datos.id().toString(), datos.planillaId().toString(),
                datos.rutaPuntoControlId().toString(), datos.vehiculoId().toString(), datos.origen());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(carga.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 no disponible", error);
        }
    }

    record Resultado(Paso paso, boolean creado) {}
    record EstadoVinculo(OffsetDateTime horaServidor, OffsetDateTime ultimoPaso, Integer intervaloObjetivoSegundos) {}
    record PasoListado(UUID id, long planillaId, long rutaPuntoControlId, long vehiculoId, Long viajeId,
                       OffsetDateTime horaEvento, OffsetDateTime horaRecepcion, Long intervaloRealSegundos,
                       Integer intervaloObjetivoSegundos, EstadoIntervalo estadoIntervalo, String estado, long version,
                       String placa, String numeroInterno) {}
    private record Reintento(long usuarioId, String hashPayload, String resultado) {}
    private record Configuracion(Long id, CalculadorIntervalo.Objetivo objetivo) {}
    private record Sucesor(UUID id, OffsetDateTime hora, Long real, EstadoIntervalo estado,
                           CalculadorIntervalo.Objetivo objetivo) {}
}
