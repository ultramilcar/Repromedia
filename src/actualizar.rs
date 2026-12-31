//! Actualizaciones desde las publicaciones del repositorio en GitHub.
//! Solo se consulta cuando el usuario pulsa el botón.
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::io::{Read, Write};
use std::path::PathBuf;
use std::time::Duration;

pub const REPO: &str = "ultramilcar/Repromedia";
pub const VERSION: &str = env!("CARGO_PKG_VERSION");
const INSTALADOR: &str = "Repromedia-Instalador.exe";

#[derive(Deserialize)]
struct Publicacion {
    tag_name: String,
    #[serde(default)]
    body: Option<String>,
    #[serde(default)]
    assets: Vec<Archivo>,
}
#[derive(Deserialize)]
struct Archivo {
    name: String,
    browser_download_url: String,
    #[serde(default)]
    size: u64,
    #[serde(default)]
    digest: Option<String>,
}

#[derive(Clone, Debug)]
pub struct Nueva {
    pub version: String,
    pub notas: String,
    pub url: String,
    pub tam: u64,
    pub sha256: String,
}

fn partes(v: &str) -> [u64; 3] {
    let mut p = [0; 3];
    for (i, x) in v.trim_start_matches('v').split(['.', '-']).take(3).enumerate() {
        p[i] = x.parse().unwrap_or(0);
    }
    p
}

fn agente() -> ureq::Agent {
    let c = ureq::Agent::config_builder()
        .timeout_connect(Some(Duration::from_secs(15)))
        .timeout_recv_response(Some(Duration::from_secs(30)))
        .https_only(true)
        .user_agent(format!("Repromedia/{VERSION}"));
    #[cfg(windows)]
    let c = c.tls_config(
        ureq::tls::TlsConfig::builder()
            .provider(ureq::tls::TlsProvider::NativeTls)
            .root_certs(ureq::tls::RootCerts::PlatformVerifier)
            .build(),
    );
    c.build().into()
}

/// `None` si ya se tiene la última versión.
pub fn buscar() -> Result<Option<Nueva>, String> {
    interpretar(&ultima(REPO)?, VERSION)
}

fn ultima(repo: &str) -> Result<String, String> {
    let sin_red = |e: ureq::Error| {
        match e {
            ureq::Error::StatusCode(404) => "Todavía no hay versiones publicadas.",
            ureq::Error::StatusCode(403 | 429) => "GitHub limitó las consultas por un rato. Intente en una hora.",
            _ => "No se pudo consultar GitHub. Revise su conexión a internet.",
        }
        .to_string()
    };
    agente()
        .get(format!("https://api.github.com/repos/{repo}/releases/latest"))
        .header("Accept", "application/vnd.github+json")
        .call()
        .map_err(sin_red)?
        .body_mut()
        .read_to_string()
        .map_err(sin_red)
}

fn interpretar(json: &str, actual: &str) -> Result<Option<Nueva>, String> {
    let p: Publicacion = serde_json::from_str(json).map_err(|_| "La respuesta de GitHub no se entendió.".to_string())?;
    if partes(&p.tag_name) <= partes(actual) {
        return Ok(None);
    }
    let a = p
        .assets
        .into_iter()
        .find(|a| a.name == INSTALADOR)
        .ok_or("Hay una versión nueva, pero su instalador todavía no está listo.")?;
    let oficial = format!("https://github.com/{REPO}/releases/download/").to_lowercase();
    let sha256 = a.digest.as_deref().and_then(|d| d.strip_prefix("sha256:")).unwrap_or("").to_lowercase();
    if !a.browser_download_url.to_lowercase().starts_with(&oficial) || sha256.len() != 64 {
        return Err("La actualización no se pudo verificar y no se descargará.".into());
    }
    Ok(Some(Nueva {
        version: p.tag_name.trim_start_matches('v').to_string(),
        notas: p.body.unwrap_or_default().trim().to_string(),
        url: a.browser_download_url,
        tam: a.size,
        sha256,
    }))
}

