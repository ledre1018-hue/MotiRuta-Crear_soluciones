package com.bustrack.auth;

import com.bustrack.shared.ErrorApi;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import tools.jackson.databind.ObjectMapper;

@Configuration
class Seguridad {
    @Bean
    PasswordEncoder codificador() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager autenticador(Usuarios usuarios, PasswordEncoder codificador) {
        var proveedor = new DaoAuthenticationProvider(username -> usuarios.buscar(username)
                .map(Usuarios.CuentaAutenticada::new)
                .orElseThrow(() -> new UsernameNotFoundException("Credenciales inválidas")));
        proveedor.setPasswordEncoder(codificador);
        return new ProviderManager(proveedor);
    }

    @Bean
    HttpSessionSecurityContextRepository sesiones() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain api(HttpSecurity http, HttpSessionSecurityContextRepository sesiones,
                            ObjectMapper json) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/index.html", "/app.js", "/api.js", "/catalogo.js", "/styles.css", "/logo-bustrack.png",
                                "/red.js", "/offline.js", "/sw.js", "/manifest.webmanifest", "/icono-192.png", "/icono-512.png",
                                "/api/v1/auth/csrf", "/api/v1/auth/login", "/error", "/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .securityContext(context -> context.securityContextRepository(sesiones))
                .requestCache(cache -> cache.disable())
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler((request, response, auth) -> response.setStatus(204)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) ->
                                problema(response, json, HttpStatus.UNAUTHORIZED, "SESION_REQUERIDA",
                                        "Inicie sesión para continuar."))
                        .accessDeniedHandler((request, response, error) ->
                                problema(response, json, HttpStatus.FORBIDDEN, "ACCESO_DENEGADO",
                                        "La operación requiere autorización y un token CSRF válido.")))
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:;"
                        + " connect-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'")));
        return http.build();
    }

    private void problema(HttpServletResponse respuesta, ObjectMapper json, HttpStatus estado,
                          String codigo, String detalle) throws IOException {
        respuesta.setStatus(estado.value());
        respuesta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(respuesta.getOutputStream(), ErrorApi.problema(estado, codigo, detalle));
    }
}
