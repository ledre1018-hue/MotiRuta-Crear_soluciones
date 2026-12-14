package com.bustrack.auth;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntentosLoginTest {
    private final RelojFalso reloj = new RelojFalso(Instant.parse("2026-12-14T12:00:00Z"));
    private final IntentosLogin intentos = new IntentosLogin(reloj);

    @Test
    void bloqueaTrasCincoFallos() {
        for (int i = 0; i < IntentosLogin.MAX_FALLOS; i++) {
            intentos.registrarFallo("1.2.3.4|usuario");
        }
        assertTrue(intentos.bloqueado("1.2.3.4|usuario"));
    }

    @Test
    void olvidaFallosFueraDeLaVentanaYAlLimpiar() {
        for (int i = 0; i < IntentosLogin.MAX_FALLOS; i++) {
            intentos.registrarFallo("1.2.3.4|usuario");
        }
        reloj.instante.set(Instant.parse("2026-12-14T12:16:00Z"));
        assertFalse(intentos.bloqueado("1.2.3.4|usuario"));

        for (int i = 0; i < IntentosLogin.MAX_FALLOS; i++) {
            intentos.registrarFallo("1.2.3.4|usuario");
        }
        intentos.limpiar("1.2.3.4|usuario");
        assertFalse(intentos.bloqueado("1.2.3.4|usuario"));
    }

    @Test
    void lasClavesSonIndependientes() {
        for (int i = 0; i < IntentosLogin.MAX_FALLOS; i++) {
            intentos.registrarFallo("1.2.3.4|usuario");
        }
        assertTrue(intentos.bloqueado("1.2.3.4|usuario"));
        assertFalse(intentos.bloqueado("1.2.3.4|otro"));
        assertFalse(intentos.bloqueado("5.6.7.8|usuario"));
    }

    static class RelojFalso extends Clock {
        final AtomicReference<Instant> instante;

        RelojFalso(Instant inicial) {
            instante = new AtomicReference<>(inicial);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instante.get();
        }
    }
}
