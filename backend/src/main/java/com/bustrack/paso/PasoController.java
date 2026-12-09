package com.bustrack.paso;

import com.bustrack.auth.Usuarios;
import com.bustrack.shared.Pagina;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1")
class PasoController {
    private final Pasos pasos;
    private final Usuarios usuarios;

    PasoController(Pasos pasos, Usuarios usuarios) {
        this.pasos = pasos;
        this.usuarios = usuarios;
    }

    @PostMapping("/pasos")
    ResponseEntity<Paso> registrar(Authentication sesion, @RequestHeader("Idempotency-Key") UUID operacion,
                                  @Valid @RequestBody RegistroPaso registro) {
        var resultado = pasos.registrar(usuarios.actual(sesion), operacion, registro);
        if (resultado.creado()) {
            return ResponseEntity.created(URI.create("/api/v1/pasos/" + resultado.paso().id())).body(resultado.paso());
        }
        return ResponseEntity.ok(resultado.paso());
    }

    @GetMapping("/pasos/{id}")
    Paso consultar(Authentication sesion, @PathVariable UUID id) {
        return pasos.consultar(usuarios.actual(sesion), id);
    }

    @PatchMapping("/pasos/{id}")
    Paso corregir(Authentication sesion, @PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID operacion,
                  @Valid @RequestBody Correccion datos) {
        return pasos.corregir(usuarios.actual(sesion), id, operacion, datos).paso();
    }

    @PostMapping("/pasos/{id}/anulaciones")
    Paso anular(Authentication sesion, @PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID operacion,
                @Valid @RequestBody Anulacion datos) {
        return pasos.anular(usuarios.actual(sesion), id, operacion, datos).paso();
    }

    @GetMapping("/pasos/{id}/auditoria")
    Pagina<Pasos.EventoAuditoria> auditoria(Authentication sesion, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return pasos.auditoria(usuarios.actual(sesion), id, page, size);
    }

    @GetMapping("/pasos")
    Pagina<Pasos.PasoListado> listar(Authentication sesion, @RequestParam long planillaId,
                         @RequestParam(required = false) Long rutaPuntoControlId,
                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return pasos.listar(usuarios.actual(sesion), planillaId, rutaPuntoControlId, page, size);
    }

    @GetMapping("/ruta-puntos-control/{id}/estado")
    Pasos.EstadoVinculo estado(Authentication sesion, @PathVariable long id) {
        return pasos.estadoVinculo(usuarios.actual(sesion), id);
    }

    record Correccion(@Positive Long vehiculoId, @Positive Long rutaPuntoControlId,
                      OffsetDateTime horaEvento, JsonNode viajeId,
                      @NotBlank @Size(max = 500) String motivo, @NotNull @PositiveOrZero Long version) {}

    record Anulacion(@NotBlank @Size(max = 500) String motivo, @NotNull @PositiveOrZero Long version) {}
}
