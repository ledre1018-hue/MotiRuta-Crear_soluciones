package com.bustrack.auth;

import com.bustrack.shared.ErrorApi;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;
import org.springframework.stereotype.Repository;

@Repository
public class Usuarios {
    private final JdbcClient jdbc;

    Usuarios(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Credencial> buscar(String username) {
        return jdbc.sql("""
                SELECT u.id, u.empresa_id, u.username, u.rol, u.password_hash, u.version
                FROM usuario u JOIN empresa e ON e.id = u.empresa_id
                WHERE u.username = :username AND u.activo AND e.activo
                """)
                .param("username", normalizar(username))
                .query((rs, row) -> new Credencial(
                        new Identidad(rs.getLong("id"), rs.getLong("empresa_id"),
                                rs.getString("username"), rs.getString("rol")),
                        rs.getString("password_hash"), rs.getLong("version")))
                .optional();
    }

    static String normalizar(String username) {
        return username.strip().toLowerCase(Locale.ROOT);
    }

    public Identidad actual(Authentication sesion) {
        if (sesion != null && sesion.getPrincipal() instanceof CuentaAutenticada cuenta) {
            return buscar(cuenta.getUsername())
                    .filter(credencial -> credencial.identidad().id() == cuenta.id
                            && credencial.version() == cuenta.version)
                    .map(Credencial::identidad).orElseThrow(Usuarios::sesionInvalida);
        }
        throw sesionInvalida();
    }

    private static ErrorApi sesionInvalida() {
        return new ErrorApi(HttpStatus.UNAUTHORIZED, "SESION_INVALIDA",
                "La sesión dejó de ser válida. Inicie sesión de nuevo.");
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

    record Credencial(Identidad identidad, String passwordHash, long version) {}

    static final class CuentaAutenticada extends User {
        private static final long serialVersionUID = 1L;
        private final long id;
        private final long version;

        CuentaAutenticada(Credencial credencial) {
            super(credencial.identidad().username(), credencial.passwordHash(),
                    AuthorityUtils.createAuthorityList("ROLE_" + credencial.identidad().rol()));
            id = credencial.identidad().id();
            version = credencial.version();
        }
    }
}
