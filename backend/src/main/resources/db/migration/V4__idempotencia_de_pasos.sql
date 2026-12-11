CREATE TABLE operacion_sync (
    id uuid PRIMARY KEY,
    usuario_id bigint NOT NULL REFERENCES usuario,
    tipo varchar(30) NOT NULL CHECK (tipo = 'REGISTRAR_PASO'),
    paso_id uuid NOT NULL REFERENCES paso,
    hash_payload char(64) NOT NULL,
    resultado jsonb NOT NULL,
    fecha_recepcion timestamptz NOT NULL
);

CREATE INDEX operacion_sync_paso ON operacion_sync (paso_id, fecha_recepcion, id);
