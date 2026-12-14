package com.bustrack.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Limitador en memoria de intentos fallidos de login por clave (IP + usuario).
 * Suficiente para una sola instancia; con varias instancias debe respaldarse
 * en un almacén compartido (no forma parte del MVP).
 */
@Component
class IntentosLogin {
    static final int MAX_FALLOS = 5;
    static final Duration VENTANA = Duration.ofMinutes(15);

    private final Clock reloj;
    private final Map<String, Deque<Instant>> fallos = new ConcurrentHashMap<>();

    IntentosLogin(Clock reloj) {
        this.reloj = reloj;
    }

    boolean bloqueado(String clave) {
        return vigentes(clave).size() >= MAX_FALLOS;
    }

    void registrarFallo(String clave) {
        var cola = vigentes(clave);
        synchronized (cola) {
            cola.addLast(reloj.instant());
        }
    }

    void limpiar(String clave) {
        fallos.remove(clave);
    }

    private Deque<Instant> vigentes(String clave) {
        var cola = fallos.computeIfAbsent(clave, k -> new ArrayDeque<>());
        var limite = reloj.instant().minus(VENTANA);
        synchronized (cola) {
            while (!cola.isEmpty() && cola.peekFirst().isBefore(limite)) {
                cola.pollFirst();
            }
        }
        return cola;
    }
}
