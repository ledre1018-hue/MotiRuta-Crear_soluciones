package com.bustrack.auth;

import com.bustrack.shared.ErrorApi;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    private final AuthenticationManager autenticador;
    private final HttpSessionSecurityContextRepository sesiones;
    private final Usuarios usuarios;
    private final IntentosLogin intentos;

    AuthController(AuthenticationManager autenticador, HttpSessionSecurityContextRepository sesiones, Usuarios usuarios,
                   IntentosLogin intentos) {
        this.autenticador = autenticador;
        this.sesiones = sesiones;
        this.usuarios = usuarios;
        this.intentos = intentos;
    }

    @GetMapping("/csrf")
    Token csrf(CsrfToken csrf) {
        return new Token(csrf.getHeaderName(), csrf.getToken());
    }

    @PostMapping("/login")
    Usuarios.Identidad login(@RequestBody @Valid Credenciales datos, HttpServletRequest request,
                            HttpServletResponse response) {
        String clave = request.getRemoteAddr() + "|" + Usuarios.normalizar(datos.username());
        if (intentos.bloqueado(clave)) {
            throw new ErrorApi(HttpStatus.TOO_MANY_REQUESTS, "DEMASIADOS_INTENTOS",
                    "Demasiados intentos de ingreso. Inténtalo de nuevo en unos minutos.");
        }
        if (datos.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            intentos.registrarFallo(clave);
            throw credencialesInvalidas();
        }
        Authentication sesion;
        try {
            sesion = autenticador.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(datos.username(), datos.password()));
        } catch (AuthenticationException error) {
            intentos.registrarFallo(clave);
            throw credencialesInvalidas();
        }
        intentos.limpiar(clave);
        Usuarios.Identidad identidad = usuarios.actual(sesion);
        if (request.getSession(false) != null) {
            request.getSession(false).invalidate();
        }
        var contexto = SecurityContextHolder.createEmptyContext();
        contexto.setAuthentication(sesion);
        SecurityContextHolder.setContext(contexto);
        sesiones.saveContext(contexto, request, response);
        return identidad;
    }

    @GetMapping("/me")
    Usuarios.Identidad me(Authentication sesion) {
        return usuarios.actual(sesion);
    }

    private ErrorApi credencialesInvalidas() {
        return new ErrorApi(HttpStatus.UNAUTHORIZED, "CREDENCIALES_INVALIDAS", "Credenciales inválidas.");
    }

    // La contraseña se valida por bytes UTF-8 (máx. 72, límite de BCrypt) en login();
    // el máximo en caracteres evita cargas absurdamente grandes sin cambiar el código de error.
    record Credenciales(@NotBlank @Size(max = 80) String username, @NotBlank @Size(max = 256) String password) {}
    record Token(String headerName, String token) {}
}
