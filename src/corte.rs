//! Guardar un tramo de video o audio con FFmpeg, sin recodificar.
use crate::formatos::{Tipo, extension};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};

/// Cómo se escribe cada formato: (contenedor de FFmpeg, códec de audio si hay que rehacerlo).
/// Sin entrada: ese formato solo se puede guardar como copia en otro contenedor.
fn salida(ext: &str) -> Option<(&'static str, Option<&'static str>)> {
    Some(match ext {
        "mp4" | "m4v" | "f4v" => ("mp4", None),
        "mov" => ("mov", None),
        "mkv" => ("matroska", None),
        "webm" => ("webm", None),
        "avi" | "divx" => ("avi", None),
        "wmv" | "asf" | "wma" => ("asf", None),
        "flv" => ("flv", None),
        "mpg" | "mpeg" | "mpe" | "vob" => ("vob", None),
        "m1v" => ("mpeg1video", None),
        "m2v" => ("mpeg2video", None),
        "ts" | "mts" | "m2ts" => ("mpegts", None),
        "3gp" => ("3gp", None),
        "3g2" => ("3g2", None),
        "ogv" | "ogm" => ("ogg", None),
        "mxf" => ("mxf", None),
        "dv" => ("dv", None),
        "nut" => ("nut", None),
        "mp3" => ("mp3", None),
        "mp2" => ("mp2", None),
        "m4a" | "m4b" => ("ipod", None),
        "aac" => ("adts", None),
        // La cabecera de FLAC guarda la duración total: se rehace, sin pérdida.
        "flac" => ("flac", Some("flac")),
        "wav" => ("wav", None),
        "aif" | "aiff" | "aifc" => ("aiff", None),
        "au" => ("au", None),
        "caf" => ("caf", None),
        "ogg" | "oga" | "spx" => ("ogg", None),
        "opus" => ("opus", None),
        "ac3" => ("ac3", None),
        "eac3" => ("eac3", None),
        "dts" => ("dts", None),
        "amr" => ("amr", None),
        "wv" => ("wv", None),
        "tta" => ("tta", Some("tta")), // cuadros de un segundo: se rehace, sin pérdida
        "mka" => ("matroska", None),
        _ => return None,
    })
}

pub fn puede_sustituir(ruta: &Path) -> bool {
    salida(&extension(ruta)).is_some()
}

/// RealMedia no se puede escribir en ningún contenedor actual.
pub fn puede_cortar(ruta: &Path) -> bool {
    !matches!(extension(ruta).as_str(), "rm" | "rmvb")
}

/// Extensión con la que se guardará la copia.
pub fn ext_copia(ruta: &Path, tipo: Tipo) -> String {
    let e = extension(ruta);
    match salida(&e) {
        Some(_) => e,
        None if tipo == Tipo::Audio => "flac".into(),
        None => "mkv".into(),
    }
}

pub fn ffmpeg() -> PathBuf {
    let p = crate::mpv::carpeta_motores().join(if cfg!(windows) { "ffmpeg.exe" } else { "ffmpeg" });
    if p.exists() || cfg!(windows) { p } else { "ffmpeg".into() }
}

pub fn cortar(origen: &Path, tipo: Tipo, inicio: f64, fin: f64, destino: &Path) -> Result<(), String> {
    let ext = extension(destino);
    let (formato, codec) = salida(&ext).ok_or("Este formato no se puede guardar.")?;
    // Si el origen no tiene contenedor propio de escritura (APE, TAK...), el audio pasa a FLAC sin pérdida.
    let codec = codec.or(if tipo == Tipo::Audio && ext == "flac" { Some("flac") } else { None });
    // Primero todo lo que trae el archivo; si algo no cabe en el contenedor, solo imagen y sonido.
    let intentos: [&[&str]; 3] = [
        &["-map", "0:v?", "-map", "0:a?", "-map", "0:s?", "-map", "0:t?"],
        &["-map", "0:v?", "-map", "0:a?"],
        &["-map", if tipo == Tipo::Audio { "0:a:0" } else { "0:v:0" }],
    ];
    let mut fallo = String::new();
    for mapa in intentos {
        let mut o = Command::new(ffmpeg());
        o.args(["-hide_banner", "-nostdin", "-loglevel", "error", "-y"]);
        // En video se salta al cuadro clave (inmediato); el audio se recorre y queda exacto.
        let desde = ["-ss".to_string(), format!("{inicio:.3}")];
        if tipo == Tipo::Audio {
            o.arg("-i").arg(origen).args(&desde);
        } else {
            o.args(&desde).arg("-i").arg(origen);
        }
        o.args(["-t", &format!("{:.3}", (fin - inicio).max(0.05))]);
        o.args(mapa).args(["-c", "copy"]);
        if let Some(a) = codec {
            o.args(["-c:a", a]);
        }
        o.args(["-map_metadata", "0", "-map_chapters", "-1"]);
        if matches!(formato, "mp4" | "mov" | "ipod") {
            o.args(["-movflags", "+faststart"]);
        }
        o.args(["-f", formato]).arg(destino);
        o.stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::piped());
        crate::sistema::sin_consola(&mut o);
        let r = o.output().map_err(|e| format!("No se pudo iniciar el motor de corte: {e}"))?;
        let tam = std::fs::metadata(destino).map(|m| m.len()).unwrap_or(0);
        if r.status.success() && tam > 0 {
            return Ok(());
        }
        fallo = String::from_utf8_lossy(&r.stderr).lines().last().unwrap_or("").trim().to_string();
    }
    let _ = std::fs::remove_file(destino);
    Err(format!("No se pudo guardar el tramo. {fallo}"))
}

