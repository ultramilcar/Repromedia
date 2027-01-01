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
- **Unslop (solo interfaces):** en lo visual prevalece sobre Ponytail; respetar la marca y el diseño indicado. No generar imágenes de pago sin autorización.
- **Elephant-Goldfish (manual, gasta bastantes tokens):** sugerir `/egm:egm-lite` o `/egm:egm-review` para planes y documentos importantes.
- **Claude Code Setup:** solo cuando se pida optimizar el entorno; recomienda, no instala.
<!-- fin: complementos -->
