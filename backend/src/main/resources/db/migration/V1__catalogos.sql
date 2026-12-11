CREATE TABLE empresa (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre varchar(150) NOT NULL CHECK (btrim(nombre) <> ''),
    nit varchar(30) UNIQUE,
    activo boolean NOT NULL DEFAULT true
);

CREATE TABLE usuario (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    empresa_id bigint NOT NULL REFERENCES empresa,
    username varchar(80) NOT NULL UNIQUE CHECK (username <> '' AND username = lower(btrim(username))),
    password_hash varchar(100) NOT NULL,
    rol varchar(30) NOT NULL CHECK (rol IN ('ADMIN_EMPRESA', 'PLANILLERO')),
    activo boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0
);

CREATE TABLE vehiculo (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    empresa_id bigint NOT NULL REFERENCES empresa,
    placa varchar(15) NOT NULL UNIQUE CHECK (placa ~ '^[A-Z0-9]+$'),
    numero_interno varchar(20) NOT NULL CHECK (numero_interno <> '' AND numero_interno = btrim(numero_interno)),
    tipo varchar(20),
    capacidad integer CHECK (capacidad > 0),
    anio integer CHECK (anio > 0),
    activo boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (empresa_id, numero_interno)
);

CREATE TABLE ruta (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    empresa_id bigint NOT NULL REFERENCES empresa,
    codigo varchar(30) NOT NULL CHECK (btrim(codigo) <> ''),
    nombre varchar(150) NOT NULL CHECK (btrim(nombre) <> ''),
    longitud_total_km numeric(10,3) CHECK (longitud_total_km > 0),
    activo boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (empresa_id, codigo)
);

CREATE TABLE ruta_sentido (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ruta_id bigint NOT NULL REFERENCES ruta,
    sentido varchar(10) NOT NULL CHECK (sentido IN ('IDA', 'VUELTA')),
    longitud_km numeric(10,3) CHECK (longitud_km > 0),
    activo boolean NOT NULL DEFAULT true,
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (ruta_id, sentido)
);
