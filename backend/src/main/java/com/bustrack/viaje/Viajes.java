package com.bustrack.viaje;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.control.ServiciosAsignados;
import com.bustrack.planilla.Planillas;
import com.bustrack.shared.ErrorApi;
import com.bustrack.shared.Operaciones;
import com.bustrack.shared.Pagina;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Viajes {
    private static final String ESPERADAS = """
            WHERE j.ruta_sentido_id = :sentido AND v.empresa_id = :empresa AND j.estado = 'ACTIVO'
              AND j.salida <= :ahora AND j.orden_origen < :orden
              AND NOT EXISTS (SELECT 1 FROM paso p WHERE p.viaje_id = j.id AND p.estado = 'VALIDO'
                              AND p.ruta_punto_control_id = :destino)
            """;

    private final JdbcClient jdbc;
    private final Planillas planillas;
    private final ServiciosAsignados servicios;
    private final Operaciones operaciones;
    private final Clock reloj;

    Viajes(JdbcClient jdbc, Planillas planillas, ServiciosAsignados servicios, Operaciones operaciones, Clock reloj) {
        this.jdbc = jdbc;
        this.planillas = planillas;
        this.servicios = servicios;
        this.operaciones = operaciones;
        this.reloj = reloj;
    }

    @Transactional
    Resultado salir(Identidad usuario, UUID operacion, Long planillaId, long sentido, long vehiculo) {
        usuario.exigirPlanillero();
        operaciones.bloquear(operacion);
        String hash = Operaciones.huella("REGISTRAR_SALIDA|" + planillaId + "|" + sentido + "|" + vehiculo);
        var anterior = operaciones.resultado(usuario, operacion, hash, Salida.class);
        if (anterior.isPresent()) {
            var salida = anterior.get();
            var planillaOriginal = planillas.propia(usuario, salida.planillaId(), false);
            servicios.exigirDespacho(usuario, planillaOriginal.puntoControlId(), sentido, OffsetDateTime.now(reloj));
            return new Resultado(salida, false);
        }
        var inicio = OffsetDateTime.now(reloj);
        long turno = planillaId == null ? servicios.planillaDeDespacho(usuario, sentido, inicio) : planillaId;
        var planilla = planillas.propia(usuario, turno, true);
        if (!planilla.estado().equals("ABIERTA")) {
            throw new ErrorApi(HttpStatus.CONFLICT, "PLANILLA_CERRADA", "La planilla está cerrada.");
        }
        var despacho = servicios.exigirDespacho(usuario, planilla.puntoControlId(), sentido, OffsetDateTime.now(reloj));
        var activo = jdbc.sql("SELECT id FROM vehiculo WHERE id = :id AND empresa_id = :empresa AND activo FOR UPDATE")
                .param("id", vehiculo).param("empresa", usuario.empresaId()).query(Long.class).optional();
        if (activo.isEmpty()) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VEHICULO_INCOMPATIBLE", "Seleccione un vehículo activo de su empresa.");
        }
        jdbc.sql("SELECT id FROM ruta_punto_control WHERE id = :id FOR SHARE")
                .param("id", despacho.id()).query(Long.class).single();
        var ahora = OffsetDateTime.now(reloj).truncatedTo(ChronoUnit.MICROS);
        despacho = servicios.exigirDespacho(usuario, planilla.puntoControlId(), sentido, ahora);
        if (ahora.isBefore(planilla.apertura())) {
            throw new ErrorApi(HttpStatus.CONFLICT, "HORA_FUERA_DE_TURNO", "La hora del servidor es anterior a la apertura.");
        }
        finalizarAnterior(vehiculo, ahora);
        var salida = jdbc.sql("""
                INSERT INTO viaje (vehiculo_id, ruta_sentido_id, ruta_punto_control_id, planilla_id, usuario_id,
                                   salida, orden_origen, distancia_origen_km)
                VALUES (:vehiculo, :sentido, :vinculo, :planilla, :usuario, :salida, :orden, :distancia)
                RETURNING id, vehiculo_id, ruta_sentido_id, ruta_punto_control_id, planilla_id, salida, estado
                """).param("vehiculo", vehiculo).param("sentido", sentido).param("vinculo", despacho.id())
                .param("planilla", planilla.id()).param("usuario", usuario.id()).param("salida", ahora)
                .param("orden", despacho.orden()).param("distancia", despacho.distanciaOrigenKm()).query(Salida.class).single();
        operaciones.guardarSalida(usuario, operacion, hash, salida.id(), salida, ahora);
        return new Resultado(salida, true);
    }

    private void finalizarAnterior(long vehiculo, OffsetDateTime ahora) {
        boolean demasiadoPronto = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM viaje j WHERE j.vehiculo_id = :vehiculo AND j.estado = 'ACTIVO'
                    AND (j.salida > :ahora OR EXISTS (SELECT 1 FROM paso p
                        WHERE p.viaje_id = j.id AND p.estado = 'VALIDO' AND p.hora_evento > :ahora)))
                """).param("vehiculo", vehiculo).param("ahora", ahora).query(Boolean.class).single();
        if (demasiadoPronto) {
            throw new ErrorApi(HttpStatus.CONFLICT, "SALIDA_ANTERIOR_A_VIAJE", "La hora precede a la salida o a un paso del viaje actual.");
        }
        jdbc.sql("UPDATE viaje SET estado = 'FINALIZADO', fin = :ahora WHERE vehiculo_id = :vehiculo AND estado = 'ACTIVO'")
                .param("vehiculo", vehiculo).param("ahora", ahora).update();
    }

    public void exigirCompatible(Identidad usuario, long viaje, long vehiculo, long sentido, OffsetDateTime hora) {
        boolean compatible = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM viaje j JOIN vehiculo v ON v.id = j.vehiculo_id
                    WHERE j.id = :id AND j.vehiculo_id = :vehiculo AND v.empresa_id = :empresa
                      AND j.ruta_sentido_id = :sentido AND j.salida <= :hora AND (j.fin IS NULL OR :hora <= j.fin))
                """).param("id", viaje).param("vehiculo", vehiculo).param("empresa", usuario.empresaId())
                .param("sentido", sentido).param("hora", hora).query(Boolean.class).single();
        if (!compatible) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VIAJE_INCOMPATIBLE",
                    "El viaje no corresponde al vehículo, sentido u hora. Elige un viaje compatible o registra el paso sin viaje.");
        }
    }

    public OffsetDateTime ultimaSalida(long vinculo, OffsetDateTime ahora) {
        return jdbc.sql("SELECT salida FROM viaje WHERE ruta_punto_control_id = :vinculo AND salida <= :ahora ORDER BY salida DESC LIMIT 1")
                .param("vinculo", vinculo).param("ahora", ahora)
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class)).optional().orElse(null);
    }

    Pagina<Esperada> esperadas(Identidad usuario, long vinculo, int page, int size) {
        var ahora = OffsetDateTime.now(reloj);
        var destino = usuario.rol().equals("ADMIN_EMPRESA") ? servicios.exigirVinculoEmpresa(usuario, vinculo)
                : servicios.exigirVinculo(usuario, vinculo, null, ahora);
        int offset = Pagina.desplazamiento(page, size);
        var items = filtrar("""
                SELECT j.id AS viaje_id, v.id AS vehiculo_id, v.placa, v.numero_interno, j.salida,
                       CASE WHEN d.distancia_origen_km >= j.distancia_origen_km AND c.velocidad_kmh > 0
                            THEN j.salida + make_interval(secs => round((d.distancia_origen_km - j.distancia_origen_km)
                                                                        * 3600 / c.velocidad_kmh)::double precision)
                       END AS eta
                FROM viaje j JOIN vehiculo v ON v.id = j.vehiculo_id
                JOIN ruta_punto_control d ON d.id = :destino
                CROSS JOIN LATERAL (SELECT j.salida AT TIME ZONE 'America/Bogota' AS salida_local) l
                LEFT JOIN LATERAL (
                    SELECT velocidad_kmh FROM config_intervalo
                    WHERE ruta_sentido_id = :sentido AND (ruta_punto_control_id IS NULL OR ruta_punto_control_id = :destino)
                      AND vigencia_desde <= l.salida_local::date
                      AND (vigencia_hasta IS NULL OR l.salida_local::date < vigencia_hasta)
                      AND segundo_inicio <= floor(extract(epoch FROM l.salida_local::time))
                      AND floor(extract(epoch FROM l.salida_local::time)) < segundo_fin
                    ORDER BY ruta_punto_control_id NULLS LAST LIMIT 1
                ) c ON true
                """ + ESPERADAS + " ORDER BY eta NULLS LAST, j.salida, j.id LIMIT :size OFFSET :offset",
                usuario, destino, ahora).param("size", size).param("offset", offset).query(Esperada.class).list();
        long total = filtrar("SELECT count(*) FROM viaje j JOIN vehiculo v ON v.id = j.vehiculo_id " + ESPERADAS,
                usuario, destino, ahora).query(Long.class).single();
        return new Pagina<>(items, page, size, total);
    }

    private JdbcClient.StatementSpec filtrar(String sql, Identidad usuario, ServiciosAsignados.Vinculo destino,
                                             OffsetDateTime ahora) {
        return jdbc.sql(sql).param("sentido", destino.rutaSentidoId()).param("empresa", usuario.empresaId())
                .param("ahora", ahora).param("orden", destino.orden()).param("destino", destino.id());
    }

    record Salida(long id, long vehiculoId, long rutaSentidoId, long rutaPuntoControlId, long planillaId,
                  OffsetDateTime salida, String estado) {}
    record Resultado(Salida salida, boolean creada) {}
    record Esperada(long viajeId, long vehiculoId, String placa, String numeroInterno, OffsetDateTime salida, OffsetDateTime eta) {}
}
