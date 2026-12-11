# BusTrack — Reglas de negocio

Versión 0.1 · Propuesta MVP. Fuentes: informe técnico, secciones 3, 5 y 6; prototipos actualizados. Los umbrales no son normativa oficial.

## RN01 — Secuencia e intervalo real
Clave de secuencia: rutaPuntoControlId, que determina empresa, ruta, sentido y reloj. Ordenar pasos VÁLIDOS por horaEvento UTC y UUID como desempate estable. El predecesor puede pertenecer a otra planilla. No reiniciar secuencia solo por cambio de turno; confirmar si existe reinicio por jornada o interrupción del servicio. Intervalo en segundos = hora actual menos anterior; primer paso sin referencia. Una hora igual produce 0 segundos y requiere revisión de posible duplicado; nunca intervalo negativo en una secuencia ordenada.

## RN02 — Clasificación
Con H objetivo positivo y h real no negativo:
| Condición | Estado |
|---|---|
| h u H ausente | SIN_REFERENCIA |
| h < 0.5 × H | MUY_JUNTO |
| 0.5 × H ≤ h ≤ 1.5 × H | BIEN |
| h > 1.5 × H | HUECO |
Usar segundos y comparaciones exactas; no redondear antes de clasificar. Umbrales configurables inferior/superior, inicialmente 0.5 y 1.5. Etiquetas distintas de «atrasada» y «a tiempo»; no son sanciones. Color propuesto: rojo, verde, ámbar y gris respectivamente para MUY_JUNTO, BIEN, HUECO y SIN_REFERENCIA.

```text
clasificar(h, H, inferior, superior):
  validar H si existe; validar umbrales
  si h es nulo o H es nulo: SIN_REFERENCIA
  si h < 0: error
  si h < H * inferior: MUY_JUNTO
  si h > H * superior: HUECO
  devolver BIEN
```

## RN03 — Objetivo y vigencia
Resolver fecha/hora local del evento en America/Bogota; vigencia [desde,hasta) y franja [inicio,fin). Configuración específica del vínculo prevalece sobre general del sentido. Franjas nocturnas se representan en dos segmentos; no admitir solapamientos dentro del mismo nivel. Guardar configId y copia de objetivo/umbrales aplicados. Nuevos cambios no alteran registros históricos salvo recalculación autorizada; corrección de hora o sentido vuelve a resolver configuración histórica. Si no existe configuración, no sustituir por promedio armónico. Intervalo real sigue disponible si existe predecesor.

## RN04 — Viajes, salidas y ETA
Viaje representa un recorrido en un sentido. Registrar salida con vehículo compatible. Paso puede no tener viaje; nunca fabricar hora de salida. Si viaje existe, validar vehículo, sentido y hora de paso ≥ salida. ETA = salida + distanciaOrigenKm / velocidadKmH × 3600 segundos. No calcular si faltan entradas o velocidad no positiva. Próxima salida sugerida = última salida + objetivo. Las estimaciones no son horarios exigibles. Mostrar esperadas de viajes activos sin paso válido registrado en ese punto.

Si el despacho está después del km 0, se usa la diferencia entre la distancia del reloj posterior y la registrada al despachar. La velocidad se toma de la configuración del punto de destino o del sentido vigente al salir. Una nueva salida del mismo vehículo finaliza su viaje activo anterior.

## RN05 — Corrección, anulación y recálculo
Requiere autorización sobre origen y destino, planilla abierta, motivo y versión esperada. Validar vínculo destino en el mismo reloj y vehículo compatible; si viaje deja de coincidir, desvincular explícitamente y auditar. Anulación cambia estado a ANULADO. Conservar auditoría antes/después. Bloquear secuencias afectadas en orden estable dentro de la transacción. Recalcular paso modificado y sucesores inmediatos del orden anterior/nuevo; si se reconstruye toda la secuencia, mantener objetivos históricos de pasos no editados. Actualizar resúmenes derivados. No permitir edición ordinaria tras cierre; procedimiento excepcional pendiente de validación. Un recálculo por llegada offline puede modificar métricas de una planilla cerrada: mostrar revisión y conservar auditoría del cambio derivado, no alterar sus pasos manualmente.

