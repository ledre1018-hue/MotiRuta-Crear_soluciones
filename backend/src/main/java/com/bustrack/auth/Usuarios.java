package com.bustrack.auth;

import com.bustrack.shared.ErrorApi;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Repository;

@Repository
public class Usuarios {
    private final JdbcClient jdbc;

    Usuarios(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Credencial> buscar(String username) {
        return jdbc.sql("""
                SELECT u.id, u.empresa_id, u.username, u.rol, u.password_hash
                FROM usuario u JOIN empresa e ON e.id = u.empresa_id
                WHERE u.username = :username AND u.activo AND e.activo
                """)
                .param("username", username.strip().toLowerCase(Locale.ROOT))
                .query((rs, row) -> new Credencial(
                        new Identidad(rs.getLong("id"), rs.getLong("empresa_id"),
                                rs.getString("username"), rs.getString("rol")),
                        rs.getString("password_hash")))
                .optional();
    }

    public Identidad actual(Authentication sesion) {
        return buscar(sesion.getName()).map(Credencial::identidad)
                .orElseThrow(() -> new ErrorApi(HttpStatus.UNAUTHORIZED, "SESION_INVALIDA",
                        "La cuenta o su empresa ya no está activa."));
    }

    public record Identidad(long id, long empresaId, String username, String rol) {
        public void exigirPlanillero() {
            if (!rol.equals("PLANILLERO")) {
                throw new ErrorApi(HttpStatus.FORBIDDEN, "ROL_NO_PERMITIDO",
                        "La operación requiere una cuenta de planillero.");
            }
        }

        public void exigirAdministrador() {
            if (!rol.equals("ADMIN_EMPRESA")) {
                throw new ErrorApi(HttpStatus.FORBIDDEN, "ROL_NO_PERMITIDO",
                        "La operación requiere una cuenta de administrador de empresa.");
            }
        }
    }

    record Credencial(Identidad identidad, String passwordHash) {}
}