/// Descarga el instalador y comprueba su huella antes de darlo por bueno.
pub fn descargar(n: &Nueva, avance: impl Fn(f32)) -> Result<PathBuf, String> {
    let dir = std::env::temp_dir().join("Repromedia-actualizacion");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let destino = dir.join(INSTALADOR);
    let corte = |_| "La descarga se interrumpió. Intente de nuevo.".to_string();
    let mut r = agente().get(&n.url).call().map_err(corte)?;
    let mut entrada = r.body_mut().as_reader();
    let mut f = std::fs::File::create(&destino).map_err(|e| e.to_string())?;
    let (mut h, mut b, mut leido) = (Sha256::new(), vec![0u8; 1 << 16], 0u64);
    loop {
        let k = entrada.read(&mut b).map_err(|_| "La descarga se interrumpió. Intente de nuevo.".to_string())?;
        if k == 0 {
            break;
        }
        f.write_all(&b[..k]).map_err(|e| e.to_string())?;
        h.update(&b[..k]);
        leido += k as u64;
        avance(leido as f32 / n.tam.max(1) as f32);
    }
    f.sync_all().map_err(|e| e.to_string())?;
    drop(f);
    let huella: String = h.finalize().iter().map(|b| format!("{b:02x}")).collect();
    if huella != n.sha256 {
        let _ = std::fs::remove_file(&destino);
        return Err("La descarga llegó dañada y se descartó. Intente de nuevo.".into());
    }
    Ok(destino)
}

/// Inicia el instalador; él cierra Repromedia, actualiza y la vuelve a abrir.
pub fn instalar(ruta: &std::path::Path) -> Result<(), String> {
    std::process::Command::new(ruta)
        .args(["/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS", "/ACTUALIZAR"])
        .spawn()
        .map(|_| ())
        .map_err(|e| format!("No se pudo iniciar el instalador: {e}"))
}

#[cfg(test)]
mod pruebas {
    use super::*;
    fn json(tag: &str, url: &str) -> String {
        format!(
            r#"{{"tag_name":"{tag}","body":"x","assets":[{{"name":"{INSTALADOR}","browser_download_url":"{url}","size":5,"digest":"sha256:{}"}}]}}"#,
            "a".repeat(64)
        )
    }
    const URL: &str = "https://github.com/ultramilcar/Repromedia/releases/download/v1.10.0/Repromedia-Instalador.exe";
    #[test]
    fn compara_versiones() {
        assert!(interpretar(&json("v1.0.0", URL), "1.0.0").unwrap().is_none());
        assert_eq!(interpretar(&json("v1.10.0", URL), "1.9.3").unwrap().unwrap().version, "1.10.0");
    }
    #[test]
    fn rechaza_otro_origen() {
        assert!(interpretar(&json("v2.0.0", "https://ejemplo.com/x.exe"), "1.0.0").is_err());
    }

    /// Con internet: consulta GitHub y descarga un archivo real comprobando su huella.
    #[test]
    #[ignore]
    fn consulta_y_descarga() {
        let t = match ultima("zhongfly/mpv-winbuild") {
            Err(e) if e.contains("limitó") => return println!("omitida: {e}"), // límite compartido del servidor de pruebas
            r => r.unwrap(),
        };
        assert!(interpretar(&t, "0.0.1").is_err(), "no trae nuestro instalador");
        let t = agente()
            .get(format!("https://api.github.com/repos/{REPO}/releases/tags/motores-1"))
            .call()
            .unwrap()
            .body_mut()
            .read_to_string()
            .unwrap();
        let p: Publicacion = serde_json::from_str(&t).unwrap();
        let a = &p.assets[0];
        let mut n = Nueva {
            version: "1".into(),
            notas: String::new(),
            url: a.browser_download_url.clone(),
            tam: a.size,
            sha256: a.digest.clone().unwrap().replace("sha256:", ""),
        };
        let r = descargar(&n, |_| ()).unwrap();
        assert_eq!(std::fs::metadata(&r).unwrap().len(), a.size);
        n.sha256 = "0".repeat(64);
        assert!(descargar(&n, |_| ()).is_err(), "una huella distinta debe rechazarse");
        assert!(!r.exists());
    }
}
