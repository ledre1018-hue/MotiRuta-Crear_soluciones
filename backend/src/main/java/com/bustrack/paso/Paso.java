package com.bustrack.paso;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Paso(UUID id, long planillaId, long rutaPuntoControlId, long vehiculoId, Long viajeId,
                   OffsetDateTime horaEvento, OffsetDateTime horaRecepcion, Long intervaloRealSegundos,
                   Integer intervaloObjetivoSegundos, EstadoIntervalo estadoIntervalo, String estado, long version) {
}
