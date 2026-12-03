package com.bustrack.paso;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.OffsetDateTime;
import java.util.UUID;

record RegistroPaso(@NotNull UUID id, @NotNull @Positive Long planillaId, @NotNull @Positive Long rutaPuntoControlId,
                    @NotNull @Positive Long vehiculoId, @NotNull @Pattern(regexp = "MANUAL") String origen,
                    @Null Long viajeId, @Null OffsetDateTime horaEvento, @Null String motivoHora, @Null Long desfaseMs) {}
