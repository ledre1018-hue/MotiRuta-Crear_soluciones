package com.bustrack.paso;

import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.bustrack.paso.EstadoIntervalo.*;
import static org.junit.jupiter.api.Assertions.*;

class CalculadorIntervaloTest {
    private static final BigDecimal INFERIOR = new BigDecimal("0.5");
    private static final BigDecimal SUPERIOR = new BigDecimal("1.5");
    private static final CalculadorIntervalo.Objetivo OBJETIVO =
            new CalculadorIntervalo.Objetivo(240, INFERIOR, SUPERIOR);

    @ParameterizedTest
    @CsvSource({"0,MUY_JUNTO", "60,MUY_JUNTO", "119,MUY_JUNTO", "120,BIEN",
            "240,BIEN", "360,BIEN", "361,HUECO", "480,HUECO"})
    void clasificaRespectoAlObjetivo(long segundos, EstadoIntervalo esperado) {
        assertEquals(esperado, CalculadorIntervalo.clasificar(Duration.ofSeconds(segundos), OBJETIVO));
    }

    @Test
    void requiereAmbasReferencias() {
        assertEquals(SIN_REFERENCIA, CalculadorIntervalo.clasificar(null, OBJETIVO));
        assertEquals(SIN_REFERENCIA, CalculadorIntervalo.clasificar(Duration.ofSeconds(240), null));
    }

    @Test
    void clasificaAntesDeRedondear() {
        assertEquals(MUY_JUNTO, CalculadorIntervalo.clasificar(Duration.ofMillis(119_999), OBJETIVO));
        assertEquals(HUECO, CalculadorIntervalo.clasificar(Duration.ofMillis(360_001), OBJETIVO));
        var objetivoImpar = new CalculadorIntervalo.Objetivo(241, INFERIOR, SUPERIOR);
        assertEquals(BIEN, CalculadorIntervalo.clasificar(Duration.ofMillis(120_500), objetivoImpar));
    }

    @Test
    void rechazaEntradasInvalidas() {
        assertThrows(IllegalArgumentException.class,
                () -> CalculadorIntervalo.clasificar(Duration.ofNanos(-1), OBJETIVO));
        assertThrows(IllegalArgumentException.class,
                () -> new CalculadorIntervalo.Objetivo(0, INFERIOR, SUPERIOR));
        assertThrows(IllegalArgumentException.class,
                () -> new CalculadorIntervalo.Objetivo(240, BigDecimal.ONE, SUPERIOR));
    }
}
