package com.bustrack.paso;

import com.bustrack.auth.Usuarios;
import com.bustrack.auth.Usuarios.Identidad;
import com.bustrack.shared.ErrorApi;
import com.bustrack.shared.Operaciones;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
class SincronizacionController {
    private final Usuarios usuarios;
    private final Pasos pasos;
    private final Operaciones operaciones;
    private final ObjectMapper json;
    private final Validator validador;

    SincronizacionController(Usuarios usuarios, Pasos pasos, Operaciones operaciones, ObjectMapper json, Validator validador) {
        this.usuarios = usuarios;
        this.pasos = pasos;
        this.operaciones = operaciones;
        this.json = json;
        this.validador = validador;
    }

    @PostMapping("/api/v1/sincronizacion/operaciones")
    Respuesta sincronizar(Authentication sesion, @Valid @RequestBody Lote lote) {
        var usuario = usuarios.actual(sesion);
        usuario.exigirPlanillero();
        var resultados = new ArrayList<Resultado>();
        var resueltas = new HashMap<UUID, Boolean>();
        for (var entrada : lote.operaciones()) {
            var dependeDe = entrada.dependeDe() == null ? List.<UUID>of() : entrada.dependeDe();
            boolean pendiente = dependeDe.stream().anyMatch(id -> id.equals(entrada.operacionId())
                    || !resueltas.computeIfAbsent(id, clave -> operaciones.aplicada(usuario, clave)));
            var resultado = pendiente ? new Resultado(entrada.operacionId(), "DEPENDENCIA_PENDIENTE", 409, null,
                    "DEPENDENCIA_PENDIENTE", "Primero debe sincronizarse la operación anterior.") : aplicar(usuario, entrada);
            resueltas.put(entrada.operacionId(), resultado.recursoId() != null);
            resultados.add(resultado);
        }
        return new Respuesta(resultados);
    }

    private Resultado aplicar(Identidad usuario, Entrada entrada) {
        var operacion = entrada.operacionId();
        try {
            var resultado = switch (entrada.tipo()) {
                case "REGISTRAR_PASO" -> pasos.registrar(usuario, operacion, datos(entrada, RegistroPaso.class));
                case "CORREGIR_PASO" -> pasos.corregir(usuario, pasoId(entrada), operacion, datos(entrada, PasoController.Correccion.class));
                case "ANULAR_PASO" -> pasos.anular(usuario, pasoId(entrada), operacion, datos(entrada, PasoController.Anulacion.class));
                default -> throw new IllegalArgumentException("Tipo de operación inválido");
            };
            return new Resultado(operacion, resultado.creado() ? "APLICADA" : "YA_APLICADA",
                    resultado.creado() && entrada.tipo().equals("REGISTRAR_PASO") ? 201 : 200,
                    resultado.paso().id(), null, null);
        } catch (ErrorApi error) {
            int status = error.getStatusCode().value();
            var cuerpo = error.getBody();
            String estado = status == 409 ? "CONFLICTO" : "RECHAZADA";
            return new Resultado(operacion, estado, status, null, (String) cuerpo.getProperties().get("code"), cuerpo.getDetail());
        } catch (JacksonException | IllegalArgumentException error) {
            return new Resultado(operacion, "RECHAZADA", 400, null, "DATOS_INVALIDOS", "Revisa los datos de la operación.");
        }
    }

    private <T> T datos(Entrada entrada, Class<T> tipo) {
        var datos = json.treeToValue(entrada.payload(), tipo);
        if (datos == null || !validador.validate(datos).isEmpty()) throw new IllegalArgumentException("Datos inválidos");
        return datos;
    }

    private UUID pasoId(Entrada entrada) {
        return UUID.fromString(entrada.payload().path("pasoId").asString(""));
    }

    record Lote(@NotEmpty @Size(max = 50) List<@NotNull @Valid Entrada> operaciones) {}
    record Entrada(@NotNull UUID operacionId, @NotNull String tipo,
                   @Size(max = 50) List<@NotNull UUID> dependeDe, @NotNull JsonNode payload) {}
    record Respuesta(List<Resultado> resultados) {}
    record Resultado(UUID operacionId, String estado, int codigoHttp, UUID recursoId, String codigo, String detalle) {}
}
