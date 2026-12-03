package com.bustrack.paso;

import java.math.BigDecimal;
import java.time.Duration;

import static com.bustrack.paso.EstadoIntervalo.*;

public final class CalculadorIntervalo {
    private CalculadorIntervalo() {
    }

    public static EstadoIntervalo clasificar(Duration real, Objetivo objetivo) {
        if (real != null && real.isNegative()) {
            throw new IllegalArgumentException("El intervalo real no puede ser negativo");
        }
        if (real == null || objetivo == null) {
            return SIN_REFERENCIA;
        }
        BigDecimal segundos = BigDecimal.valueOf(real.getSeconds())
                .add(BigDecimal.valueOf(real.getNano(), 9));
        BigDecimal base = BigDecimal.valueOf(objetivo.segundos());
        if (segundos.compareTo(base.multiply(objetivo.inferior())) < 0) {
            return MUY_JUNTO;
        }
        if (segundos.compareTo(base.multiply(objetivo.superior())) > 0) {
            return HUECO;
        }
        return BIEN;
    }

    public record Objetivo(int segundos, BigDecimal inferior, BigDecimal superior) {
        public Objetivo {
            if (segundos <= 0 || inferior == null || superior == null || inferior.signum() <= 0
                    || inferior.compareTo(BigDecimal.ONE) >= 0 || superior.compareTo(BigDecimal.ONE) <= 0) {
                throw new IllegalArgumentException("Objetivo o umbrales inválidos");
            }
        }
    }
}
