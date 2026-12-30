//! Formatos que Repromedia abre, agrupados por tipo.
use std::path::Path;

#[derive(Clone, Copy, PartialEq, Eq, Debug, Hash)]
pub enum Tipo {
    Video,
    Audio,
    Imagen,
}

impl Tipo {
    pub fn nombre(self) -> &'static str {
        match self {
            Tipo::Video => "Video",
            Tipo::Audio => "Audio",
            Tipo::Imagen => "Imagen",
        }
    }
    pub fn extensiones(self) -> &'static [&'static str] {
        match self {
            Tipo::Video => VIDEO,
            Tipo::Audio => AUDIO,
            Tipo::Imagen => IMAGEN,
        }
    }
    pub const TODOS: [Tipo; 3] = [Tipo::Video, Tipo::Audio, Tipo::Imagen];
}

pub const VIDEO: &[&str] = &[
    "mp4", "mkv", "avi", "mov", "wmv", "webm", "m4v", "mpg", "mpeg", "mpe", "m1v", "m2v", "3gp", "3g2", "flv",
    "f4v", "ts", "mts", "m2ts", "vob", "ogv", "ogm", "asf", "divx", "rm", "rmvb", "mxf", "dv", "wtv", "nut", "amv",
];

pub const AUDIO: &[&str] = &[
    "mp3", "m4a", "wav", "flac", "ogg", "opus", "aac", "wma", "m4b", "oga", "aif", "aiff", "aifc", "ape", "wv",
    "tta", "tak", "mka", "mp2", "ac3", "eac3", "dts", "amr", "au", "caf", "dsf", "dff", "mpc", "spx", "ra",
];

pub const IMAGEN: &[&str] = &[
    "jpg", "jpeg", "png", "gif", "webp", "bmp", "tif", "tiff", "heic", "heif", "avif", "svg", "ico", "jfif", "jpe",
    "apng", "dib", "jxl", "jxr", "tga", "psd", "hdr", "exr", "qoi", "dds", "pbm", "pgm", "ppm", "pnm", "pcx", "jp2",
    "j2k", "dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "pef", "srw",
];

pub fn extension(ruta: &Path) -> String {
    ruta.extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_default()
}

pub fn tipo_de(ruta: &Path) -> Option<Tipo> {
    let e = extension(ruta);
    Tipo::TODOS.into_iter().find(|t| t.extensiones().contains(&e.as_str()))
}

/// Descripción que muestra el Explorador, por ejemplo «Video MP4».
#[cfg_attr(not(windows), allow(dead_code))]
pub fn descripcion(tipo: Tipo, ext: &str) -> String {
    format!("{} {}", tipo.nombre(), ext.to_uppercase())
}

#[cfg(test)]
mod pruebas {
    use super::*;
    #[test]
    fn sin_repetidos() {
        let mut v: Vec<_> = Tipo::TODOS.iter().flat_map(|t| t.extensiones()).collect();
        let n = v.len();
        v.sort();
        v.dedup();
        assert_eq!(n, v.len());
    }
    #[test]
    fn clasifica() {
        assert_eq!(tipo_de(Path::new("A/b.JPG")), Some(Tipo::Imagen));
        assert_eq!(tipo_de(Path::new("b.Mp4")), Some(Tipo::Video));
        assert_eq!(tipo_de(Path::new("b.docx")), None);
    }
}
