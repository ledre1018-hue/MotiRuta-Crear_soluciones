package com.bustrack.viaje;

import com.bustrack.auth.Usuarios;
import com.bustrack.shared.Pagina;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class ViajesController {
    private final Usuarios usuarios;
    private final Viajes viajes;

    ViajesController(Usuarios usuarios, Viajes viajes) {
        this.usuarios = usuarios;
        this.viajes = viajes;
    }

    @PostMapping("/viajes")
    ResponseEntity<Viajes.Salida> salir(Authentication sesion, @RequestHeader("Idempotency-Key") UUID operacion,
                                        @Valid @RequestBody Despacho datos) {
        var resultado = viajes.salir(usuarios.actual(sesion), operacion, datos.planillaId(), datos.rutaSentidoId(), datos.vehiculoId());
        return ResponseEntity.status(resultado.creada() ? HttpStatus.CREATED : HttpStatus.OK).body(resultado.salida());
    }

    @GetMapping("/ruta-puntos-control/{id}/esperadas")
    Pagina<Viajes.Esperada> esperadas(Authentication sesion, @PathVariable long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return viajes.esperadas(usuarios.actual(sesion), id, page, size);
    }

    record Despacho(@Positive Long planillaId, @NotNull @Positive Long rutaSentidoId,
                    @NotNull @Positive Long vehiculoId) {}
}
