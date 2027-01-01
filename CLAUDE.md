<!-- inicio: graphify -->
## Graphify

- Antes de búsquedas o lecturas extensas del código, consultar el mapa `graphify-out/graph.json`: `graphify query "..."`, `graphify def NOMBRE`, `graphify callers NOMBRE`, `graphify outline ARCHIVO`, `graphify path "A" "B"`.
- El mapa se crea solo al abrir la sesión. Para crearlo a mano: `graphify extract . --code-only`. Tras modificar código: `graphify update .`.
- Procesamiento local: no usar `/graphify` sobre documentos, PDF o imágenes sin autorización expresa, porque ese modo los envía al modelo de IA.
- No subir `graphify-out/` al repositorio.
<!-- fin: graphify -->
