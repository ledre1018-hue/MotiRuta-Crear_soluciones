package com.bustrack.planilla;

import com.bustrack.auth.Usuarios;
import com.bustrack.shared.Pagina;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/planillas")
class PlanillaController {
    private final Planillas planillas;
    private final Usuarios usuarios;

    PlanillaController(Planillas planillas, Usuarios usuarios) {
        this.planillas = planillas;
        this.usuarios = usuarios;
    }

    @PostMapping
    ResponseEntity<Planillas.Planilla> abrir(Authentication sesion, @Valid @RequestBody Apertura datos) {
        var planilla = planillas.abrir(usuarios.actual(sesion), datos.puntoControlId());
        return ResponseEntity.created(URI.create("/api/v1/planillas/" + planilla.id())).body(planilla);
    }

    @GetMapping("/{id}")
    Planillas.Planilla consultar(Authentication sesion, @PathVariable long id) {
        return planillas.propia(usuarios.actual(sesion), id, false);
    }

    @GetMapping
    Pagina<Planillas.Planilla> listar(Authentication sesion, @RequestParam(defaultValue = "ABIERTA") Planillas.Estado estado,
                                      @RequestParam(required = false) Long puntoControlId,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        return planillas.listar(usuarios.actual(sesion), estado, puntoControlId, page, size);
    }

    record Apertura(@NotNull @Positive Long puntoControlId) {}

    @GetMapping("/{id}/resumen")
    Planillas.Resumen resumen(Authentication sesion, @PathVariable long id) {
        return planillas.resumen(usuarios.actual(sesion), id);
    }

    @PostMapping("/{id}/cierre")
    Planillas.Planilla cerrar(Authentication sesion, @PathVariable long id, @Valid @RequestBody Cierre datos) {
        return planillas.cerrar(usuarios.actual(sesion), id, datos.version());
    }

    record Cierre(@NotNull @PositiveOrZero Long version) {}
}
