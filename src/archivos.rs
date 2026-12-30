//! Carpeta actual, nombres de copia y sustitución segura del original.
use crate::formatos::{Tipo, tipo_de};
use std::cmp::Ordering;
use std::path::{Path, PathBuf};

/// Orden natural como el del Explorador: «foto 2» va antes que «foto 10».
pub fn orden_natural(a: &str, b: &str) -> Ordering {
    let (a, b) = (a.to_lowercase(), b.to_lowercase());
    let (mut x, mut y) = (a.chars().peekable(), b.chars().peekable());
    loop {
        match (x.peek().copied(), y.peek().copied()) {
            (None, None) => return Ordering::Equal,
            (None, _) => return Ordering::Less,
            (_, None) => return Ordering::Greater,
            (Some(c), Some(d)) if c.is_ascii_digit() && d.is_ascii_digit() => {
                let toma = |it: &mut std::iter::Peekable<std::str::Chars>| {
                    let mut s = String::new();
                    while let Some(c) = it.peek().filter(|c| c.is_ascii_digit()) {
                        s.push(*c);
                        it.next();
                    }
                    s
                };
                let (m, n) = (toma(&mut x), toma(&mut y));
                let (m0, n0) = (m.trim_start_matches('0'), n.trim_start_matches('0'));
                let o = m0.len().cmp(&n0.len()).then_with(|| m0.cmp(n0));
                if o != Ordering::Equal {
                    return o;
                }
            }
            (Some(c), Some(d)) => {
                if c != d {
                    return c.cmp(&d);
                }
                x.next();
                y.next();
            }
        }
    }
}

/// Archivos del mismo tipo en la carpeta del archivo dado, en orden natural.
pub fn lista_carpeta(ruta: &Path, tipo: Tipo) -> Vec<PathBuf> {
    let Some(dir) = ruta.parent() else { return vec![ruta.to_path_buf()] };
    let dir = if dir.as_os_str().is_empty() { Path::new(".") } else { dir };
    let mut v: Vec<PathBuf> = std::fs::read_dir(dir)
        .map(|r| {
            r.flatten()
                .map(|e| e.path())
                .filter(|p| tipo_de(p) == Some(tipo) && !nombre(p).starts_with('.'))
                .collect()
        })
        .unwrap_or_default();
    if !v.iter().any(|p| p == ruta) {
        v.push(ruta.to_path_buf());
    }
    v.sort_by(|a, b| orden_natural(&nombre(a), &nombre(b)));
    v
}

pub fn nombre(ruta: &Path) -> String {
    ruta.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()
}

pub fn tallo(ruta: &Path) -> String {
    ruta.file_stem().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()
}

/// «video (recorte).mp4», y si ya existe, «video (recorte 2).mp4».
pub fn ruta_copia(original: &Path, sufijo: &str, ext: &str) -> PathBuf {
    let dir = original.parent().unwrap_or(Path::new(""));
    let base = tallo(original);
    (1..)
        .map(|n| {
            let marca = if n == 1 { sufijo.to_string() } else { format!("{sufijo} {n}") };
            dir.join(format!("{base} ({marca}).{ext}"))
        })
        .find(|p| !p.exists())
        .unwrap()
}

/// Archivo temporal en la misma carpeta (para poder renombrarlo sin copiar).
pub fn ruta_temporal(original: &Path, ext: &str) -> PathBuf {
    let dir = original.parent().unwrap_or(Path::new(""));
    dir.join(format!(".repromedia-{}-{}.{ext}", std::process::id(), marca_tiempo()))
}

fn marca_tiempo() -> u128 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_micros()).unwrap_or(0)
}

/// Manda el original a la Papelera y pone el archivo nuevo en su lugar.
/// Si algo falla, el original queda intacto y se borra el temporal.
pub fn sustituir(original: &Path, nuevo: &Path) -> Result<(), String> {
    let r = (|| {
        if std::fs::metadata(nuevo).map(|m| m.len()).unwrap_or(0) == 0 {
            return Err("El archivo nuevo quedó vacío; no se tocó el original.".to_string());
        }
        crate::sistema::a_papelera(original)
            .map_err(|e| format!("No se pudo enviar el original a la Papelera: {e}"))?;
        if original.exists() {
            return Err("Windows no permitió mover el original a la Papelera.".to_string());
        }
        std::fs::rename(nuevo, original).map_err(|e| {
            format!("El original está en la Papelera, pero no se pudo colocar el nuevo ({e}). Quedó como «{}».", nombre(nuevo))
        })
    })();
    if r.is_err() && original.exists() {
        let _ = std::fs::remove_file(nuevo);
    }
    r
}

#[cfg(test)]
mod pruebas {
    use super::*;
    #[test]
    fn natural() {
        assert_eq!(orden_natural("foto 2.jpg", "foto 10.jpg"), Ordering::Less);
        assert_eq!(orden_natural("Foto 010", "foto 10"), Ordering::Equal);
        assert_eq!(orden_natural("a", "B"), Ordering::Less);
    }
    #[test]
    fn copia_no_pisa() {
        let d = std::env::temp_dir().join(format!("rm-copia-{}", std::process::id()));
        std::fs::create_dir_all(&d).unwrap();
        let o = d.join("a.mp4");
        assert_eq!(nombre(&ruta_copia(&o, "recorte", "mp4")), "a (recorte).mp4");
        std::fs::write(d.join("a (recorte).mp4"), "x").unwrap();
        assert_eq!(nombre(&ruta_copia(&o, "recorte", "mp4")), "a (recorte 2).mp4");
        std::fs::remove_dir_all(d).unwrap();
    }
}