/// «1:02:03.5», «2:03», «123» → segundos.
pub fn leer_tiempo(s: &str) -> Option<f64> {
    let s = s.trim().replace(',', ".");
    let p: Vec<&str> = s.split(':').collect();
    if s.is_empty() || p.len() > 3 {
        return None;
    }
    let mut t = 0.0;
    for (i, x) in p.iter().enumerate() {
        let v: f64 = x.trim().parse().ok()?;
        if !(v >= 0.0 && v.is_finite()) || (i > 0 && v >= 60.0) {
            return None;
        }
        t = t * 60.0 + v;
    }
    Some(t)
}

pub fn escribir_tiempo(t: f64, decimas: bool) -> String {
    let t = if t.is_finite() { t.max(0.0) } else { 0.0 };
    let d = if decimas { (t * 10.0).round() as u64 } else { t.floor() as u64 * 10 };
    let (s, r) = (d / 10, d % 10);
    let (h, m, s) = (s / 3600, s / 60 % 60, s % 60);
    let mut o = if h > 0 { format!("{h}:{m:02}:{s:02}") } else { format!("{m}:{s:02}") };
    if decimas {
        o += &format!(".{r}");
    }
    o
}

#[cfg(test)]
mod pruebas {
    use super::*;
    #[test]
    fn tiempos() {
        assert_eq!(leer_tiempo("0:20"), Some(20.0));
        assert_eq!(leer_tiempo("1:02:03,5"), Some(3723.5));
        assert_eq!(leer_tiempo("90"), Some(90.0));
        assert_eq!(leer_tiempo("1:75"), None);
        assert_eq!(leer_tiempo("x"), None);
        assert_eq!(escribir_tiempo(59.96, true), "1:00.0");
        assert_eq!(escribir_tiempo(3723.5, false), "1:02:03");
    }

    fn duracion(p: &Path) -> f64 {
        let r = Command::new(ffmpeg()).args(["-hide_banner", "-i"]).arg(p).output().unwrap();
        let t = String::from_utf8_lossy(&r.stderr).into_owned();
        let d = t.split("Duration: ").nth(1).unwrap_or("").split(',').next().unwrap_or("").to_string();
        leer_tiempo(&d).unwrap_or(-1.0)
    }

    /// Corta de 0:03 a 0:07 todas las muestras y comprueba lo que dura el resultado.
    /// Necesita REPROMEDIA_MUESTRAS y, en Windows, REPROMEDIA_MOTORES.
    #[test]
    #[ignore]
    fn corta_muestras() {
        let dir = PathBuf::from(std::env::var_os("REPROMEDIA_MUESTRAS").unwrap());
        let sal = std::env::temp_dir().join("rm-cortes");
        let _ = std::fs::remove_dir_all(&sal);
        std::fs::create_dir_all(&sal).unwrap();
        let mut malos = vec![];
        for p in std::fs::read_dir(dir).unwrap().flatten().map(|e| e.path()) {
            let Some(t) = crate::formatos::tipo_de(&p).filter(|t| *t != Tipo::Imagen && puede_cortar(&p)) else { continue };
            let d = sal.join(format!("{}.{}", extension(&p), ext_copia(&p, t)));
            let r = cortar(&p, t, 3.0, 7.0, &d);
            let s = if r.is_ok() { duracion(&d) } else { 0.0 };
            println!("{:<28} {:>6.2} s  {:?}", crate::archivos::nombre(&p), s, r);
            // Sin recodificar, el video puede empezar en el cuadro clave anterior (hasta 2 s aquí).
            let max = if t == Tipo::Video { 6.6 } else { 4.5 };
            // MPEG y AAC sueltos no guardan la duración: basta con que se hayan escrito.
            let sin_dato = matches!(extension(&d).as_str(), "m1v" | "m2v" | "aac" | "ac3" | "eac3" | "dts" | "mp2" | "amr");
            if r.is_err() || !(sin_dato || (3.7..max).contains(&s)) {
                malos.push(crate::archivos::nombre(&p));
            }
        }
        assert!(malos.is_empty(), "fallaron: {malos:?}");
    }
}
