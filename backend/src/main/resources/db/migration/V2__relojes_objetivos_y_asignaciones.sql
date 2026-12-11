CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE punto_control (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre varchar(120) NOT NULL CHECK (btrim(nombre) <> ''),
    latitud numeric(9,6) CHECK (latitud BETWEEN -90 AND 90),
    longitud numeric(9,6) CHECK (longitud BETWEEN -180 AND 180),
    activo boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0,
    CHECK ((latitud IS NULL) = (longitud IS NULL))
);

CREATE TABLE ruta_punto_control (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ruta_sentido_id bigint NOT NULL REFERENCES ruta_sentido,
    punto_control_id bigint NOT NULL REFERENCES punto_control,
    orden integer NOT NULL CHECK (orden > 0),
    distancia_origen_km numeric(10,3) CHECK (distancia_origen_km >= 0),
    tipo varchar(20) NOT NULL CHECK (tipo IN ('DESPACHO', 'RELOJ')),
    activo boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (ruta_sentido_id, punto_control_id),
    UNIQUE (ruta_sentido_id, orden),
    UNIQUE (ruta_sentido_id, id)
);

CREATE TABLE config_intervalo (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ruta_sentido_id bigint NOT NULL REFERENCES ruta_sentido,
    ruta_punto_control_id bigint,
    segundo_inicio integer NOT NULL CHECK (segundo_inicio >= 0),
    segundo_fin integer NOT NULL CHECK (segundo_fin <= 86400),
    vigencia_desde date NOT NULL,
    vigencia_hasta date,
    intervalo_seg integer NOT NULL CHECK (intervalo_seg > 0),
    velocidad_kmh numeric(8,3) CHECK (velocidad_kmh > 0),
    umbral_inferior numeric NOT NULL DEFAULT 0.5 CHECK (umbral_inferior > 0 AND umbral_inferior < 1),
    umbral_superior numeric NOT NULL DEFAULT 1.5
        CHECK (umbral_superior > 1 AND umbral_superior < 'Infinity'::numeric),
    FOREIGN KEY (ruta_sentido_id, ruta_punto_control_id) REFERENCES ruta_punto_control (ruta_sentido_id, id),
    CHECK (segundo_fin > segundo_inicio),
    CHECK (vigencia_hasta IS NULL OR vigencia_hasta > vigencia_desde),
    EXCLUDE USING gist (
        ruta_sentido_id WITH =,
        (coalesce(ruta_punto_control_id, 0)) WITH =,
        (daterange(vigencia_desde, vigencia_hasta, '[)')) WITH &&,
        (int4range(segundo_inicio, segundo_fin, '[)')) WITH &&
    )
);

CREATE INDEX config_intervalo_resolucion
    ON config_intervalo (ruta_sentido_id, ruta_punto_control_id, vigencia_desde);

CREATE TABLE asignacion_planillero (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    usuario_id bigint NOT NULL REFERENCES usuario,
    ruta_punto_control_id bigint NOT NULL REFERENCES ruta_punto_control,
    desde timestamptz NOT NULL,
    hasta timestamptz,
    CHECK (hasta IS NULL OR hasta > desde),
    EXCLUDE USING gist (
        usuario_id WITH =,
        ruta_punto_control_id WITH =,
        (tstzrange(desde, hasta, '[)')) WITH &&
    )
);

CREATE INDEX asignacion_usuario_vinculo ON asignacion_planillero (usuario_id, ruta_punto_control_id);
