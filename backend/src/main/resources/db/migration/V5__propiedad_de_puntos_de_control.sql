ALTER TABLE punto_control ADD COLUMN empresa_propietaria_id bigint REFERENCES empresa;

UPDATE punto_control p
SET empresa_propietaria_id = vinculados.empresa_id
FROM (
    SELECT v.punto_control_id, min(r.empresa_id) AS empresa_id
    FROM ruta_punto_control v
    JOIN ruta_sentido s ON s.id = v.ruta_sentido_id
    JOIN ruta r ON r.id = s.ruta_id
    GROUP BY v.punto_control_id
    HAVING count(DISTINCT r.empresa_id) = 1
) vinculados
WHERE p.id = vinculados.punto_control_id;

CREATE INDEX punto_control_empresa_propietaria ON punto_control (empresa_propietaria_id);
CREATE INDEX ruta_punto_control_por_punto ON ruta_punto_control (punto_control_id);
