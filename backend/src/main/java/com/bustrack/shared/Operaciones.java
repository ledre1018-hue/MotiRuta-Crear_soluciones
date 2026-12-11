package com.bustrack.shared;

import com.bustrack.auth.Usuarios.Identidad;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class Operaciones {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    Operaciones(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void bloquear(UUID id) {
        bloquearUuid(1, id);
    }

    public void bloquearPaso(UUID id) {
        bloquearUuid(2, id);
    }

    private void bloquearUuid(int ambito, UUID id) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:ambito, hashtext(:id))")
                .param("ambito", ambito).param("id", id.toString()).query((rs, row) -> true).single();
    }

    public <T> Optional<T> resultado(Identidad usuario, UUID operacion, String hash, Class<T> tipo) {
        var anterior = jdbc.sql("""
                SELECT usuario_id, hash_payload, resultado::text FROM operacion_sync WHERE id = :id
                """).param("id", operacion).query(Reintento.class).optional();
        return anterior.map(reintento -> restaurar(usuario, hash, tipo, reintento));
    }

    public <T> Optional<T> registroDePaso(Identidad usuario, UUID paso, String hash, Class<T> tipo) {
        var anterior = jdbc.sql("""
                SELECT usuario_id, hash_payload, resultado::text FROM operacion_sync
                WHERE paso_id = :id AND tipo = 'REGISTRAR_PASO'
                ORDER BY fecha_recepcion, id LIMIT 1
                """).param("id", paso).query(Reintento.class).optional();
        return anterior.map(reintento -> restaurar(usuario, hash, tipo, reintento));
    }

    public boolean aplicada(Identidad usuario, UUID operacion) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM operacion_sync WHERE id = :id AND usuario_id = :usuario)")
                .param("id", operacion).param("usuario", usuario.id()).query(Boolean.class).single();
    }

    private <T> T restaurar(Identidad usuario, String hash, Class<T> tipo, Reintento reintento) {
        if (reintento.usuarioId() != usuario.id() || !hash.equals(reintento.hashPayload())) {
            throw new ErrorApi(HttpStatus.CONFLICT, "UUID_CONFLICT", "El identificador ya está en uso.");
        }
        return json.readValue(reintento.resultado(), tipo);
    }

    public void guardarPaso(Identidad usuario, UUID operacion, String tipo, String hash, UUID paso,
                            Object resultado, OffsetDateTime ahora) {
        guardar(usuario, operacion, tipo, hash, paso, null, resultado, ahora);
    }

    public void guardarSalida(Identidad usuario, UUID operacion, String hash, long viaje,
                              Object resultado, OffsetDateTime ahora) {
        guardar(usuario, operacion, "REGISTRAR_SALIDA", hash, null, viaje, resultado, ahora);
    }

    private void guardar(Identidad usuario, UUID operacion, String tipo, String hash, UUID paso,
                         Long viaje, Object resultado, OffsetDateTime ahora) {
        jdbc.sql("""
                INSERT INTO operacion_sync (id, usuario_id, tipo, paso_id, viaje_id, hash_payload, resultado, fecha_recepcion)
                VALUES (:id, :usuario, :tipo, :paso, :viaje, :hash, CAST(:resultado AS jsonb), :fecha)
                """).param("id", operacion).param("usuario", usuario.id()).param("tipo", tipo)
                .param("paso", paso).param("viaje", viaje).param("hash", hash)
                .param("resultado", json.writeValueAsString(resultado)).param("fecha", ahora).update();
    }

    public static String huella(String carga) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(carga.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 no disponible", error);
        }
    }

    private record Reintento(long usuarioId, String hashPayload, String resultado) {}
}
