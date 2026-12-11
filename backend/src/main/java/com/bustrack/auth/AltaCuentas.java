package com.bustrack.auth;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AltaCuentas {
    private final JdbcClient jdbc;

    AltaCuentas(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    long crear(Datos datos, String hash) {
        long empresa = datos.empresa() == null ? bloquearEmpresa(datos.nit()) : crearEmpresa(datos.nit(), datos.empresa());
        return jdbc.sql("""
                INSERT INTO usuario (empresa_id, username, password_hash, rol)
                VALUES (:empresa, :usuario, :hash, :rol)
                ON CONFLICT (username) DO NOTHING RETURNING id
                """).param("empresa", empresa).param("usuario", datos.usuario()).param("hash", hash)
                .param("rol", datos.rol().name()).query(Long.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("El nombre de usuario ya existe."));
    }

    @Transactional
    void desactivar(String nit, String usuario) {
        long empresa = bloquearEmpresa(nit);
        var cuenta = jdbc.sql("SELECT id, rol, activo FROM usuario WHERE empresa_id = :empresa AND username = :usuario")
                .param("empresa", empresa).param("usuario", usuario)
                .query((rs, row) -> new Cuenta(rs.getLong("id"), Rol.valueOf(rs.getString("rol")), rs.getBoolean("activo")))
                .optional().orElseThrow(AltaCuentas::cuentaInexistente);
        if (!cuenta.activa()) return;

        if (cuenta.rol() == Rol.ADMIN_EMPRESA && jdbc.sql("""
                SELECT count(*) FROM usuario WHERE empresa_id = :empresa AND rol = 'ADMIN_EMPRESA' AND activo
                """).param("empresa", empresa).query(Long.class).single() <= 1) {
            throw new IllegalArgumentException("La empresa debe conservar al menos un administrador activo.");
        }
        jdbc.sql("UPDATE usuario SET activo = false, version = version + 1 WHERE id = :id")
                .param("id", cuenta.id()).update();
    }

    @Transactional
    void restablecer(String nit, String usuario, String hash) {
        long empresa = bloquearEmpresa(nit);
        int actualizadas = jdbc.sql("""
                UPDATE usuario SET password_hash = :hash, version = version + 1
                WHERE empresa_id = :empresa AND username = :usuario AND activo
                """).param("hash", hash).param("empresa", empresa).param("usuario", usuario).update();
        if (actualizadas == 0) throw new IllegalArgumentException("No hay una cuenta activa con ese usuario en la empresa.");
    }

    private long bloquearEmpresa(String nit) {
        return jdbc.sql("SELECT id FROM empresa WHERE nit = :nit AND activo FOR UPDATE")
                .param("nit", nit).query(Long.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("No hay una empresa activa con ese NIT."));
    }

    private static IllegalArgumentException cuentaInexistente() {
        return new IllegalArgumentException("No hay una cuenta con ese usuario en la empresa.");
    }

    private long crearEmpresa(String nit, String nombre) {
        return jdbc.sql("""
                INSERT INTO empresa (nit, nombre) VALUES (:nit, :nombre)
                ON CONFLICT (nit) DO NOTHING RETURNING id
                """).param("nit", nit).param("nombre", nombre).query(Long.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("El NIT ya existe. Omite --empresa para agregar una cuenta."));
    }

    enum Rol { ADMIN_EMPRESA, PLANILLERO }

    record Datos(String nit, String empresa, String usuario, Rol rol) {}
    private record Cuenta(long id, Rol rol, boolean activa) {}
}
