# Repromedia

Reproductor de video y audio y visor de imágenes para Windows, hecho en Rust: ligero, sin anuncios, sin cuentas y sin procesos en segundo plano.

- **Descargar:** [Repromedia-Instalador.exe](https://github.com/ultramilcar/Repromedia/releases/latest/download/Repromedia-Instalador.exe)
- **Video y audio:** guarda un tramo (por ejemplo, de 0:20 a 0:30) como copia o en lugar del original.
- **Imágenes:** marcos para señalar, recortar y rotar, también como copia o en lugar del original.
- Al sustituir, el archivo original queda en la Papelera.

## Atajos

| Tecla | Acción |
|---|---|
| Espacio | Reproducir o pausar; en imágenes, la siguiente |
| ← → | 5 segundos atrás o adelante; en imágenes, anterior y siguiente |
| ↑ ↓ / M | Volumen / silenciar |
| Re Pág, Av Pág | Archivo anterior o siguiente de la carpeta |
| E | Editar |
| Ctrl+Z | Deshacer en la edición de imágenes |
| F o doble clic | Pantalla completa |
| Ctrl+O | Abrir archivo |

## Cómo se compila

GitHub Actions compila y prueba cada cambio en Windows (`.github/workflows/windows.yml`). Para publicar una versión se inicia a mano el flujo «Publicar»: sube el instalador ya probado, que es lo que consulta el botón «Buscar actualizaciones».

Los motores son [mpv](https://github.com/mpv-player/mpv) y [FFmpeg](https://github.com/FFmpeg/FFmpeg), ambos con licencia LGPL; el detalle está en `licencias/`.
