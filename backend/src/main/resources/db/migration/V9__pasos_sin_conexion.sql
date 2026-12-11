ALTER TABLE paso DROP CONSTRAINT paso_origen_check;
ALTER TABLE paso ADD CONSTRAINT paso_origen_check CHECK (origen IN ('MANUAL', 'MANUAL_OFFLINE'));
ALTER TABLE paso ADD COLUMN desfase_ms bigint;
ALTER TABLE paso ADD CONSTRAINT paso_desfase_offline_check CHECK (desfase_ms IS NULL OR origen = 'MANUAL_OFFLINE');
