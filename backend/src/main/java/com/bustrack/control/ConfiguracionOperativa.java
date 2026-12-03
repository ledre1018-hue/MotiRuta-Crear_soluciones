package com.bustrack.control;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.shared.ErrorApi;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class ConfiguracionOperativa {
    private static final String OBJETIVO = """
            id, ruta_sentido_id, ruta_punto_control_id, segundo_inicio, segundo_fin, vigencia_desde,
            vigencia_hasta, intervalo_seg, velocidad_kmh, umbral_inferior, umbral_superior, version
            """;
    private static final String ASIGNACION = "a.id, a.usuario_id, a.ruta_punto_control_id, a.desde, a.hasta, a.version";
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private final JdbcClient jdbc;
    private final RedOperativa red;
    private final Clock reloj;

    ConfiguracionOperativa(JdbcClient jdbc, RedOperativa red, Clock reloj) {
        this.jdbc = jdbc;
        this.red = red;
        this.reloj = reloj;
    }

    List<Planillero> planilleros(Identidad usuario) {
        return jdbc.sql("""
                SELECT id, username FROM usuario WHERE empresa_id = :empresa AND rol = 'PLANILLERO' AND activo
                ORDER BY username
                """).param("empresa", usuario.empresaId()).query(Planillero.class).list();
    }

    List<Objetivo> objetivos(Identidad usuario, long sentidoId) {
        red.exigirSentido(usuario, sentidoId);
        return jdbc.sql("SELECT " + OBJETIVO + """
                FROM config_intervalo WHERE ruta_sentido_id = :sentido
                ORDER BY vigencia_desde DESC, segundo_inicio, id
                """).param("sentido", sentidoId).query(Objetivo.class).list();
    }

    Objetivo crearObjetivo(Identidad usuario, long sentidoId, ConfiguracionController.DatosObjetivo datos) {
        validarObjetivo(usuario, sentidoId, datos);
        exigirFechaNueva(datos.vigenciaDesde(), LocalDate.now(reloj.withZone(BOGOTA)));
        return sinSolapamiento(() -> datosObjetivo(jdbc.sql("""
                INSERT INTO config_intervalo (
                    ruta_sentido_id, ruta_punto_control_id, segundo_inicio, segundo_fin, vigencia_desde,
                    vigencia_hasta, intervalo_seg, velocidad_kmh, umbral_inferior, umbral_superior)
                VALUES (:sentido, :vinculo, :inicio, :fin, :desde, :hasta, :intervalo, :velocidad, :inferior, :superior)
                RETURNING
                """ + OBJETIVO), sentidoId, datos).query(Objetivo.class).single(),
                "Ya existe un objetivo solapado para ese alcance, fecha y franja.");
    }

    Objetivo actualizarObjetivo(Identidad usuario, long sentidoId, long id, ConfiguracionController.DatosObjetivo datos) {
        validarObjetivo(usuario, sentidoId, datos);
        var anterior = jdbc.sql("SELECT " + OBJETIVO + " FROM config_intervalo WHERE id = :id AND ruta_sentido_id = :sentido")
                .param("id", id).param("sentido", sentidoId).query(Objetivo.class).optional().orElseThrow(this::noEncontrado);
        if (datos.version() == null) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VERSION_REQUERIDA", "Indica la versión del objetivo.");
        }
        if (datos.version() != anterior.version()) throw conflictoVersion();
        var hoy = LocalDate.now(reloj.withZone(BOGOTA));
        if (!anterior.vigenciaDesde().isAfter(hoy)) {
            return cerrarVigencia(anterior, datos, hoy);
        }
        exigirFechaNueva(datos.vigenciaDesde(), hoy);
        return sinSolapamiento(() -> datosObjetivo(jdbc.sql("""
                UPDATE config_intervalo SET ruta_punto_control_id = :vinculo, segundo_inicio = :inicio,
                    segundo_fin = :fin, vigencia_desde = :desde, vigencia_hasta = :hasta, intervalo_seg = :intervalo,
                    velocidad_kmh = :velocidad, umbral_inferior = :inferior, umbral_superior = :superior, version = version + 1
                WHERE id = :id AND ruta_sentido_id = :sentido AND version = :version
                RETURNING
                """ + OBJETIVO), sentidoId, datos).param("id", id).param("version", datos.version())
                .query(Objetivo.class).optional().orElseThrow(this::conflictoVersion),
                "Ya existe un objetivo solapado para ese alcance, fecha y franja.");
    }

    private Objetivo cerrarVigencia(Objetivo anterior, ConfiguracionController.DatosObjetivo datos, LocalDate hoy) {
        var hasta = datos.vigenciaHasta();
        if (hasta == null || !hasta.isAfter(hoy)
                || (anterior.vigenciaHasta() != null && hasta.isAfter(anterior.vigenciaHasta()))
                || !datos.vigenciaDesde().equals(anterior.vigenciaDesde())
                || !Objects.equals(datos.rutaPuntoControlId(), anterior.rutaPuntoControlId())
                || datos.segundoInicio() != anterior.segundoInicio() || datos.segundoFin() != anterior.segundoFin()
                || datos.intervaloSeg() != anterior.intervaloSeg()
                || !mismoDecimal(datos.velocidadKmh(), anterior.velocidadKmh())
                || !mismoDecimal(inferior(datos), anterior.umbralInferior())
                || !mismoDecimal(superior(datos), anterior.umbralSuperior())) {
            throw objetivoHistorico();
        }
        return jdbc.sql("""
                UPDATE config_intervalo SET vigencia_hasta = :hasta, version = version + 1
                WHERE id = :id AND version = :version
                RETURNING
                """ + OBJETIVO).param("hasta", hasta).param("id", anterior.id()).param("version", anterior.version())
                .query(Objetivo.class).optional().orElseThrow(this::conflictoVersion);
    }

    private boolean mismoDecimal(BigDecimal primero, BigDecimal segundo) {
        return primero == null ? segundo == null : segundo != null && primero.compareTo(segundo) == 0;
    }

    private void exigirFechaNueva(LocalDate desde, LocalDate hoy) {
        if (desde.isBefore(hoy)) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VIGENCIA_RETROACTIVA", "La nueva vigencia debe empezar hoy o después.");
        }
    }

    private void validarObjetivo(Identidad usuario, long sentidoId, ConfiguracionController.DatosObjetivo datos) {
        red.exigirSentido(usuario, sentidoId);
        if (datos.segundoFin() <= datos.segundoInicio()
                || (datos.vigenciaHasta() != null && !datos.vigenciaHasta().isAfter(datos.vigenciaDesde()))) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VIGENCIA_INVALIDA",
                    "El fin de la franja y el fin de la vigencia deben ser posteriores a sus inicios.");
        }
        if (datos.rutaPuntoControlId() != null
                && red.exigirVinculo(usuario, datos.rutaPuntoControlId()).rutaSentidoId() != sentidoId) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "ALCANCE_INVALIDO", "El punto debe pertenecer al sentido.");
        }
    }

    private JdbcClient.StatementSpec datosObjetivo(JdbcClient.StatementSpec consulta, long sentidoId,
                                                   ConfiguracionController.DatosObjetivo datos) {
        return consulta.param("sentido", sentidoId).param("vinculo", datos.rutaPuntoControlId())
                .param("inicio", datos.segundoInicio()).param("fin", datos.segundoFin())
                .param("desde", datos.vigenciaDesde()).param("hasta", datos.vigenciaHasta())
                .param("intervalo", datos.intervaloSeg()).param("velocidad", datos.velocidadKmh())
                .param("inferior", inferior(datos)).param("superior", superior(datos));
    }

    private BigDecimal inferior(ConfiguracionController.DatosObjetivo datos) {
        return datos.umbralInferior() == null ? new BigDecimal("0.5") : datos.umbralInferior();
    }

    private BigDecimal superior(ConfiguracionController.DatosObjetivo datos) {
        return datos.umbralSuperior() == null ? new BigDecimal("1.5") : datos.umbralSuperior();
    }

    List<Asignacion> asignaciones(Identidad usuario, long vinculoId) {
        red.exigirVinculo(usuario, vinculoId);
        return jdbc.sql("SELECT " + ASIGNACION + """
                , u.username FROM asignacion_planillero a JOIN usuario u ON u.id = a.usuario_id
                WHERE a.ruta_punto_control_id = :vinculo AND u.empresa_id = :empresa
                ORDER BY a.desde DESC, a.id
                """).param("vinculo", vinculoId).param("empresa", usuario.empresaId()).query(Asignacion.class).list();
    }

    Asignacion crearAsignacion(Identidad usuario, long vinculoId, ConfiguracionController.NuevaAsignacion datos) {
        red.exigirVinculo(usuario, vinculoId);
        return sinSolapamiento(() -> vigencia(jdbc.sql("""
                INSERT INTO asignacion_planillero AS a (usuario_id, ruta_punto_control_id, desde, hasta)
                SELECT id, :vinculo, :desde, :hasta FROM usuario
                WHERE id = :usuario AND empresa_id = :empresa AND rol = 'PLANILLERO' AND activo
                RETURNING
                """ + ASIGNACION + ", (SELECT username FROM usuario WHERE id = a.usuario_id) AS username"),
                datos.desde(), datos.hasta()).param("vinculo", vinculoId).param("usuario", datos.usuarioId())
                .param("empresa", usuario.empresaId()).query(Asignacion.class).optional().orElseThrow(() ->
                        new ErrorApi(HttpStatus.NOT_FOUND, "PLANILLERO_NO_ENCONTRADO", "No se encontró un planillero activo de la empresa.")),
                "Ese planillero ya tiene una asignación solapada para el vínculo.");
    }

    Asignacion actualizarAsignacion(Identidad usuario, long vinculoId, long id,
                                    ConfiguracionController.DatosAsignacion datos) {
        red.exigirVinculo(usuario, vinculoId);
        jdbc.sql("""
                SELECT a.id FROM asignacion_planillero a JOIN usuario u ON u.id = a.usuario_id
                WHERE a.id = :id AND a.ruta_punto_control_id = :vinculo AND u.empresa_id = :empresa
                """).param("id", id).param("vinculo", vinculoId).param("empresa", usuario.empresaId())
                .query(Long.class).optional().orElseThrow(this::noEncontrado);
        return sinSolapamiento(() -> vigencia(jdbc.sql("""
                UPDATE asignacion_planillero a SET desde = :desde, hasta = :hasta, version = a.version + 1
                FROM usuario u WHERE a.id = :id AND a.ruta_punto_control_id = :vinculo
                    AND u.id = a.usuario_id AND u.empresa_id = :empresa AND a.version = :version
                RETURNING
                """ + ASIGNACION + ", u.username"), datos.desde(), datos.hasta()).param("id", id)
                .param("vinculo", vinculoId).param("empresa", usuario.empresaId()).param("version", datos.version())
                .query(Asignacion.class).optional().orElseThrow(this::conflictoVersion),
                "Ese planillero ya tiene una asignación solapada para el vínculo.");
    }

    private JdbcClient.StatementSpec vigencia(JdbcClient.StatementSpec consulta, OffsetDateTime desde, OffsetDateTime hasta) {
        var inicio = desde.truncatedTo(ChronoUnit.MICROS);
        var fin = hasta == null ? null : hasta.truncatedTo(ChronoUnit.MICROS);
        if (fin != null && !fin.isAfter(inicio)) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VIGENCIA_INVALIDA", "La asignación debe terminar después de su inicio.");
        }
        return consulta.param("desde", inicio).param("hasta", fin);
    }

    private <T> T sinSolapamiento(Supplier<T> operacion, String detalle) {
        try {
            return operacion.get();
        } catch (DataIntegrityViolationException error) {
            if (error.getMostSpecificCause() instanceof SQLException sql && "23P01".equals(sql.getSQLState())) {
                throw new ErrorApi(HttpStatus.CONFLICT, "VIGENCIA_SOLAPADA", detalle);
            }
            throw error;
        }
    }

    private ErrorApi conflictoVersion() {
        return new ErrorApi(HttpStatus.CONFLICT, "VERSION_CONFLICT", "El registro cambió. Actualiza la configuración.");
    }

    private ErrorApi objetivoHistorico() {
        return new ErrorApi(HttpStatus.CONFLICT, "OBJETIVO_HISTORICO",
                "Los objetivos que ya entraron en vigencia solo se pueden acortar a partir de mañana.");
    }

    private ErrorApi noEncontrado() {
        return new ErrorApi(HttpStatus.NOT_FOUND, "CONFIGURACION_NO_ENCONTRADA", "No se encontró el registro en ese alcance.");
    }

    record Objetivo(long id, long rutaSentidoId, Long rutaPuntoControlId, int segundoInicio, int segundoFin,
                    LocalDate vigenciaDesde, LocalDate vigenciaHasta, int intervaloSeg, BigDecimal velocidadKmh,
                    BigDecimal umbralInferior, BigDecimal umbralSuperior, long version) {}
    record Planillero(long id, String username) {}
    record Asignacion(long id, long usuarioId, long rutaPuntoControlId, OffsetDateTime desde, OffsetDateTime hasta,
                      long version, String username) {}
}
