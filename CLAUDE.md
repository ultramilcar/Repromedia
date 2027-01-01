<!-- inicio: graphify -->
## Graphify

- Antes de búsquedas o lecturas extensas del código, consultar el mapa `graphify-out/graph.json`: `graphify query "..."`, `graphify def NOMBRE`, `graphify callers NOMBRE`, `graphify outline ARCHIVO`, `graphify path "A" "B"`.
- El mapa se crea solo al abrir la sesión. Para crearlo a mano: `graphify extract . --code-only`. Tras modificar código: `graphify update .`.
- Procesamiento local: no usar `/graphify` sobre documentos, PDF o imágenes sin autorización expresa, porque ese modo los envía al modelo de IA.
- No subir `graphify-out/` al repositorio.
<!-- fin: graphify -->

<!-- inicio: complementos -->
## Complementos de Claude Code

Aplican cuando estén instalados. Las instrucciones del usuario prevalecen sobre ellos.

- **Ponytail (solo código):** no recortar funciones pedidas, seguridad, validación, accesibilidad ni pruebas. No aplicarlo a textos jurídicos ni a la calidad visual.
- **Diseño de interfaces: orden de prioridad.** 1) Instrucciones, referencias, diseños originales, paletas, tipografías y especificaciones del usuario. 2) Identidad y sistema visual que ya tenga el proyecto. 3) Taste Skill. 4) Unslop. Ninguna herramienta sustituye lo que el usuario definió: si una regla suya choca con eso (número de secciones, uso de serif, color, movimiento), se ignora la regla. Ante una duda que cambie la identidad, preguntar.
- **Taste Skill (dirección artística y diseño inicial).** Usar `taste-skill:design-taste-frontend` al crear o rediseñar una pantalla. Un ajuste menor no la necesita.
  - Web: flujo completo. No descargar fotos, íconos ni fuentes de internet sin avisar. Sus programas solo aceptan datos públicos: nunca pasarles datos de clientes.
  - Android y escritorio (Kotlin, Compose, Rust con egui): aprovechar solo sus criterios (jerarquía, tipografía, color, espacio, coherencia entre pantallas), sin sus programas ni su HTML/CSS. Aplicar las normas de la plataforma: en Android, Material, zonas táctiles de 48 dp, texto en sp, modo oscuro y TalkBack; en escritorio, teclado, foco visible, cambio de tamaño y escala de pantalla.
- **Unslop (auditoría y refinamiento).** Usarlo después, sobre una interfaz ya construida, para detectar rasgos genéricos y pulir. No rehacer con él la dirección ya elegida ni correr ambos a la vez. En lo visual, Taste Skill y Unslop prevalecen sobre Ponytail; Ponytail solo simplifica el código sin alterar el resultado. No generar imágenes de pago sin autorización.
- **Elephant-Goldfish (manual, gasta bastantes tokens):** sugerir `/egm:egm-lite` o `/egm:egm-review` para planes y documentos importantes.
- **Claude Code Setup:** solo cuando se pida optimizar el entorno; recomienda, no instala.
<!-- fin: complementos -->
