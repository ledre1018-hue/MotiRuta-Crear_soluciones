package com.bustrack.paso;

import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.control.ServiciosAsignados;
import com.bustrack.planilla.Planillas;
import com.bustrack.shared.ErrorApi;
import com.bustrack.shared.Operaciones;
import com.bustrack.shared.Pagina;
import com.bustrack.viaje.Viajes;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
class Pasos {
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final String CAMPOS = """
            p.id, p.planilla_id, p.ruta_punto_control_id, p.vehiculo_id, p.viaje_id,
            p.hora_evento, p.hora_recepcion,
            p.intervalo_real_seg AS intervalo_real_segundos, p.objetivo_seg AS intervalo_objetivo_segundos,
            p.estado_intervalo, p.estado, p.version
            """;

    private final JdbcClient jdbc;
    private final Planillas planillas;
    private final ServiciosAsignados servicios;
    private final Clock reloj;
    private final ObjectMapper json;
    private final Operaciones operaciones;
    private final Viajes viajes;

    Pasos(JdbcClient jdbc, Planillas planillas, ServiciosAsignados servicios, Clock reloj, ObjectMapper json,
          Operaciones operaciones, Viajes viajes) {
        this.jdbc = jdbc;
        this.planillas = planillas;
        this.servicios = servicios;
        this.reloj = reloj;
        this.json = json;
        this.operaciones = operaciones;
        this.viajes = viajes;
    }

