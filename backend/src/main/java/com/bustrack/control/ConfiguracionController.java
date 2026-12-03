package com.bustrack.control;

import com.bustrack.auth.Usuarios;
import com.bustrack.auth.Usuarios.Identidad;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
class ConfiguracionController {
    private final Usuarios usuarios;
    private final ConfiguracionOperativa configuracion;

    ConfiguracionController(Usuarios usuarios, ConfiguracionOperativa configuracion) {
        this.usuarios = usuarios;
        this.configuracion = configuracion;
    }

    @GetMapping("/sentidos/{id}/objetivos")
    List<ConfiguracionOperativa.Objetivo> objetivos(Authentication sesion, @PathVariable long id) {
        return configuracion.objetivos(administrador(sesion), id);
    }

    @PostMapping("/sentidos/{id}/objetivos")
    @ResponseStatus(HttpStatus.CREATED)
    ConfiguracionOperativa.Objetivo crearObjetivo(Authentication sesion, @PathVariable long id,
                                                  @Valid @RequestBody DatosObjetivo datos) {
        return configuracion.crearObjetivo(administrador(sesion), id, datos);
    }

    @PutMapping("/sentidos/{sentidoId}/objetivos/{id}")
    ConfiguracionOperativa.Objetivo actualizarObjetivo(Authentication sesion, @PathVariable long sentidoId,
                                                       @PathVariable long id, @Valid @RequestBody DatosObjetivo datos) {
        return configuracion.actualizarObjetivo(administrador(sesion), sentidoId, id, datos);
    }

    @GetMapping("/planilleros")
    List<ConfiguracionOperativa.Planillero> planilleros(Authentication sesion) {
        return configuracion.planilleros(administrador(sesion));
    }

    @GetMapping("/vinculos/{id}/asignaciones")
    List<ConfiguracionOperativa.Asignacion> asignaciones(Authentication sesion, @PathVariable long id) {
        return configuracion.asignaciones(administrador(sesion), id);
    }

    @PostMapping("/vinculos/{id}/asignaciones")
    @ResponseStatus(HttpStatus.CREATED)
    ConfiguracionOperativa.Asignacion crearAsignacion(Authentication sesion, @PathVariable long id,
                                                      @Valid @RequestBody NuevaAsignacion datos) {
        return configuracion.crearAsignacion(administrador(sesion), id, datos);
    }

    @PutMapping("/vinculos/{vinculoId}/asignaciones/{id}")
    ConfiguracionOperativa.Asignacion actualizarAsignacion(Authentication sesion, @PathVariable long vinculoId,
                                                           @PathVariable long id,
                                                           @Valid @RequestBody DatosAsignacion datos) {
        return configuracion.actualizarAsignacion(administrador(sesion), vinculoId, id, datos);
    }

    private Identidad administrador(Authentication sesion) {
        var identidad = usuarios.actual(sesion);
        identidad.exigirAdministrador();
        return identidad;
    }

    record DatosObjetivo(@Positive Long rutaPuntoControlId,
                        @NotNull @PositiveOrZero @Max(86399) Integer segundoInicio,
                        @NotNull @Positive @Max(86400) Integer segundoFin,
                        @NotNull LocalDate vigenciaDesde, LocalDate vigenciaHasta,
                        @NotNull @Positive Integer intervaloSeg,
                        @Positive @Digits(integer = 5, fraction = 3) BigDecimal velocidadKmh,
                        @Positive @DecimalMax(value = "1", inclusive = false) BigDecimal umbralInferior,
                        @DecimalMin(value = "1", inclusive = false) BigDecimal umbralSuperior,
                        @PositiveOrZero Long version) {}

    record NuevaAsignacion(@NotNull @Positive Long usuarioId, @NotNull OffsetDateTime desde, OffsetDateTime hasta) {}

    record DatosAsignacion(@NotNull OffsetDateTime desde, OffsetDateTime hasta,
                           @NotNull @PositiveOrZero Long version) {}
}
