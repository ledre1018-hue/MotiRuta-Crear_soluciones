ALTER TABLE operacion_sync DROP CONSTRAINT operacion_sync_tipo_check;
ALTER TABLE operacion_sync ADD CONSTRAINT operacion_sync_tipo_check
    CHECK (tipo IN ('REGISTRAR_PASO', 'CORREGIR_PASO', 'ANULAR_PASO'));
