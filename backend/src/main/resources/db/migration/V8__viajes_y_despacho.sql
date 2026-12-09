CREATE TABLE viaje (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    vehiculo_id bigint NOT NULL REFERENCES vehiculo,
    ruta_sentido_id bigint NOT NULL,
    ruta_punto_control_id bigint NOT NULL,
    planilla_id bigint NOT NULL,
    usuario_id bigint NOT NULL,
    salida timestamptz NOT NULL,
    fin timestamptz CHECK (fin >= salida),
    estado varchar(15) NOT NULL DEFAULT 'ACTIVO' CHECK (estado IN ('ACTIVO', 'FINALIZADO')),
    orden_origen integer NOT NULL CHECK (orden_origen > 0),
    distancia_origen_km numeric(10,3) CHECK (distancia_origen_km >= 0),
    FOREIGN KEY (planilla_id, usuario_id) REFERENCES planilla (id, usuario_id),
    FOREIGN KEY (ruta_sentido_id, ruta_punto_control_id) REFERENCES ruta_punto_control (ruta_sentido_id, id),
    CHECK ((estado = 'ACTIVO') = (fin IS NULL))
);

CREATE UNIQUE INDEX viaje_activo_por_vehiculo ON viaje (vehiculo_id) WHERE estado = 'ACTIVO';
CREATE INDEX viaje_esperadas ON viaje (ruta_sentido_id, salida) WHERE estado = 'ACTIVO';
CREATE INDEX viaje_salidas ON viaje (ruta_punto_control_id, salida DESC);

ALTER TABLE paso ADD COLUMN viaje_id bigint REFERENCES viaje;
CREATE INDEX paso_viaje_valido ON paso (viaje_id, ruta_punto_control_id) WHERE estado = 'VALIDO' AND viaje_id IS NOT NULL;

ALTER TABLE operacion_sync ALTER COLUMN paso_id DROP NOT NULL;
ALTER TABLE operacion_sync ADD COLUMN viaje_id bigint REFERENCES viaje;
ALTER TABLE operacion_sync DROP CONSTRAINT operacion_sync_tipo_check;
ALTER TABLE operacion_sync ADD CONSTRAINT operacion_sync_recurso_check CHECK (
    (tipo IN ('REGISTRAR_PASO', 'CORREGIR_PASO', 'ANULAR_PASO') AND paso_id IS NOT NULL AND viaje_id IS NULL)
    OR (tipo = 'REGISTRAR_SALIDA' AND viaje_id IS NOT NULL AND paso_id IS NULL)
);
