package com.bustrack.control;

import com.bustrack.auth.Usuarios;
import com.bustrack.shared.Pagina;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class CatalogosController {
    private final Usuarios usuarios;
    private final ServiciosAsignados servicios;
    private final Clock reloj;

    CatalogosController(Usuarios usuarios, ServiciosAsignados servicios, Clock reloj) {
        this.usuarios = usuarios;
        this.servicios = servicios;
        this.reloj = reloj;
    }

    @GetMapping("/ruta-puntos-control")
    Pagina<ServiciosAsignados.Vinculo> vinculos(Authentication sesion,
            @RequestParam(required = false) Long puntoControlId, @RequestParam(required = false) Long rutaSentidoId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        var usuario = usuarios.actual(sesion);
        usuario.exigirPlanillero();
        int offset = Pagina.desplazamiento(page, size);
        var ahora = OffsetDateTime.now(reloj);
        return new Pagina<>(servicios.listar(usuario, ahora, puntoControlId, rutaSentidoId, offset, size),
                page, size, servicios.contar(usuario, ahora, puntoControlId, rutaSentidoId));
    }

}
