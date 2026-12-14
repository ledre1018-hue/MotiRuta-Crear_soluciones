package com.bustrack.control;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.shared.ErrorApi;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class RedOperativa {
    private static final String RUTA = "id, codigo, nombre, longitud_total_km, activo, version";
    private static final String SENTIDO = "s.id, s.ruta_id, s.sentido, s.longitud_km, s.activo, s.version";
    private static final String VINCULO = """
            v.id, v.ruta_sentido_id, v.punto_control_id, v.orden, v.distancia_origen_km,
            v.tipo, v.activo, v.version
            """;
    private static final String RUTAS_DEL_PUNTO = """
            FROM ruta_punto_control v
            JOIN ruta_sentido s ON s.id = v.ruta_sentido_id
            JOIN ruta r ON r.id = s.ruta_id
            WHERE v.punto_control_id = p.id
            """;
    private static final String PUNTO_EDITABLE =
            "(p.empresa_propietaria_id = :empresa AND NOT EXISTS (SELECT 1 " + RUTAS_DEL_PUNTO
                    + " AND r.empresa_id <> :empresa))";
    private static final String PUNTOS_VISIBLES = """
            FROM punto_control p WHERE (p.empresa_propietaria_id = :empresa
            OR EXISTS (SELECT 1
            """ + RUTAS_DEL_PUNTO + " AND r.empresa_id = :empresa))";
    private static final String PUNTO =
            "SELECT p.id, p.nombre, p.latitud, p.longitud, p.activo, p.version, "
                    + "coalesce(" + PUNTO_EDITABLE + ", false) AS editable ";
    private final JdbcClient jdbc;

    RedOperativa(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Ruta> rutas(Identidad usuario) {
        return empresa("SELECT " + RUTA + " FROM ruta WHERE empresa_id = :empresa ORDER BY codigo, id", usuario)
                .query(Ruta.class).list();
    }

    Ruta crearRuta(Identidad usuario, RedController.DatosRuta datos) {
        return guardar(() -> datosRuta(empresa("""
                INSERT INTO ruta (empresa_id, codigo, nombre, longitud_total_km, activo)
                VALUES (:empresa, :codigo, :nombre, :longitud, :activo)
                RETURNING
                """ + RUTA, usuario), datos).query(Ruta.class).single(), "Ya existe una ruta con ese código.");
    }

    Ruta actualizarRuta(Identidad usuario, long id, RedController.DatosRuta datos) {
        exigirRuta(usuario, id);
        return guardar(() -> datosRuta(empresa("""
                UPDATE ruta SET codigo = :codigo, nombre = :nombre, longitud_total_km = :longitud,
                                activo = :activo, version = version + 1
                WHERE id = :id AND empresa_id = :empresa AND version = :version
                RETURNING
                """ + RUTA, usuario), datos)
                .param("id", id).param("version", version(datos.version()))
                .query(Ruta.class).optional().orElseThrow(this::conflictoVersion), "Ya existe una ruta con ese código.");
    }

    private JdbcClient.StatementSpec datosRuta(JdbcClient.StatementSpec consulta, RedController.DatosRuta datos) {
        String codigo = datos.codigo().strip().toUpperCase(Locale.ROOT);
        if (codigo.length() > 30) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "CODIGO_INVALIDO", "El código normalizado admite hasta 30 caracteres.");
        }
        return consulta.param("codigo", codigo)
                .param("nombre", datos.nombre().strip()).param("longitud", datos.longitudTotalKm())
                .param("activo", datos.activo());
    }

    List<Sentido> sentidos(Identidad usuario, long rutaId) {
        exigirRuta(usuario, rutaId);
        return jdbc.sql("SELECT " + SENTIDO + " FROM ruta_sentido s WHERE s.ruta_id = :id ORDER BY s.sentido")
                .param("id", rutaId).query(Sentido.class).list();
    }

    Sentido crearSentido(Identidad usuario, long rutaId, RedController.NuevoSentido datos) {
        exigirRuta(usuario, rutaId);
        return guardar(() -> jdbc.sql("""
                INSERT INTO ruta_sentido AS s (ruta_id, sentido, longitud_km)
                VALUES (:ruta, :sentido, :longitud)
                RETURNING
                """ + SENTIDO).param("ruta", rutaId).param("sentido", datos.sentido().name())
                .param("longitud", datos.longitudKm()).query(Sentido.class).single(),
                "La ruta ya tiene ese sentido.");
    }

    Sentido actualizarSentido(Identidad usuario, long id, RedController.DatosSentido datos) {
        exigirSentido(usuario, id);
        return empresa("""
                UPDATE ruta_sentido s SET longitud_km = :longitud, activo = :activo, version = s.version + 1
                FROM ruta r
                WHERE s.id = :id AND r.id = s.ruta_id AND r.empresa_id = :empresa AND s.version = :version
                RETURNING
                """ + SENTIDO, usuario).param("id", id).param("longitud", datos.longitudKm())
                .param("activo", datos.activo()).param("version", datos.version())
                .query(Sentido.class).optional().orElseThrow(this::conflictoVersion);
    }

    List<Punto> puntos(Identidad usuario) {
        return empresa(PUNTO + PUNTOS_VISIBLES + " ORDER BY p.nombre, p.id", usuario).query(Punto.class).list();
    }

    Punto crearPunto(Identidad usuario, RedController.DatosPunto datos) {
        return datosPunto(empresa("""
                INSERT INTO punto_control (empresa_propietaria_id, nombre, latitud, longitud, activo)
                VALUES (:empresa, :nombre, :latitud, :longitud, :activo)
                RETURNING id, nombre, latitud, longitud, activo, version, true AS editable
                """, usuario), datos).query(Punto.class).single();
    }

    Punto actualizarPunto(Identidad usuario, long id, RedController.DatosPunto datos) {
        if (!exigirPunto(usuario, id).editable()) {
            throw new ErrorApi(HttpStatus.CONFLICT, "PUNTO_COMPARTIDO",
                    "El punto compartido se administra fuera del catálogo de empresa.");
        }
        return datosPunto(empresa("""
                UPDATE punto_control p SET nombre = :nombre, latitud = :latitud, longitud = :longitud,
                                           activo = :activo, version = p.version + 1
                WHERE p.id = :id AND p.version = :version AND
                """ + PUNTO_EDITABLE + " RETURNING p.id, p.nombre, p.latitud, p.longitud, p.activo, p.version, true AS editable",
                usuario), datos).param("id", id).param("version", version(datos.version()))
                .query(Punto.class).optional().orElseThrow(this::conflictoVersion);
    }

    private JdbcClient.StatementSpec datosPunto(JdbcClient.StatementSpec consulta, RedController.DatosPunto datos) {
        if ((datos.latitud() == null) != (datos.longitud() == null)) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "COORDENADAS_INCOMPLETAS", "Indica latitud y longitud juntas.");
        }
        return consulta.param("nombre", datos.nombre().strip()).param("latitud", datos.latitud())
                .param("longitud", datos.longitud()).param("activo", datos.activo());
    }

    List<Vinculo> vinculos(Identidad usuario, long sentidoId) {
        exigirSentido(usuario, sentidoId);
        return jdbc.sql("SELECT " + VINCULO + " FROM ruta_punto_control v WHERE v.ruta_sentido_id = :id ORDER BY v.orden")
                .param("id", sentidoId).query(Vinculo.class).list();
    }

    Vinculo crearVinculo(Identidad usuario, long sentidoId, RedController.NuevoVinculo datos) {
        exigirSentido(usuario, sentidoId);
        exigirPunto(usuario, datos.puntoControlId());
        exigirDistanciaMonotona(sentidoId, null, datos.orden(), datos.distanciaOrigenKm());
        return guardar(() -> jdbc.sql("""
                INSERT INTO ruta_punto_control AS v (ruta_sentido_id, punto_control_id, orden, distancia_origen_km, tipo)
                VALUES (:sentido, :punto, :orden, :distancia, :tipo)
                RETURNING
                """ + VINCULO).param("sentido", sentidoId).param("punto", datos.puntoControlId())
                .param("orden", datos.orden()).param("distancia", datos.distanciaOrigenKm())
                .param("tipo", datos.tipo().name()).query(Vinculo.class).single(),
                "El punto o el orden ya están registrados en este sentido.");
    }

    Vinculo actualizarVinculo(Identidad usuario, long id, RedController.DatosVinculo datos) {
        var actual = exigirVinculo(usuario, id);
        exigirDistanciaMonotona(actual.rutaSentidoId(), id, datos.orden(), datos.distanciaOrigenKm());
        return guardar(() -> empresa("""
                UPDATE ruta_punto_control v SET orden = :orden, distancia_origen_km = :distancia, tipo = :tipo,
                                               activo = :activo, version = v.version + 1
                FROM ruta_sentido s JOIN ruta r ON r.id = s.ruta_id
                WHERE v.id = :id AND v.ruta_sentido_id = s.id AND r.empresa_id = :empresa AND v.version = :version
                RETURNING
                """ + VINCULO, usuario).param("id", id).param("version", datos.version())
                .param("orden", datos.orden()).param("distancia", datos.distanciaOrigenKm())
                .param("tipo", datos.tipo().name()).param("activo", datos.activo())
                .query(Vinculo.class).optional().orElseThrow(this::conflictoVersion),
                "El orden ya está registrado en este sentido.");
    }

    // La distancia de origen debe crecer con el orden dentro del sentido;
    // si no, la ETA posterior quedaría sin estimación por configuración incoherente.
    private void exigirDistanciaMonotona(long sentidoId, Long excluirId, int orden, BigDecimal distancia) {
        if (distancia == null) {
            return;
        }
        long incoherentes = jdbc.sql("""
                SELECT count(*) FROM ruta_punto_control
                WHERE ruta_sentido_id = :sentido AND (CAST(:excluir AS bigint) IS NULL OR id <> :excluir)
                  AND distancia_origen_km IS NOT NULL
                  AND ((orden < :orden AND distancia_origen_km > :distancia)
                    OR (orden > :orden AND distancia_origen_km < :distancia))
                """).param("sentido", sentidoId).param("excluir", excluirId)
                .param("orden", orden).param("distancia", distancia).query(Long.class).single();
        if (incoherentes > 0) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "DISTANCIA_NO_MONOTONA",
                    "La distancia debe crecer con el orden de los puntos del sentido.");
        }
    }

    private void exigirRuta(Identidad usuario, long id) {
        empresa("SELECT id FROM ruta WHERE id = :id AND empresa_id = :empresa", usuario)
                .param("id", id).query(Long.class).optional().orElseThrow(() -> noEncontrado("la ruta"));
    }

    void exigirSentido(Identidad usuario, long id) {
        empresa("""
                SELECT s.id FROM ruta_sentido s JOIN ruta r ON r.id = s.ruta_id
                WHERE s.id = :id AND r.empresa_id = :empresa
                """, usuario).param("id", id).query(Long.class).optional().orElseThrow(() -> noEncontrado("el sentido"));
    }

    Vinculo exigirVinculo(Identidad usuario, long id) {
        return empresa("SELECT " + VINCULO + """
                FROM ruta_punto_control v JOIN ruta_sentido s ON s.id = v.ruta_sentido_id
                JOIN ruta r ON r.id = s.ruta_id WHERE v.id = :id AND r.empresa_id = :empresa
                """, usuario).param("id", id).query(Vinculo.class).optional()
                .orElseThrow(() -> noEncontrado("el vínculo"));
    }

    private Punto exigirPunto(Identidad usuario, long id) {
        return empresa(PUNTO + PUNTOS_VISIBLES + " AND p.id = :id", usuario)
                .param("id", id).query(Punto.class).optional().orElseThrow(() -> noEncontrado("el punto de control"));
    }

    private JdbcClient.StatementSpec empresa(String sql, Identidad usuario) {
        return jdbc.sql(sql).param("empresa", usuario.empresaId());
    }

    private <T> T guardar(Supplier<T> operacion, String detalleDuplicado) {
        try {
            return operacion.get();
        } catch (DuplicateKeyException error) {
            throw new ErrorApi(HttpStatus.CONFLICT, "CATALOGO_DUPLICADO", detalleDuplicado);
        }
    }

    private long version(Long version) {
        if (version == null) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VERSION_REQUERIDA", "Indica la versión del registro.");
        }
        return version;
    }

    private ErrorApi conflictoVersion() {
        return new ErrorApi(HttpStatus.CONFLICT, "VERSION_CONFLICT", "El registro cambió. Actualiza el catálogo.");
    }

    private ErrorApi noEncontrado(String recurso) {
        return new ErrorApi(HttpStatus.NOT_FOUND, "CATALOGO_NO_ENCONTRADO", "No se encontró " + recurso + ".");
    }

    record Ruta(long id, String codigo, String nombre, BigDecimal longitudTotalKm, boolean activo, long version) {}
    record Sentido(long id, long rutaId, String sentido, BigDecimal longitudKm, boolean activo, long version) {}
    record Punto(long id, String nombre, BigDecimal latitud, BigDecimal longitud,
                 boolean activo, long version, boolean editable) {}
    record Vinculo(long id, long rutaSentidoId, long puntoControlId, int orden, BigDecimal distanciaOrigenKm,
                   String tipo, boolean activo, long version) {}
}
