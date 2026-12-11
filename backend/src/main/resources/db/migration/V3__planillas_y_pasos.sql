CREATE TABLE planilla (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    usuario_id bigint NOT NULL REFERENCES usuario,
    punto_control_id bigint NOT NULL REFERENCES punto_control,
    apertura timestamptz NOT NULL,
    cierre timestamptz,
    estado varchar(12) NOT NULL DEFAULT 'ABIERTA' CHECK (estado IN ('ABIERTA', 'CERRADA')),
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (id, usuario_id),
    CHECK ((estado = 'ABIERTA' AND cierre IS NULL) OR
           (estado = 'CERRADA' AND cierre IS NOT NULL AND cierre >= apertura))
);

CREATE UNIQUE INDEX planilla_abierta_por_usuario_y_reloj
    ON planilla (usuario_id, punto_control_id) WHERE estado = 'ABIERTA';

CREATE TABLE paso (
    id uuid PRIMARY KEY,
    planilla_id bigint NOT NULL,
    vehiculo_id bigint NOT NULL REFERENCES vehiculo,
    ruta_punto_control_id bigint NOT NULL REFERENCES ruta_punto_control,
    usuario_id bigint NOT NULL,
    hora_evento timestamptz NOT NULL,
    hora_recepcion timestamptz NOT NULL,
    origen varchar(15) NOT NULL CHECK (origen = 'MANUAL'),
    estado varchar(12) NOT NULL DEFAULT 'VALIDO' CHECK (estado IN ('VALIDO', 'ANULADO')),
    config_intervalo_id bigint REFERENCES config_intervalo,
    intervalo_real_seg bigint CHECK (intervalo_real_seg >= 0),
    objetivo_seg integer CHECK (objetivo_seg > 0),
    umbral_inferior numeric,
    umbral_superior numeric,
    estado_intervalo varchar(20) NOT NULL CHECK (estado_intervalo IN ('SIN_REFERENCIA', 'MUY_JUNTO', 'BIEN', 'HUECO')),
    version bigint NOT NULL DEFAULT 0,
    FOREIGN KEY (planilla_id, usuario_id) REFERENCES planilla (id, usuario_id),
    CHECK ((config_intervalo_id IS NULL AND objetivo_seg IS NULL AND umbral_inferior IS NULL AND umbral_superior IS NULL)
        OR (config_intervalo_id IS NOT NULL AND objetivo_seg IS NOT NULL
            AND umbral_inferior IS NOT NULL AND umbral_superior IS NOT NULL))
);

CREATE INDEX paso_secuencia
    ON paso (ruta_punto_control_id, hora_evento, id) WHERE estado = 'VALIDO';

CREATE INDEX paso_planilla ON paso (planilla_id, hora_evento, id);

CREATE TABLE auditoria_paso (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    paso_id uuid NOT NULL REFERENCES paso,
    usuario_id bigint REFERENCES usuario,
    tipo varchar(25) NOT NULL CHECK (tipo IN ('CORRECCION', 'ANULACION', 'RECALCULO')),
    motivo text NOT NULL CHECK (btrim(motivo) <> ''),
    datos_antes jsonb NOT NULL,
    datos_despues jsonb NOT NULL,
    fecha timestamptz NOT NULL
);

CREATE INDEX auditoria_paso_fecha ON auditoria_paso (paso_id, fecha);