## RN06 — Hora del evento
Online inmediato: servidor determina hora. Online editado: hora declarada + motivo. Offline: hora del dispositivo y metadatos de desfase si disponibles; recepción servidor aparte. UTC en persistencia, presentación Bogotá. Horas futuras o incompatibles con turno/viaje se marcan para revisión o rechazo según política acordada; no corregir silenciosamente. La vista previa usa hora aproximada y no es resultado definitivo.

## RN07 — Planillas y resumen
Planilla de usuario y reloj; abierta o cerrada. Una abierta por usuario/reloj (propuesta). Paso pertenece a planilla abierta y servicio asignado; hora dentro del turno declarado, con excepciones auditadas pendientes. Cierre requiere cola local vacía y sin conflictos conocidos, versión esperada y autorización. El servidor no puede garantizar que otro dispositivo desconectado no tenga pendientes: limitar operación a dispositivo/turno coordinado en piloto y tratar registros tardíos tras cierre como conflicto. Resumen: contar pasos válidos, BIEN, MUY_JUNTO, HUECO, SIN_REFERENCIA; promedio de intervalos reales con referencia anterior y objetivo válido (excluir SIN_REFERENCIA). Mostrar anulados aparte. No confundir planilla de turno con día calendario.

## RN08 — Planeación histórica (posterior)
T = L/V × 60 min; ciclo = T × (1 + holgura); H = 2/(1/i_ida + 1/i_vuelta); N = techo(ciclo/H) si se necesita mínimo entero bajo el modelo. L se interpreta como ida y vuelta; T/2 supone simetría. Holgura inicial 10 %. No usar como objetivo direccional. Informe presenta 1156/1157 vehículos según sección; pendiente conciliación.

## RN09 — Catálogos y permisos
Placa normalizada única; interno texto único por empresa (preservar ceros iniciales); código ruta único por empresa. Un vínculo ruta/sentido/reloj puede repetirse solo si se define explícitamente ocurrencia/orden; MVP asume una ocurrencia por sentido y reloj. Desactivar, no eliminar referencias históricas. ADMIN_EMPRESA solo su empresa; planillero solo asignaciones vigentes; reloj compartido no concede acceso a otras empresas.

## RN10 — Idempotencia y sincronización
UUID por operación y por paso, persistidos antes de mostrar éxito local. Mismo UUID de operación y carga canónica devuelve resultado previo; carga diferente, 409. Verificar identidad y permisos antes de revelar resultado. UUID distinto no garantiza que no sea duplicado operativo: advertir coincidencias, política de bloqueo pendiente. Cola ordenada por dependencias, reintentos con backoff; conflictos no se descartan. Registros fuera de orden recalculan secuencia por hora del evento. Operaciones de corrección/anulación incluyen versión esperada; cierre se confirma online. No guardar contraseñas en IndexedDB.

## Casos de prueba
| ID | Entrada | Esperado |
|---|---|---|
| CP01 | H=240, h=null | SIN_REFERENCIA |
| CP02 | H=240, h=119 | MUY_JUNTO |
| CP03 | H=240, h=120/360 | BIEN |
| CP04 | H=240, h=361 | HUECO |
| CP05 | H=null, h=240 | SIN_REFERENCIA, h conservado |
| CP06 | 07:29, 07:37, 07:38, 07:42; H=4 min | sin referencia, hueco, muy junto, bien |
| CP07 | Anular 07:38 en CP06 | 07:42 queda a 5 min, BIEN |
| CP08 | Insertar 07:35 en CP06 | 07:35 a 6 min BIEN; 07:37 a 2 min BIEN |
| CP09 | Paso de otra ruta entre dos del mismo servicio | No afecta intervalo |
| CP10 | Reintento UUID idéntico / diferente payload | Mismo resultado / 409 |
| CP11 | Cierre con pendientes locales | No confirmar |
| CP12 | ETA salida 07:00, d=6 km, V=15 km/h | 07:24 local, estimada |
