use serde::{Deserialize, Serialize};
use std::path::PathBuf;

#[derive(Serialize, Deserialize, Clone)]
#[serde(default)]
pub struct Ajustes {
    pub volumen: f64,
    pub silencio: bool,
    pub repetir: bool,
    /// Ya se mostró la pregunta de programa predeterminado.
    pub predeterminado_visto: bool,
}

impl Default for Ajustes {
    fn default() -> Self {
        Self { volumen: 80.0, silencio: false, repetir: false, predeterminado_visto: false }
    }
}

pub fn carpeta() -> PathBuf {
    let base = std::env::var_os("APPDATA")
        .or_else(|| std::env::var_os("XDG_CONFIG_HOME"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    base.join("Repromedia")
}

impl Ajustes {
    pub fn leer() -> Self {
        std::fs::read_to_string(carpeta().join("ajustes.json"))
            .ok()
            .and_then(|t| serde_json::from_str(&t).ok())
            .unwrap_or_default()
    }
    pub fn guardar(&self) {
        let _ = std::fs::create_dir_all(carpeta());
        if let Ok(t) = serde_json::to_string_pretty(self) {
            let _ = std::fs::write(carpeta().join("ajustes.json"), t);
        }
    }
}
