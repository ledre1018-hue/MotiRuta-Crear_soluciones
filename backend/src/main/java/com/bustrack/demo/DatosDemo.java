package com.bustrack.demo;

import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
class DatosDemo implements ApplicationRunner {
    private final JdbcClient jdbc;
    private final PasswordEncoder codificador;
    private final String password;
    private final String passwordAdmin;

    DatosDemo(JdbcClient jdbc, PasswordEncoder codificador, @Value("${BUSTRACK_DEMO_PASSWORD:}") String password,
              @Value("${BUSTRACK_DEMO_ADMIN_PASSWORD:}") String passwordAdmin) {
        this.jdbc = jdbc;
        this.codificador = codificador;
        this.password = password;
        this.passwordAdmin = passwordAdmin;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        validarPassword(password, "BUSTRACK_DEMO_PASSWORD");
        if (!passwordAdmin.isEmpty()) validarPassword(passwordAdmin, "BUSTRACK_DEMO_ADMIN_PASSWORD");
        jdbc.sql("SELECT pg_advisory_xact_lock(3, 1)").query((rs, row) -> true).single();
        if (jdbc.sql("SELECT id FROM usuario WHERE username = 'planillero.demo'").query(Long.class).optional().isEmpty()) {
            crearDatosOperativos();
        }
        if (!passwordAdmin.isEmpty() && jdbc.sql("SELECT id FROM usuario WHERE username = 'admin.demo'")
                .query(Long.class).optional().isEmpty()) {
            jdbc.sql("""
                    INSERT INTO usuario (empresa_id, username, password_hash, rol)
                    SELECT e.id, 'admin.demo', :hash, 'ADMIN_EMPRESA'
                    FROM empresa e JOIN usuario u ON u.empresa_id = e.id
                    WHERE e.nit = 'BUSTRACK-DEMO' AND u.username = 'planillero.demo'
                    """).param("hash", codificador.encode(passwordAdmin)).update();
        }
    }

    private void validarPassword(String valor, String variable) {
        if (valor.isBlank() || valor.length() < 12 || valor.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException(variable + " debe tener al menos 12 caracteres y hasta 72 bytes.");
        }
    }

    private void crearDatosOperativos() {
        jdbc.sql("""
                WITH empresa_demo AS (
                    INSERT INTO empresa (nombre, nit) VALUES ('Empresa ficticia DEMO', 'BUSTRACK-DEMO') RETURNING id
                ), planillero AS (
                    INSERT INTO usuario (empresa_id, username, password_hash, rol)
                    SELECT id, 'planillero.demo', :hash, 'PLANILLERO' FROM empresa_demo RETURNING id
                ), vehiculos AS (
                    INSERT INTO vehiculo (empresa_id, placa, numero_interno)
                    SELECT id, placa, interno FROM empresa_demo
                    CROSS JOIN (VALUES ('DEMO001', '001'), ('DEMO002', '002')) AS datos(placa, interno)
                ), ruta_demo AS (
                    INSERT INTO ruta (empresa_id, codigo, nombre)
                    SELECT id, 'DEMO01', 'Ruta ficticia DEMO' FROM empresa_demo RETURNING id
                ), sentidos AS (
                    INSERT INTO ruta_sentido (ruta_id, sentido)
                    SELECT id, sentido FROM ruta_demo CROSS JOIN (VALUES ('IDA'), ('VUELTA')) AS datos(sentido)
                    RETURNING id, sentido
                ), reloj AS (
                    INSERT INTO punto_control (empresa_propietaria_id, nombre)
                    SELECT id, 'Reloj DEMO' FROM empresa_demo RETURNING id
                ), vinculos AS (
                    INSERT INTO ruta_punto_control (ruta_sentido_id, punto_control_id, orden, tipo)
                    SELECT sentidos.id, reloj.id, 1, 'RELOJ' FROM sentidos CROSS JOIN reloj RETURNING id, ruta_sentido_id
                ), objetivos AS (
                    INSERT INTO config_intervalo (ruta_sentido_id, segundo_inicio, segundo_fin, vigencia_desde, intervalo_seg)
                    SELECT id, 0, 86400, DATE '2020-01-01', CASE sentido WHEN 'IDA' THEN 240 ELSE 480 END FROM sentidos
                )
                INSERT INTO asignacion_planillero (usuario_id, ruta_punto_control_id, desde)
                SELECT planillero.id, vinculos.id, TIMESTAMPTZ '2020-01-01 00:00:00+00'
                FROM planillero CROSS JOIN vinculos
                """).param("hash", codificador.encode(password)).update();
    }
}
