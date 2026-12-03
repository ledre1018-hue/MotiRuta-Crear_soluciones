# MotiRuta

MotiRuta es una PWA para planilleros que registran el paso y despacho de busetas en Cúcuta y su Área Metropolitana. Lee el [README](README.md) para conocer el proyecto y la [skill del Planillero](.claude/skills/motiruta-planillero/SKILL.md) antes de cambiar las reglas operativas o las pantallas del MVP.

## Arquitectura del MVP

- `data/amc.js` conserva los puntos de control y los valores de ruta por sentido.
- `src/` contiene la interfaz, el cálculo de intervalos, el reloj y la persistencia local. Mantén la lógica operativa comprobable sin navegador.
- `public/` incluye el manifiesto, los iconos y el service worker de la PWA.

## Flujo Git

Actualiza `main` con `git checkout main` y `git pull --ff-only` en el worktree que tiene esa rama. Crea una rama de trabajo a partir de ese commit y haz commits pequeños por bloque verificable. Prueba la compilación y los flujos a 390 px, en escritorio y sin conexión. Sube la rama y abre un PR a `main` con el resumen, capturas o instrucciones de prueba y solicitud de revisión. Si cambias datos de rutas, indica su fuente y fecha en el PR.
