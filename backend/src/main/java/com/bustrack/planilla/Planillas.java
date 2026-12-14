package com.bustrack.planilla;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.control.ServiciosAsignados;
import com.bustrack.shared.ErrorApi;
import com.bustrack.shared.Pagina;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Planillas {
    private final JdbcClient jdbc;
    private final ServiciosAsignados servicios;
    private final Clock reloj;

    Planillas(JdbcClient jdbc, ServiciosAsignados servicios, Clock reloj) {
        this.jdbc = jdbc;
        this.servicios = servicios;
        this.reloj = reloj;
    }

    Planilla abrir(Identidad usuario, long punto) {
        usuario.exigirPlanillero();
        var ahora = OffsetDateTime.now(reloj).truncatedTo(ChronoUnit.MICROS);
        servicios.exigirReloj(usuario, punto, ahora);
        return jdbc.sql("""
                INSERT INTO planilla (usuario_id, punto_control_id, apertura)
                VALUES (:usuario, :punto, :ahora)
                ON CONFLICT (usuario_id, punto_control_id) WHERE estado = 'ABIERTA' DO NOTHING
                RETURNING id, punto_control_id, apertura, cierre, estado, version
                """).param("usuario", usuario.id()).param("punto", punto).param("ahora", ahora)
                .query(Planilla.class).optional()
                .orElseThrow(() -> new ErrorApi(HttpStatus.CONFLICT, "PLANILLA_ABIERTA",
                        "Ya tiene una planilla abierta para este reloj."));
    }

    /**
     * Lectura por propietario o, para ADMIN_EMPRESA, por cualquier planilla de su empresa.
     * Las escrituras siguen usando propia() (solo el propietario planillero).
     */
    public Planilla lectura(Identidad usuario, long id) {
        return jdbc.sql("""
                SELECT pl.id, pl.punto_control_id, pl.apertura, pl.cierre, pl.estado, pl.version
                FROM planilla pl JOIN usuario titular ON titular.id = pl.usuario_id
                WHERE pl.id = :id AND (pl.usuario_id = :usuario
                    OR (:administrador AND titular.empresa_id = :empresa))
                """).param("id", id).param("usuario", usuario.id())
                .param("administrador", usuario.rol().equals("ADMIN_EMPRESA"))
                .param("empresa", usuario.empresaId())
                .query(Planilla.class).optional()
                .orElseThrow(() -> new ErrorApi(HttpStatus.NOT_FOUND, "PLANILLA_NO_ENCONTRADA",
                        "No se encontró la planilla."));
    }

    public Planilla propia(Identidad usuario, long id, boolean bloquear) {
        return jdbc.sql("""
                SELECT id, punto_control_id, apertura, cierre, estado, version
                FROM planilla WHERE id = :id AND usuario_id = :usuario
                """ + (bloquear ? " FOR UPDATE" : ""))
                .param("id", id).param("usuario", usuario.id()).query(Planilla.class).optional()
                .orElseThrow(() -> new ErrorApi(HttpStatus.NOT_FOUND, "PLANILLA_NO_ENCONTRADA",
                        "No se encontró la planilla."));
    }

    Pagina<Planilla> listar(Identidad usuario, Estado estado, Long punto, int page, int size) {
        int offset = Pagina.desplazamiento(page, size);
        String filtro = """
                 FROM planilla pl JOIN usuario titular ON titular.id = pl.usuario_id
                WHERE (pl.usuario_id = :usuario OR (:administrador AND titular.empresa_id = :empresa))
                    AND pl.estado = :estado
                    AND (CAST(:punto AS bigint) IS NULL OR pl.punto_control_id = :punto)
                """;
        boolean administrador = usuario.rol().equals("ADMIN_EMPRESA");
        var items = jdbc.sql("SELECT pl.id, pl.punto_control_id, pl.apertura, pl.cierre, pl.estado, pl.version" + filtro
                        + " ORDER BY pl.id DESC LIMIT :size OFFSET :offset")
                .param("usuario", usuario.id()).param("administrador", administrador).param("empresa", usuario.empresaId())
                .param("estado", estado.name()).param("punto", punto)
                .param("size", size).param("offset", offset).query(Planilla.class).list();
        long total = jdbc.sql("SELECT count(*)" + filtro)
                .param("usuario", usuario.id()).param("administrador", administrador).param("empresa", usuario.empresaId())
                .param("estado", estado.name()).param("punto", punto).query(Long.class).single();
        return new Pagina<>(items, page, size, total);
    }

    @Transactional
    Planilla cerrar(Identidad usuario, long id, long version) {
        usuario.exigirPlanillero();
        var planilla = propia(usuario, id, true);
        if (planilla.estado().equals("CERRADA") && planilla.version() - 1 == version) {
            return planilla;
        }
        if (planilla.version() != version) {
            throw new ErrorApi(HttpStatus.CONFLICT, "VERSION_CONFLICT", "La planilla cambió. Actualiza la vista.");
        }
        if (!planilla.estado().equals("ABIERTA")) {
            throw new ErrorApi(HttpStatus.CONFLICT, "PLANILLA_CERRADA", "La planilla ya está cerrada.");
        }
        var ahora = OffsetDateTime.now(reloj).truncatedTo(ChronoUnit.MICROS);
        if (ahora.isBefore(planilla.apertura())) {
            throw new ErrorApi(HttpStatus.CONFLICT, "HORA_FUERA_DE_TURNO", "La hora del servidor es anterior a la apertura.");
        }
        return jdbc.sql("""
                UPDATE planilla SET cierre = :ahora, estado = 'CERRADA', version = version + 1 WHERE id = :id
                RETURNING id, punto_control_id, apertura, cierre, estado, version
                """).param("ahora", ahora).param("id", id).query(Planilla.class).single();
    }

    Resumen resumen(Identidad usuario, long id) {
        var filas = jdbc.sql("""
                SELECT pl.estado, s.id AS ruta_sentido_id, r.codigo, s.sentido,
                       count(*) FILTER (WHERE p.estado = 'VALIDO') AS pasos_validos,
                       count(*) FILTER (WHERE p.estado = 'VALIDO' AND p.estado_intervalo = 'BIEN') AS bien,
                       count(*) FILTER (WHERE p.estado = 'VALIDO' AND p.estado_intervalo = 'MUY_JUNTO') AS muy_juntos,
                       count(*) FILTER (WHERE p.estado = 'VALIDO' AND p.estado_intervalo = 'HUECO') AS huecos,
                       count(*) FILTER (WHERE p.estado = 'VALIDO' AND p.estado_intervalo = 'SIN_REFERENCIA') AS sin_referencia,
                       count(*) FILTER (WHERE p.estado = 'ANULADO') AS anulados,
                       round(avg(p.intervalo_real_seg) FILTER (
                           WHERE p.estado = 'VALIDO' AND p.estado_intervalo <> 'SIN_REFERENCIA'), 1) AS intervalo_promedio_segundos
                FROM planilla pl
                LEFT JOIN paso p ON p.planilla_id = pl.id
                LEFT JOIN ruta_punto_control v ON v.id = p.ruta_punto_control_id
                LEFT JOIN ruta_sentido s ON s.id = v.ruta_sentido_id
                LEFT JOIN ruta r ON r.id = s.ruta_id
                WHERE pl.id = :id AND (pl.usuario_id = :usuario
                    OR (:administrador AND EXISTS (SELECT 1 FROM usuario titular
                        WHERE titular.id = pl.usuario_id AND titular.empresa_id = :empresa)))
                GROUP BY GROUPING SETS ((pl.id, pl.estado), (pl.id, pl.estado, s.id, r.codigo, s.sentido))
                ORDER BY grouping(s.id) DESC, r.codigo, s.sentido
                """).param("id", id).param("usuario", usuario.id())
                .param("administrador", usuario.rol().equals("ADMIN_EMPRESA"))
                .param("empresa", usuario.empresaId()).query(FilaResumen.class)
                .list();
        return resumirFilas(id, filas);
    }

    private Resumen resumirFilas(long id, List<FilaResumen> filas) {
        if (filas.isEmpty()) {
            throw new ErrorApi(HttpStatus.NOT_FOUND, "PLANILLA_NO_ENCONTRADA", "No se encontró la planilla.");
        }
        var total = filas.getFirst();
        var grupos = filas.stream().skip(1).filter(fila -> fila.rutaSentidoId() != null)
                .map(fila -> new Grupo(fila.rutaSentidoId(), fila.codigo(), fila.sentido(), fila.pasosValidos(),
                        fila.bien(), fila.muyJuntos(), fila.huecos(), fila.sinReferencia(), fila.anulados(),
                        fila.intervaloPromedioSegundos())).toList();
        return new Resumen(id, total.estado(), total.pasosValidos(), total.bien(), total.muyJuntos(),
                total.huecos(), total.sinReferencia(), total.anulados(), grupos);
    }

    enum Estado { ABIERTA, CERRADA }

    public record Planilla(long id, long puntoControlId, OffsetDateTime apertura, OffsetDateTime cierre,
                           String estado, long version) {}

    record Resumen(long planillaId, String estado, long totalPasosValidos, long bien, long muyJuntos,
                   long huecos, long sinReferencia, long anulados, List<Grupo> grupos) {}

    record Grupo(long rutaSentidoId, String codigo, String sentido, long pasosValidos, long bien, long muyJuntos,
                 long huecos, long sinReferencia, long anulados, BigDecimal intervaloPromedioSegundos) {}

    private record FilaResumen(String estado, Long rutaSentidoId, String codigo, String sentido, long pasosValidos,
                               long bien, long muyJuntos, long huecos, long sinReferencia, long anulados,
                               BigDecimal intervaloPromedioSegundos) {}
}
