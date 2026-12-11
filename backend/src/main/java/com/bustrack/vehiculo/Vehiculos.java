package com.bustrack.vehiculo;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.shared.ErrorApi;
import com.bustrack.shared.Pagina;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class Vehiculos {
    private static final String CAMPOS = "id, placa, numero_interno, tipo, capacidad, anio, activo, version";
    private static final String FILTRO = """
             FROM vehiculo WHERE empresa_id = :empresa AND activo = :activo
             AND (:q = '' OR strpos(lower(numero_interno), :q) > 0
                 OR (:placa <> '' AND strpos(lower(placa), :placa) > 0))
            """;
    private final JdbcClient jdbc;

    Vehiculos(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Pagina<Vehiculo> listar(Identidad usuario, String q, boolean activo, int page, int size) {
        int offset = Pagina.desplazamiento(page, size);
        var items = buscar("SELECT " + CAMPOS + FILTRO + " ORDER BY id LIMIT :size OFFSET :offset", usuario, q, activo)
                .param("size", size).param("offset", offset).query(Vehiculo.class).list();
        long total = buscar("SELECT count(*)" + FILTRO, usuario, q, activo).query(Long.class).single();
        return new Pagina<>(items, page, size, total);
    }

    Vehiculo consultar(Identidad usuario, long id) {
        return jdbc.sql("SELECT " + CAMPOS + " FROM vehiculo WHERE id = :id AND empresa_id = :empresa")
                .param("id", id).param("empresa", usuario.empresaId()).query(Vehiculo.class).optional()
                .orElseThrow(() -> new ErrorApi(HttpStatus.NOT_FOUND, "VEHICULO_NO_ENCONTRADO", "No se encontró el vehículo."));
    }

    Vehiculo crear(Identidad usuario, VehiculosController.Alta datos) {
        usuario.exigirAdministrador();
        try {
            return jdbc.sql("""
                    INSERT INTO vehiculo (empresa_id, placa, numero_interno, tipo, capacidad, anio)
                    VALUES (:empresa, :placa, :interno, :tipo, :capacidad, :anio)
                    RETURNING
                    """ + CAMPOS)
                    .param("empresa", usuario.empresaId()).param("placa", normalizarPlaca(datos.placa()))
                    .param("interno", normalizarInterno(datos.numeroInterno())).param("tipo", normalizarTipo(datos.tipo()))
                    .param("capacidad", datos.capacidad()).param("anio", datos.anio()).query(Vehiculo.class).single();
        } catch (DuplicateKeyException error) {
            throw duplicado();
        }
    }

    Vehiculo editar(Identidad usuario, long id, VehiculosController.Cambio datos) {
        usuario.exigirAdministrador();
        if (datos.placa() == null && datos.numeroInterno() == null && datos.tipo() == null
                && datos.capacidad() == null && datos.anio() == null && datos.activo() == null) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "CAMBIO_VACIO", "Indica al menos un campo para actualizar.");
        }
        var actual = consultar(usuario, id);
        if (actual.version() != datos.version()) throw conflictoVersion();
        try {
            return jdbc.sql("""
                    UPDATE vehiculo
                    SET placa = :placa, numero_interno = :interno, tipo = :tipo, capacidad = :capacidad,
                        anio = :anio, activo = :activo, version = version + 1
                    WHERE id = :id AND empresa_id = :empresa AND version = :version
                    RETURNING
                    """ + CAMPOS)
                    .param("placa", datos.placa() == null ? actual.placa() : normalizarPlaca(datos.placa()))
                    .param("interno", datos.numeroInterno() == null ? actual.numeroInterno() : normalizarInterno(datos.numeroInterno()))
                    .param("tipo", datos.tipo() == null ? actual.tipo() : normalizarTipo(datos.tipo()))
                    .param("capacidad", datos.capacidad() == null ? actual.capacidad() : ceroANulo(datos.capacidad()))
                    .param("anio", datos.anio() == null ? actual.anio() : ceroANulo(datos.anio()))
                    .param("activo", datos.activo() == null ? actual.activo() : datos.activo())
                    .param("id", id).param("empresa", usuario.empresaId()).param("version", datos.version())
                    .query(Vehiculo.class).optional().orElseThrow(this::conflictoVersion);
        } catch (DuplicateKeyException error) {
            throw duplicado();
        }
    }

    private JdbcClient.StatementSpec buscar(String sql, Identidad usuario, String q, boolean activo) {
        String termino = q.strip().toLowerCase(Locale.ROOT);
        return jdbc.sql(sql).param("empresa", usuario.empresaId()).param("activo", activo)
                .param("q", termino).param("placa", sinSeparadores(termino));
    }

    private String normalizarPlaca(String texto) {
        String valor = sinSeparadores(texto);
        if (!valor.matches("[A-Za-z0-9]{1,15}")) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "PLACA_INVALIDA", "La placa debe tener entre 1 y 15 letras o dígitos.");
        }
        return valor.toUpperCase(Locale.ROOT);
    }

    private String sinSeparadores(String texto) {
        return texto.replaceAll("[\\s-]+", "");
    }

    private String normalizarInterno(String texto) {
        String valor = texto.strip();
        if (valor.isBlank()) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "INTERNO_INVALIDO", "Ingresa el número interno del vehículo.");
        }
        return valor;
    }

    private String normalizarTipo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private Integer ceroANulo(Integer valor) {
        return valor == 0 ? null : valor;
    }

    private ErrorApi duplicado() {
        return new ErrorApi(HttpStatus.CONFLICT, "VEHICULO_DUPLICADO", "La placa o el número interno ya están registrados.");
    }

    private ErrorApi conflictoVersion() {
        return new ErrorApi(HttpStatus.CONFLICT, "VERSION_CONFLICT", "El vehículo cambió. Actualiza el catálogo e inténtalo de nuevo.");
    }

    record Vehiculo(long id, String placa, String numeroInterno, String tipo, Integer capacidad,
                    Integer anio, boolean activo, long version) {}
}