    @Transactional
    Resultado registrar(Identidad usuario, UUID operacion, RegistroPaso datos) {
        usuario.exigirPlanillero();
        boolean offline = datos.origen().equals("MANUAL_OFFLINE");
        if (offline != (datos.horaEvento() != null) || (!offline && datos.desfaseMs() != null)) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "HORA_EVENTO_INVALIDA",
                    "Indica la hora del dispositivo únicamente para un paso sin conexión.");
        }
        var horaOffline = offline ? datos.horaEvento().truncatedTo(ChronoUnit.MICROS) : null;
        operaciones.bloquear(operacion);
        operaciones.bloquearPaso(datos.id());
        var planilla = planillas.propia(usuario, datos.planillaId(), true);
        String carga = String.join("|", "REGISTRAR_PASO", datos.id().toString(), datos.planillaId().toString(),
                datos.rutaPuntoControlId().toString(), datos.vehiculoId().toString(), datos.origen());
        if (offline) carga += "|" + horaOffline.toInstant();
        String hash = Operaciones.huella(datos.viajeId() == null ? carga : carga + "|" + datos.viajeId());
        var reintento = operaciones.resultado(usuario, operacion, hash, Paso.class);
        if (reintento.isPresent()) {
            return new Resultado(reintento.get(), false);
        }
        var porPaso = operaciones.registroDePaso(usuario, datos.id(), hash, Paso.class);
        if (porPaso.isPresent()) {
            var paso = porPaso.get();
            operaciones.guardarPaso(usuario, operacion, "REGISTRAR_PASO", hash, paso.id(), paso, OffsetDateTime.now(reloj));
            return new Resultado(paso, false);
        }
        if (!planilla.estado().equals("ABIERTA")) {
            throw new ErrorApi(HttpStatus.CONFLICT, "PLANILLA_CERRADA", "La planilla está cerrada.");
        }
        servicios.exigirVinculo(usuario, datos.rutaPuntoControlId(), planilla.puntoControlId(),
                offline ? horaOffline : OffsetDateTime.now(reloj));
        bloquearVehiculo(usuario, datos.vehiculoId(), true);
        bloquearVinculos(datos.rutaPuntoControlId(), datos.rutaPuntoControlId());
        var ahora = OffsetDateTime.now(reloj).truncatedTo(ChronoUnit.MICROS);
        var hora = offline ? horaOffline : ahora;
        var vinculo = servicios.exigirVinculo(usuario, datos.rutaPuntoControlId(), planilla.puntoControlId(), hora);
        if (hora.isBefore(planilla.apertura()) || hora.isAfter(ahora)) {
            throw new ErrorApi(HttpStatus.CONFLICT, "HORA_FUERA_DE_TURNO",
                    "La hora del paso debe estar entre la apertura de la planilla y la hora actual del servidor.");
        }
        if (datos.viajeId() != null) {
            viajes.exigirCompatible(usuario, datos.viajeId(), datos.vehiculoId(), vinculo.rutaSentidoId(), hora);
        }
        var config = objetivo(vinculo, hora);
        var intervalo = intervaloAnterior(vinculo.id(), hora, datos.id());
        var paso = insertar(usuario, datos, hora, ahora, config, intervalo);
        recalcularSucesor(usuario, paso, ahora);
        operaciones.guardarPaso(usuario, operacion, "REGISTRAR_PASO", hash, paso.id(), paso, ahora);
        return new Resultado(paso, true);
    }

    @Transactional
    Resultado corregir(Identidad usuario, UUID id, UUID operacion, PasoController.Correccion datos) {
        var hora = datos.horaEvento() == null ? null : datos.horaEvento().toInstant();
        var viaje = datos.viajeId();
        boolean cambiarViaje = viaje != null && !viaje.isMissingNode();
        Long viajeId = null;
        if (cambiarViaje && !viaje.isNull()) {
            if (!viaje.isIntegralNumber() || !viaje.canConvertToLong() || viaje.asLong() <= 0) {
                throw new ErrorApi(HttpStatus.BAD_REQUEST, "VIAJE_INVALIDO", "Indica un identificador de viaje positivo o null.");
            }
            viajeId = viaje.asLong();
        }
        String motivo = datos.motivo().strip();
        String carga = String.join("|", "CORREGIR_PASO", id.toString(), datos.version().toString(),
                Objects.toString(datos.vehiculoId(), ""), Objects.toString(datos.rutaPuntoControlId(), ""), Objects.toString(hora, ""));
        String hash = Operaciones.huella((cambiarViaje ? "VIAJE=" + viajeId + "|" : "") + carga + "|" + motivo);
        return modificar(usuario, id, operacion, hash, new Cambio("CORREGIR_PASO", "CORRECCION", motivo,
                datos.version(), datos.vehiculoId(), datos.rutaPuntoControlId(), datos.horaEvento(), cambiarViaje, viajeId));
    }

    @Transactional
    Resultado anular(Identidad usuario, UUID id, UUID operacion, PasoController.Anulacion datos) {
        String motivo = datos.motivo().strip();
        String hash = Operaciones.huella(String.join("|", "ANULAR_PASO", id.toString(), datos.version().toString(), motivo));
        return modificar(usuario, id, operacion, hash, new Cambio("ANULAR_PASO", "ANULACION", motivo,
                datos.version(), null, null, null, false, null));
    }

    private Resultado modificar(Identidad usuario, UUID id, UUID operacion, String hash, Cambio cambio) {
        usuario.exigirPlanillero();
        operaciones.bloquear(operacion);
        var planilla = planillas.propia(usuario, consultar(usuario, id).planillaId(), true);
        var paso = consultar(usuario, id);
        var ahora = OffsetDateTime.now(reloj).truncatedTo(ChronoUnit.MICROS);
        long origen = paso.rutaPuntoControlId();
        long destino = Objects.requireNonNullElse(cambio.vinculo(), origen);
        var reintento = operaciones.resultado(usuario, operacion, hash, Paso.class);
        if (reintento.isPresent()) {
            var resultado = reintento.get();
            servicios.exigirVinculo(usuario, origen, planilla.puntoControlId(), ahora);
            servicios.exigirVinculo(usuario, resultado.rutaPuntoControlId(), planilla.puntoControlId(), ahora);
            return new Resultado(resultado, false);
        }
        if (!planilla.estado().equals("ABIERTA")) {
            throw new ErrorApi(HttpStatus.CONFLICT, "PLANILLA_CERRADA", "La planilla está cerrada.");
        }
        servicios.exigirVinculo(usuario, origen, planilla.puntoControlId(), ahora);
        servicios.exigirVinculo(usuario, destino, planilla.puntoControlId(), ahora);
        long vehiculo = Objects.requireNonNullElse(cambio.vehiculo(), paso.vehiculoId());
        boolean reemplazarVehiculo = vehiculo != paso.vehiculoId();
        if (reemplazarVehiculo || paso.viajeId() != null || cambio.viaje() != null) {
            bloquearVehiculo(usuario, vehiculo, reemplazarVehiculo);
        }
        bloquearVinculos(origen, destino);
        ahora = OffsetDateTime.now(reloj).truncatedTo(ChronoUnit.MICROS);
        servicios.exigirVinculo(usuario, origen, planilla.puntoControlId(), ahora);
        var servicio = servicios.exigirVinculo(usuario, destino, planilla.puntoControlId(), ahora);
        paso = consultar(usuario, id);
        if (paso.version() != cambio.version()) {
            throw new ErrorApi(HttpStatus.CONFLICT, "VERSION_CONFLICT", "El paso cambió. Revisa sus datos actuales.");
        }
        if (!paso.estado().equals("VALIDO")) {
            throw new ErrorApi(HttpStatus.CONFLICT, "PASO_ANULADO", "El paso ya está anulado.");
        }
        var hora = Objects.requireNonNullElse(cambio.hora(), paso.horaEvento()).truncatedTo(ChronoUnit.MICROS);
        boolean anular = cambio.auditoria().equals("ANULACION");
        boolean mover = destino != origen || !hora.isEqual(paso.horaEvento());
        var viaje = cambio.cambiarViaje() ? cambio.viaje() : paso.viajeId();
        if (!anular && !mover && !reemplazarVehiculo && Objects.equals(viaje, paso.viajeId())) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "PASO_SIN_CAMBIOS", "Indica un dato distinto para corregir el paso.");
        }
        if (mover && (hora.isBefore(planilla.apertura()) || hora.isAfter(ahora))) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "HORA_FUERA_DE_TURNO",
                    "La hora debe estar entre la apertura de la planilla y la hora actual del servidor.");
        }
        if (!anular && viaje != null) {
            viajes.exigirCompatible(usuario, viaje, vehiculo, servicio.rutaSentidoId(), hora);
        }

        guardarCambio(usuario, paso, cambio, vehiculo, viaje, servicio, hora, ahora, anular, mover);
        var actualizado = consultar(usuario, id);
        if (anular || mover) {
            recalcularSucesor(usuario, paso, ahora);
        }
        if (mover) {
            recalcularSucesor(usuario, actualizado, ahora);
        }
        operaciones.guardarPaso(usuario, operacion, cambio.operacion(), hash, actualizado.id(), actualizado, ahora);
        return new Resultado(actualizado, true);
    }

    private void guardarCambio(Identidad usuario, Paso paso, Cambio cambio, long vehiculo, Long viaje,
                               ServiciosAsignados.Vinculo servicio, OffsetDateTime hora, OffsetDateTime ahora,
                               boolean anular, boolean mover) {
        var config = mover ? objetivo(servicio, hora) : new Configuracion(null, null);
        var objetivo = config.objetivo();
        var real = mover ? intervaloAnterior(servicio.id(), hora, paso.id()) : null;
        var estado = CalculadorIntervalo.clasificar(real, objetivo);
        jdbc.sql("""
                WITH antes AS MATERIALIZED (SELECT p.* FROM paso p WHERE p.id = :id),
                despues AS (
                    UPDATE paso p SET vehiculo_id = :vehiculo, ruta_punto_control_id = :vinculo, viaje_id = :viaje,
                        hora_evento = :hora, estado = :validez, version = p.version + 1,
                        config_intervalo_id = CASE WHEN :mover THEN :config ELSE p.config_intervalo_id END,
                        objetivo_seg = CASE WHEN :mover THEN :objetivo ELSE p.objetivo_seg END,
                        umbral_inferior = CASE WHEN :mover THEN :inferior ELSE p.umbral_inferior END,
                        umbral_superior = CASE WHEN :mover THEN :superior ELSE p.umbral_superior END,
                        intervalo_real_seg = CASE WHEN :mover THEN :real ELSE p.intervalo_real_seg END,
                        estado_intervalo = CASE WHEN :mover THEN :estado ELSE p.estado_intervalo END
                    FROM antes WHERE p.id = antes.id RETURNING p.*
                )
                INSERT INTO auditoria_paso (paso_id, usuario_id, tipo, motivo, datos_antes, datos_despues, fecha)
                SELECT antes.id, :usuario, :tipo, :motivo, to_jsonb(antes), to_jsonb(despues), :ahora
                FROM antes JOIN despues USING (id)
                """).param("id", paso.id()).param("vehiculo", vehiculo).param("viaje", viaje).param("vinculo", servicio.id())
                .param("hora", hora).param("validez", anular ? "ANULADO" : "VALIDO").param("mover", mover)
                .param("config", config.id()).param("objetivo", objetivo == null ? null : objetivo.segundos())
                .param("inferior", objetivo == null ? null : objetivo.inferior())
                .param("superior", objetivo == null ? null : objetivo.superior())
                .param("real", real == null ? null : real.getSeconds()).param("estado", estado.name())
                .param("usuario", usuario.id()).param("tipo", cambio.auditoria()).param("motivo", cambio.motivo())
                .param("ahora", ahora).update();
    }

    Paso consultar(Identidad usuario, UUID id) {
        // Lectura: propietario o ADMIN_EMPRESA de la misma empresa.
        // Las escrituras (modificar) exigen PLANILLERO antes de llegar aquí.
        return jdbc.sql("SELECT " + CAMPOS + """
                 FROM paso p JOIN usuario titular ON titular.id = p.usuario_id
                WHERE p.id = :id AND (p.usuario_id = :usuario
                    OR (:administrador AND titular.empresa_id = :empresa))
                """).param("id", id).param("usuario", usuario.id())
                .param("administrador", usuario.rol().equals("ADMIN_EMPRESA"))
                .param("empresa", usuario.empresaId()).query(Paso.class).optional()
                .orElseThrow(() -> new ErrorApi(HttpStatus.NOT_FOUND, "PASO_NO_ENCONTRADO", "No se encontró el paso."));
    }

    Pagina<EventoAuditoria> auditoria(Identidad usuario, UUID id, int page, int size) {
        usuario.exigirAdministrador();
        int offset = Pagina.desplazamiento(page, size);
        String alcance = " FROM paso p JOIN usuario titular ON titular.id = p.usuario_id"
                + " WHERE p.id = :id AND titular.empresa_id = :empresa";
        if (jdbc.sql("SELECT p.id" + alcance).param("id", id).param("empresa", usuario.empresaId())
                .query(UUID.class).optional().isEmpty()) {
            throw new ErrorApi(HttpStatus.NOT_FOUND, "PASO_NO_ENCONTRADO", "No se encontró el paso.");
        }
        var items = jdbc.sql("""
                SELECT a.id, a.tipo, a.motivo, a.usuario_id, actor.username, a.fecha, a.datos_antes, a.datos_despues
                FROM auditoria_paso a LEFT JOIN usuario actor ON actor.id = a.usuario_id
                WHERE a.paso_id = :id ORDER BY a.fecha DESC, a.id DESC LIMIT :size OFFSET :offset
                """).param("id", id).param("size", size).param("offset", offset)
                .query((rs, row) -> new EventoAuditoria(rs.getLong("id"), rs.getString("tipo"), rs.getString("motivo"),
                        rs.getObject("usuario_id", Long.class), rs.getString("username"),
                        rs.getObject("fecha", OffsetDateTime.class), json.readTree(rs.getString("datos_antes")),
                        json.readTree(rs.getString("datos_despues")))).list();
        long total = jdbc.sql("SELECT count(*) FROM auditoria_paso WHERE paso_id = :id")
                .param("id", id).query(Long.class).single();
        return new Pagina<>(items, page, size, total);
    }

    Pagina<PasoListado> listar(Identidad usuario, long planillaId, Long vinculo, int page, int size) {
        planillas.lectura(usuario, planillaId);
        int offset = Pagina.desplazamiento(page, size);
        String filtro = " WHERE p.planilla_id = :planilla AND (CAST(:vinculo AS bigint) IS NULL OR p.ruta_punto_control_id = :vinculo)";
        var items = jdbc.sql("SELECT " + CAMPOS + """
                , v.placa, v.numero_interno FROM paso p JOIN vehiculo v ON v.id = p.vehiculo_id
                """ + filtro + " ORDER BY p.hora_evento DESC, p.id DESC LIMIT :size OFFSET :offset")
                .param("planilla", planillaId).param("vinculo", vinculo).param("size", size).param("offset", offset)
                .query(PasoListado.class).list();
        long total = jdbc.sql("SELECT count(*) FROM paso p" + filtro)
                .param("planilla", planillaId).param("vinculo", vinculo).query(Long.class).single();
        return new Pagina<>(items, page, size, total);
    }

    EstadoVinculo estadoVinculo(Identidad usuario, long id) {
        usuario.exigirPlanillero();
        var ahora = OffsetDateTime.now(reloj);
        var vinculo = servicios.exigirVinculo(usuario, id, null, ahora);
        var objetivo = objetivo(vinculo, ahora).objetivo();
        var ultimo = jdbc.sql("""
                SELECT hora_evento FROM paso WHERE ruta_punto_control_id = :vinculo AND estado = 'VALIDO'
                ORDER BY hora_evento DESC, id DESC LIMIT 1
                """).param("vinculo", vinculo.id()).query((rs, row) -> rs.getObject(1, OffsetDateTime.class))
                .optional().orElse(null);
        var salida = vinculo.tipo().equals("DESPACHO") ? viajes.ultimaSalida(vinculo.id(), ahora) : null;
        var sugerida = salida != null && objetivo != null ? salida.plusSeconds(objetivo.segundos()) : null;
        return new EstadoVinculo(ahora, ultimo, objetivo == null ? null : objetivo.segundos(), salida, sugerida);
    }

    private Configuracion objetivo(ServiciosAsignados.Vinculo vinculo, OffsetDateTime ahora) {
        var local = ahora.atZoneSameInstant(BOGOTA);
        return jdbc.sql("""
                SELECT id, intervalo_seg, umbral_inferior, umbral_superior FROM config_intervalo
                WHERE ruta_sentido_id = :sentido
                  AND (ruta_punto_control_id IS NULL OR ruta_punto_control_id = :vinculo)
                  AND :fecha >= vigencia_desde AND (vigencia_hasta IS NULL OR :fecha < vigencia_hasta)
                  AND :segundo >= segundo_inicio AND :segundo < segundo_fin
                ORDER BY ruta_punto_control_id NULLS LAST LIMIT 1
                """).param("vinculo", vinculo.id()).param("sentido", vinculo.rutaSentidoId())
                .param("fecha", local.toLocalDate()).param("segundo", local.toLocalTime().toSecondOfDay())
                .query((rs, row) -> new Configuracion(rs.getLong("id"), new CalculadorIntervalo.Objetivo(
                        rs.getInt("intervalo_seg"), rs.getBigDecimal("umbral_inferior"), rs.getBigDecimal("umbral_superior"))))
                .optional().orElse(new Configuracion(null, null));
    }

    private Paso insertar(Identidad usuario, RegistroPaso datos, OffsetDateTime hora, OffsetDateTime ahora,
                          Configuracion config, Duration intervalo) {
        var objetivo = config.objetivo();
        var estado = CalculadorIntervalo.clasificar(intervalo, objetivo);
        return jdbc.sql("""
                INSERT INTO paso AS p (id, planilla_id, ruta_punto_control_id, vehiculo_id, usuario_id, viaje_id,
                    hora_evento, hora_recepcion, origen, desfase_ms, config_intervalo_id, intervalo_real_seg, objetivo_seg,
                    umbral_inferior, umbral_superior, estado_intervalo)
                VALUES (:id, :planilla, :vinculo, :vehiculo, :usuario, :viaje, :hora, :ahora, :origen, :desfase,
                    :config, :real, :objetivo, :inferior, :superior, :estado)
                RETURNING
                """ + CAMPOS)
                .param("id", datos.id()).param("planilla", datos.planillaId())
                .param("vinculo", datos.rutaPuntoControlId()).param("vehiculo", datos.vehiculoId())
                .param("usuario", usuario.id()).param("viaje", datos.viajeId()).param("hora", hora).param("ahora", ahora)
                .param("origen", datos.origen()).param("desfase", datos.desfaseMs())
                .param("config", config.id()).param("real", intervalo == null ? null : intervalo.getSeconds())
                .param("objetivo", objetivo == null ? null : objetivo.segundos())
                .param("inferior", objetivo == null ? null : objetivo.inferior())
                .param("superior", objetivo == null ? null : objetivo.superior())
                .param("estado", estado.name()).query(Paso.class).single();
    }

    private void bloquearVehiculo(Identidad usuario, long id, boolean exigirActivo) {
        var vehiculo = jdbc.sql("""
                SELECT id FROM vehiculo WHERE id = :id AND empresa_id = :empresa AND (activo OR NOT :exigirActivo) FOR SHARE
                """).param("id", id).param("empresa", usuario.empresaId()).param("exigirActivo", exigirActivo)
                .query(Long.class).optional();
        if (vehiculo.isEmpty()) {
            throw new ErrorApi(HttpStatus.BAD_REQUEST, "VEHICULO_INCOMPATIBLE",
                    "Seleccione un vehículo activo de su empresa.");
        }
    }

    private void bloquearVinculos(long origen, long destino) {
        jdbc.sql("SELECT id FROM ruta_punto_control WHERE id IN (:origen, :destino) ORDER BY id FOR UPDATE")
                .param("origen", origen).param("destino", destino).query(Long.class).list();
    }

    private Duration intervaloAnterior(long vinculo, OffsetDateTime ahora, UUID id) {
        return jdbc.sql("""
                SELECT hora_evento FROM paso WHERE ruta_punto_control_id = :vinculo AND estado = 'VALIDO'
                  AND (hora_evento, id) < (:hora, :id) AND id <> :id
                ORDER BY hora_evento DESC, id DESC LIMIT 1
                """).param("vinculo", vinculo).param("hora", ahora).param("id", id)
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class)).optional()
                .map(hora -> Duration.between(hora, ahora)).orElse(null);
    }

    private void recalcularSucesor(Identidad usuario, Paso paso, OffsetDateTime ahora) {
        var siguiente = jdbc.sql("SELECT " + CAMPOS + """
                 , p.umbral_inferior, p.umbral_superior FROM paso p
                WHERE p.ruta_punto_control_id = :vinculo AND p.estado = 'VALIDO'
                  AND (p.hora_evento, p.id) > (:hora, :id) AND p.id <> :id
                ORDER BY p.hora_evento, p.id LIMIT 1
                """).param("vinculo", paso.rutaPuntoControlId()).param("hora", paso.horaEvento()).param("id", paso.id())
                .query((rs, row) -> {
                    Integer objetivo = rs.getObject("intervalo_objetivo_segundos", Integer.class);
                    var snapshot = objetivo == null ? null : new CalculadorIntervalo.Objetivo(objetivo,
                            rs.getBigDecimal("umbral_inferior"), rs.getBigDecimal("umbral_superior"));
                    return new Sucesor(rs.getObject("id", UUID.class),
                            rs.getObject("hora_evento", OffsetDateTime.class),
                            rs.getObject("intervalo_real_segundos", Long.class),
                            EstadoIntervalo.valueOf(rs.getString("estado_intervalo")), snapshot);
                }).optional();
        if (siguiente.isEmpty()) {
            return;
        }
        var sucesor = siguiente.get();
        var intervalo = intervaloAnterior(paso.rutaPuntoControlId(), sucesor.hora(), sucesor.id());
        Long real = intervalo == null ? null : intervalo.getSeconds();
        var estado = CalculadorIntervalo.clasificar(intervalo, sucesor.objetivo());
        if (Objects.equals(sucesor.real(), real) && sucesor.estado() == estado) {
            return;
        }
        jdbc.sql("""
                WITH antes AS MATERIALIZED (SELECT p.* FROM paso p WHERE p.id = :id),
                despues AS (
                    UPDATE paso p SET intervalo_real_seg = :real, estado_intervalo = :estado, version = p.version + 1
                    FROM antes WHERE p.id = antes.id RETURNING p.*
                )
                INSERT INTO auditoria_paso (paso_id, usuario_id, tipo, motivo, datos_antes, datos_despues, fecha)
                SELECT antes.id, :usuario, 'RECALCULO', 'Cambió el paso anterior de la secuencia',
                       to_jsonb(antes), to_jsonb(despues), :fecha FROM antes JOIN despues USING (id)
                """).param("id", sucesor.id()).param("real", real).param("estado", estado.name())
                .param("usuario", usuario.id()).param("fecha", ahora).update();
    }

    record Resultado(Paso paso, boolean creado) {}
    record EstadoVinculo(OffsetDateTime horaServidor, OffsetDateTime ultimoPaso, Integer intervaloObjetivoSegundos,
                         OffsetDateTime ultimaSalida, OffsetDateTime proximaSalidaSugerida) {}
    record EventoAuditoria(long id, String tipo, String motivo, Long usuarioId, String username,
                           OffsetDateTime fecha, JsonNode datosAntes, JsonNode datosDespues) {}
    record PasoListado(UUID id, long planillaId, long rutaPuntoControlId, long vehiculoId, Long viajeId,
                       OffsetDateTime horaEvento, OffsetDateTime horaRecepcion, Long intervaloRealSegundos,
                       Integer intervaloObjetivoSegundos, EstadoIntervalo estadoIntervalo, String estado, long version,
                       String placa, String numeroInterno) {}
    private record Configuracion(Long id, CalculadorIntervalo.Objetivo objetivo) {}
    private record Cambio(String operacion, String auditoria, String motivo, long version,
                          Long vehiculo, Long vinculo, OffsetDateTime hora, boolean cambiarViaje, Long viaje) {}
    private record Sucesor(UUID id, OffsetDateTime hora, Long real, EstadoIntervalo estado,
                           CalculadorIntervalo.Objetivo objetivo) {}
}
