package com.bustrack.control;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.shared.ErrorApi;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ServiciosAsignados {
    private static final String ACTIVOS = """
            FROM asignacion_planillero a
            JOIN ruta_punto_control v ON v.id = a.ruta_punto_control_id
            JOIN punto_control p ON p.id = v.punto_control_id
            JOIN ruta_sentido s ON s.id = v.ruta_sentido_id
            JOIN ruta r ON r.id = s.ruta_id
            WHERE a.usuario_id = :usuario AND r.empresa_id = :empresa
              AND :ahora >= a.desde AND (a.hasta IS NULL OR :ahora < a.hasta)
              AND v.activo AND p.activo AND s.activo AND r.activo
            """;
    private static final String SELECCION = """
            SELECT v.id, p.id AS punto_control_id, p.nombre AS reloj,
                   s.id AS ruta_sentido_id, s.sentido, r.codigo, r.nombre AS ruta
            """;
    private final JdbcClient jdbc;

    ServiciosAsignados(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Vinculo> listar(Identidad usuario, OffsetDateTime ahora, Long punto, Long sentido, int offset, int size) {
        return filtrar(SELECCION + ACTIVOS + """
                AND (:punto::bigint IS NULL OR p.id = :punto)
                AND (:sentido::bigint IS NULL OR s.id = :sentido)
                ORDER BY v.id LIMIT :size OFFSET :offset
                """, usuario, ahora, punto, sentido)
                .param("size", size).param("offset", offset)
                .query(Vinculo.class).list();
    }

    long contar(Identidad usuario, OffsetDateTime ahora, Long punto, Long sentido) {
        return filtrar("SELECT count(*) " + ACTIVOS + """
                AND (:punto::bigint IS NULL OR p.id = :punto)
                AND (:sentido::bigint IS NULL OR s.id = :sentido)
                """, usuario, ahora, punto, sentido).query(Long.class).single();
    }

    public void exigirReloj(Identidad usuario, long punto, OffsetDateTime ahora) {
        if (contar(usuario, ahora, punto, null) == 0) {
            throw errorPunto();
        }
    }

    public Vinculo exigirVinculo(Identidad usuario, long vinculo, Long punto, OffsetDateTime ahora) {
        return consulta(SELECCION + ACTIVOS + " AND v.id = :vinculo AND (CAST(:punto AS bigint) IS NULL OR p.id = :punto)",
                usuario, ahora)
                .param("vinculo", vinculo).param("punto", punto).query(Vinculo.class).optional()
                .orElseThrow(this::errorPunto);
    }

    private JdbcClient.StatementSpec filtrar(String sql, Identidad usuario,
                                            OffsetDateTime ahora, Long punto, Long sentido) {
        return consulta(sql, usuario, ahora).param("punto", punto).param("sentido", sentido);
    }

    private JdbcClient.StatementSpec consulta(String sql, Identidad usuario, OffsetDateTime ahora) {
        return jdbc.sql(sql).param("usuario", usuario.id()).param("empresa", usuario.empresaId())
                .param("ahora", ahora);
    }

    private ErrorApi errorPunto() {
        return new ErrorApi(HttpStatus.FORBIDDEN, "PUNTO_NO_ASIGNADO", "El servicio debe estar asignado a su cuenta.");
    }

    public record Vinculo(long id, long puntoControlId, String reloj, long rutaSentidoId, String sentido,
                          String codigo, String ruta) {}
}
