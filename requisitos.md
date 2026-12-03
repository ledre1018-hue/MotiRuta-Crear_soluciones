# BusTrack — Especificación de requisitos

Versión 0.1 · Propuesta para revisión · MVP

## 1. Propósito y fuentes
Digitalizar el control de pasos de busetas por reloj, medir intervalos por empresa, ruta y sentido y consolidar la planilla del turno. Basado en el informe técnico del 02/12/2026 (secciones 5–8) y las cuatro imágenes de prototipos. Los datos históricos no constituyen programación vigente. Los requisitos siguientes son una derivación técnica, no una validación de campo.

## 2. Alcance y actores
- PLANILLERO: opera únicamente los servicios asignados; registra, corrige y anula pasos, consulta y cierra su planilla.
- ADMIN_EMPRESA: administra catálogos, asignaciones y configuraciones de su empresa, consulta auditoría. Aprovisionamiento inicial por operador técnico autorizado, no por cualquier administrador.
- CONSULTA_AMC y CONDUCTOR: fases posteriores; sin permisos MVP.
- Fuera de alcance: GPS continuo, cobro, sanciones, aplicación de pasajeros, optimización de flota, GTFS.

## 3. Requisitos funcionales
| ID | Requisito | Aceptación verificable | Prioridad |
|---|---|---|---|
| RF01 | Autenticar usuario activo | Credencial válida permite acceso; inválida devuelve 401 | Alta |
| RF02 | Restringir datos por empresa y asignación | No se accede a otro servicio alterando IDs | Alta |
| RF03 | Administrar vehículos | Placa única; interno único por empresa; desactivación conserva historial | Alta |
| RF04 | Administrar rutas y sentidos | Código único por empresa; ida y vuelta independientes | Alta |
| RF05 | Administrar puntos de control | Un reloj admite varias rutas y sentidos, cada vínculo tiene orden y distancia propia | Alta |
| RF06 | Configurar objetivos | Vigencias y franjas sin solapamiento; prioridad de punto sobre sentido | Alta |
| RF07 | Asignar planilleros | Solo opera vínculos autorizados y activos | Alta |
| RF08 | Abrir planilla | Usuario y reloj autorizados; una planilla abierta por usuario y reloj | Alta |
| RF09 | Registrar salida | Vehículo y sentido compatibles; crea viaje con hora de salida | Alta |
| RF10 | Registrar paso | Selección por interno o placa; confirma UUID y hora; viaje opcional | Alta |
| RF11 | Calcular intervalo | Compara pasos válidos del mismo servicio; etiqueta según RN01–03 | Alta |
| RF12 | Consultar planilla del punto | Muestra objetivo, último paso, tiempo transcurrido, historial y pendientes | Alta |
| RF13 | Estimar llegadas | Solo si salida, distancia y velocidad son válidas; muestra carácter estimado | Alta |
| RF14 | Corregir paso | Motivo obligatorio, versión y auditoría; recalcula secuencias afectadas | Alta |
| RF15 | Anular paso | No elimina físicamente; excluye del cálculo y recalcula sucesor | Alta |
| RF16 | Consultar resumen | Totales por ruta/sentido, frecuencia media válida y alertas | Alta |
| RF17 | Cerrar planilla | Sin pendientes locales ni conflictos conocidos; confirmación del servidor | Alta |
| RF18 | Operar offline | Catálogo previamente descargado, registros persistentes y estado provisional | Alta |
| RF19 | Sincronizar | Reintentos idempotentes, respuesta por operación y conflictos visibles | Alta |
| RF20 | Consultar auditoría | Administrador autorizado ve antes/después, responsable y motivo | Alta |
| RF21 | Registrar novedades | Nota operativa vinculada al viaje, si se valida necesidad | Media |

## 4. Flujos de usuario
### CU01 — Registrar paso (RF08, RF10–12)
Precondición: planilla abierta, sesión válida o autorización offline local vigente, servicio asignado. El planillero selecciona ruta y sentido, busca interno/placa, verifica hora y vista previa y confirma. El sistema valida compatibilidad, persiste, calcula intervalo y presenta resultado. Primer paso o ausencia de objetivo: SIN_REFERENCIA. Sin red: guarda operación local y muestra pendiente. Vehículo desconocido: no inventar catálogo; solicitar resolución administrativa.

