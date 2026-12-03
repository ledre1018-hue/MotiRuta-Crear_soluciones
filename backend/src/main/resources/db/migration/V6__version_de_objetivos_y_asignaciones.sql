ALTER TABLE config_intervalo ADD COLUMN version bigint NOT NULL DEFAULT 0;
ALTER TABLE asignacion_planillero ADD COLUMN version bigint NOT NULL DEFAULT 0;
