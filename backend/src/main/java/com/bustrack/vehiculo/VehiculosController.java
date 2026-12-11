package com.bustrack.vehiculo;

import com.bustrack.auth.Usuarios;
import com.bustrack.shared.Pagina;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/vehiculos")
class VehiculosController {
    private final Usuarios usuarios;
    private final Vehiculos vehiculos;

    VehiculosController(Usuarios usuarios, Vehiculos vehiculos) {
        this.usuarios = usuarios;
        this.vehiculos = vehiculos;
    }

    @GetMapping
    Pagina<Vehiculos.Vehiculo> listar(Authentication sesion, @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "true") boolean activo, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return vehiculos.listar(usuarios.actual(sesion), q, activo, page, size);
    }

    @GetMapping("/{id}")
    Vehiculos.Vehiculo consultar(Authentication sesion, @PathVariable long id) {
        return vehiculos.consultar(usuarios.actual(sesion), id);
    }

    @PostMapping
    ResponseEntity<Vehiculos.Vehiculo> crear(Authentication sesion, @Valid @RequestBody Alta datos) {
        var vehiculo = vehiculos.crear(usuarios.actual(sesion), datos);
        return ResponseEntity.created(URI.create("/api/v1/vehiculos/" + vehiculo.id())).body(vehiculo);
    }

    @PatchMapping("/{id}")
    Vehiculos.Vehiculo editar(Authentication sesion, @PathVariable long id, @Valid @RequestBody Cambio datos) {
        return vehiculos.editar(usuarios.actual(sesion), id, datos);
    }

    record Alta(@NotBlank @Size(max = 40) String placa, @NotBlank @Size(max = 20) String numeroInterno,
                @Size(max = 20) String tipo, @Positive Integer capacidad, @Positive @Max(9999) Integer anio) {}

    record Cambio(@NotNull @PositiveOrZero Long version, @Size(max = 40) String placa,
                  @Size(max = 20) String numeroInterno, @Size(max = 20) String tipo,
                  @PositiveOrZero Integer capacidad, @PositiveOrZero @Max(9999) Integer anio, Boolean activo) {}
}