### CU02 — Corregir o anular (RF14–15)
Desde un paso, seleccionar error (interno, hora, ruta/sentido, duplicado), ingresar dato correcto y motivo. Validar permisos y versión, registrar auditoría y recalcular origen/destino. Anulación requiere confirmación. Si existe conflicto, mostrar datos actuales y no sobrescribir silenciosamente.

### CU03 — Cerrar turno (RF16–17)
Consultar resumen, resolver pendientes y solicitar cierre. Si la conexión no está disponible, conservar planilla abierta con intención local de cierre; no presentarla como cerrada definitivamente. Tras confirmación, bloquear registros ordinarios.

### CU04 — Despacho y esperadas (RF09, RF13)
Registrar salida de vehículo autorizado; calcular ETA para puntos posteriores configurados. Un paso sin salida conocida sigue siendo válido para medir intervalo, pero no genera ETA inventada.

## 5. Pantallas y comportamiento
| Pantalla | Controles | Estados y errores |
|---|---|---|
| Planilla del punto | selector de ruta/sentido, objetivo, cronómetro desde último paso, esperadas, últimos pasos, registrar | vacío, sin configuración, offline, error de carga |
| Registrar paso | interno/placa, teclado grande, hora editable, vista previa, confirmar | vehículo no encontrado, hora inválida, pendiente, conflicto |
| Corregir registro | datos actuales, tipo, valor, motivo, guardar/anular | versión obsoleta, sin permiso, planilla cerrada |
| Planilla del día/turno | totales, grupos ruta/sentido, media de intervalos, pendientes, cierre | sin registros, sincronizando, conflicto, cerrada |
| Administración (propuesta) | catálogos, asignaciones, objetivos y auditoría | validación, duplicados, acceso restringido |

## 6. Requisitos no funcionales (metas propuestas)
| ID | Requisito y método de verificación |
|---|---|
| RNF01 | Usabilidad móvil: controles táctiles de al menos 44×44 CSS px, alto contraste, etiquetas además de color; probar al sol y con una mano. |
| RNF02 | Rendimiento: objetivo p95 de registro online menor a 1 s en entorno piloto definido; medir con datos y carga representativos, excluyendo red móvil externa. |
| RNF03 | Disponibilidad offline: tras descargar recursos, registrar y recuperar cola después de reiniciar navegador; probar modo avión. |
| RNF04 | Integridad: transacciones, claves únicas, control de versión y deduplicación; prueba con dos clientes concurrentes. |
| RNF05 | Seguridad: HTTPS en producción, hash BCrypt, autorización servidor, secretos fuera del repositorio, no registrar tokens. |
| RNF06 | Privacidad: minimizar datos, definir retención y acceso con empresa y asesoría; no exponer ubicación personal. |
| RNF07 | Trazabilidad: auditoría de corrección, anulación, cierre y cambios de configuración; no borrar historial. |
| RNF08 | Mantenibilidad: módulos, DTO, migraciones Flyway, pruebas automáticas y documentación de API. |
| RNF09 | Tiempo: UTC persistido, presentación America/Bogota, origen y hora de recepción conservados. |
| RNF10 | Recuperación: copias de seguridad y ensayo de restauración previo al piloto; RPO/RTO pendientes de acordar. |

## 7. Matriz de trazabilidad
| Flujo | Reglas | API | Backlog |
|---|---|---|---|
| Administración | RN03, RN09 | catálogos/asignaciones | HU01–03 |
| Apertura y registro | RN01–04, RN06 | planillas, viajes, pasos | HU04–06 |
| Corrección | RN05 | PATCH pasos, anulaciones | HU07 |
| Resumen/cierre | RN07 | resumen, cierre | HU08 |
| Offline | RN06, RN10 | sincronizacion/operaciones | HU09 |

## 8. Validaciones pendientes
Entrevistar planilleros y administradores; confirmar flujo de despacho, ventanas de duplicados, turnos nocturnos, permisos multiempresa, corrección tras cierre, franja pico/valle, ubicación de relojes y reglas reales. El CSV mencionado en el informe no fue suministrado. No usar datos ilustrativos como producción.
