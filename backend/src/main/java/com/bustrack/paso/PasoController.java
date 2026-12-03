package com.bustrack.paso;

import com.bustrack.auth.Usuarios;
import com.bustrack.shared.Pagina;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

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
}
