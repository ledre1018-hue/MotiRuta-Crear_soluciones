package com.bustrack.control;

import com.bustrack.auth.Usuarios;
import com.bustrack.auth.Usuarios.Identidad;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
class RedController {
    private final Usuarios usuarios;
    private final RedOperativa red;

    RedController(Usuarios usuarios, RedOperativa red) {
        this.usuarios = usuarios;
        this.red = red;
    }

    @GetMapping("/rutas")
    List<RedOperativa.Ruta> rutas(Authentication sesion) {
        return red.rutas(administrador(sesion));
    }

    @PostMapping("/rutas")
    @ResponseStatus(HttpStatus.CREATED)
    RedOperativa.Ruta crearRuta(Authentication sesion, @Valid @RequestBody DatosRuta datos) {
        return red.crearRuta(administrador(sesion), datos);
    }

    @PutMapping("/rutas/{id}")
    RedOperativa.Ruta actualizarRuta(Authentication sesion, @PathVariable long id, @Valid @RequestBody DatosRuta datos) {
        return red.actualizarRuta(administrador(sesion), id, datos);
    }

    @GetMapping("/rutas/{rutaId}/sentidos")
    List<RedOperativa.Sentido> sentidos(Authentication sesion, @PathVariable long rutaId) {
        return red.sentidos(administrador(sesion), rutaId);
    }

    @PostMapping("/rutas/{rutaId}/sentidos")
    @ResponseStatus(HttpStatus.CREATED)
    RedOperativa.Sentido crearSentido(Authentication sesion, @PathVariable long rutaId,
                                    @Valid @RequestBody NuevoSentido datos) {
        return red.crearSentido(administrador(sesion), rutaId, datos);
    }

    @PutMapping("/sentidos/{id}")
    RedOperativa.Sentido actualizarSentido(Authentication sesion, @PathVariable long id,
                                         @Valid @RequestBody DatosSentido datos) {
        return red.actualizarSentido(administrador(sesion), id, datos);
    }

    @GetMapping("/puntos-control")
    List<RedOperativa.Punto> puntos(Authentication sesion) {
        return red.puntos(administrador(sesion));
    }

    @PostMapping("/puntos-control")
    @ResponseStatus(HttpStatus.CREATED)
    RedOperativa.Punto crearPunto(Authentication sesion, @Valid @RequestBody DatosPunto datos) {
        return red.crearPunto(administrador(sesion), datos);
    }

    @PutMapping("/puntos-control/{id}")
    RedOperativa.Punto actualizarPunto(Authentication sesion, @PathVariable long id, @Valid @RequestBody DatosPunto datos) {
        return red.actualizarPunto(administrador(sesion), id, datos);
    }

    @GetMapping("/sentidos/{sentidoId}/vinculos")
    List<RedOperativa.Vinculo> vinculos(Authentication sesion, @PathVariable long sentidoId) {
        return red.vinculos(administrador(sesion), sentidoId);
    }

    @PostMapping("/sentidos/{sentidoId}/vinculos")
    @ResponseStatus(HttpStatus.CREATED)
    RedOperativa.Vinculo crearVinculo(Authentication sesion, @PathVariable long sentidoId,
                                      @Valid @RequestBody NuevoVinculo datos) {
        return red.crearVinculo(administrador(sesion), sentidoId, datos);
    }

    @PutMapping("/vinculos/{id}")
    RedOperativa.Vinculo actualizarVinculo(Authentication sesion, @PathVariable long id,
                                           @Valid @RequestBody DatosVinculo datos) {
        return red.actualizarVinculo(administrador(sesion), id, datos);
    }

    private Identidad administrador(Authentication sesion) {
        var identidad = usuarios.actual(sesion);
        identidad.exigirAdministrador();
        return identidad;
    }

    enum Direccion { IDA, VUELTA }
    enum TipoPunto { DESPACHO, RELOJ }

    record DatosRuta(@NotBlank @Size(max = 30) String codigo, @NotBlank @Size(max = 150) String nombre,
                     @Positive @Digits(integer = 7, fraction = 3) BigDecimal longitudTotalKm,
                     @NotNull Boolean activo, @PositiveOrZero Long version) {}

    record NuevoSentido(@NotNull Direccion sentido,
                        @Positive @Digits(integer = 7, fraction = 3) BigDecimal longitudKm) {}

    record DatosSentido(@Positive @Digits(integer = 7, fraction = 3) BigDecimal longitudKm,
                        @NotNull Boolean activo, @NotNull @PositiveOrZero Long version) {}

    record DatosPunto(@NotBlank @Size(max = 120) String nombre,
                      @DecimalMin("-90") @DecimalMax("90") @Digits(integer = 2, fraction = 6) BigDecimal latitud,
                      @DecimalMin("-180") @DecimalMax("180") @Digits(integer = 3, fraction = 6) BigDecimal longitud,
                      @NotNull Boolean activo, @PositiveOrZero Long version) {}

    record NuevoVinculo(@NotNull @Positive Long puntoControlId, @NotNull @Positive Integer orden,
                        @PositiveOrZero @Digits(integer = 7, fraction = 3) BigDecimal distanciaOrigenKm,
                        @NotNull TipoPunto tipo) {}

    record DatosVinculo(@NotNull @Positive Integer orden,
                        @PositiveOrZero @Digits(integer = 7, fraction = 3) BigDecimal distanciaOrigenKm,
                        @NotNull TipoPunto tipo, @NotNull Boolean activo, @NotNull @PositiveOrZero Long version) {}
}
