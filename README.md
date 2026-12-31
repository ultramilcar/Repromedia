# Repromedia

Reproductor y visor para Windows (Rust) y Android (Kotlin): ligero, sin anuncios, sin cuentas y sin procesos en segundo plano.

## Windows

Video, audio e imágenes.

- **Descargar:** [Repromedia-Instalador.exe](https://github.com/ultramilcar/Repromedia/releases/latest/download/Repromedia-Instalador.exe)
- **Video y audio:** guarda un tramo (por ejemplo, de 0:20 a 0:30) como copia o en lugar del original.
- **Imágenes:** marcos para señalar, recortar y rotar, también como copia o en lugar del original.
- Al sustituir, el archivo original queda en la Papelera.

### Atajos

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

## Android

Videos e imágenes, para Android 11 o posterior. La descarga está en [Releases](https://github.com/ultramilcar/Repromedia/releases), en las versiones que dicen «para Android».

- Por orden de llegada al teléfono o por carpetas.
- Saltos de 15 segundos con botones o doble toque a los lados; volumen, silencio y giro de pantalla.
- Marcos, recorte y giro de imágenes; tramos de video. Como copia o en lugar del original.
- **Bóveda:** cada archivo se cifra con AES-256-GCM. La llave depende del PIN y de otra que no sale del teléfono, y tras cinco intentos fallidos hay que esperar. Al desinstalar la aplicación se pierde lo que haya dentro.

## Cómo se compila

GitHub Actions compila y prueba cada cambio: `windows.yml` en Windows y `android.yml` en un emulador. Para publicar una versión se inicia a mano el flujo «Publicar» y se elige Android o Windows: sube lo que ya se probó en `main`, que es lo que consulta el botón «Buscar actualizaciones».

El número de versión está en `Cargo.toml` (Windows) y en `android/version.properties` (Android; ahí también sube `codigo`). La firma de Android sale del secreto `FIRMA` del repositorio, que debe ser siempre el mismo.

## Licencias de terceros

En Windows, los motores son [mpv](https://github.com/mpv-player/mpv) y [FFmpeg](https://github.com/FFmpeg/FFmpeg), ambos LGPL; el detalle está en `licencias/`. En Android: AndroidX Media3, Coil, Telephoto y Tink (Apache 2.0). Iconos Hugeicons (MIT) y letra Poppins (OFL).
