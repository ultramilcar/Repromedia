#!/usr/bin/env bash
# Al abrir el proyecto en Claude Code: instala Graphify si falta y crea o actualiza el mapa del código.
# Todo el análisis es local. El mapa (graphify-out/) no se sube al repositorio. Nunca bloquea la sesión.
export PATH="$HOME/.local/bin:$PATH" GRAPHIFY_BACKEND=none GRAPHIFY_QUERY_LOG_DISABLE=1
cd "${CLAUDE_PROJECT_DIR:-.}" || exit 0
# Ni el mapa ni las capturas de Taste Skill se suben al repositorio.
excluir=$(git rev-parse --git-path info/exclude 2>/dev/null) && mkdir -p "$(dirname "$excluir")" &&
  for c in graphify-out/ .taste-skill/; do grep -qxF "$c" "$excluir" 2>/dev/null || echo "$c" >> "$excluir"; done
if ! command -v graphify >/dev/null 2>&1; then
  command -v uv >/dev/null 2>&1 || { echo "Graphify no está instalado y falta uv."; exit 0; }
  uv tool install graphifyy==0.9.140 >/dev/null 2>&1 || { echo "No se pudo instalar Graphify."; exit 0; }
fi
if [ -f graphify-out/graph.json ]; then graphify update . >/dev/null 2>&1
else graphify extract . --code-only >/dev/null 2>&1; fi
[ -f graphify-out/graph.json ] && echo "Mapa de Graphify listo: consúltalo antes de búsquedas o lecturas extensas."
exit 0
