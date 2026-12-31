// Sin ventana de consola en Windows.
#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

mod actualizar;
mod ajustes;
mod app;
mod archivos;
mod corte;
mod formatos;
mod iconos;
mod imagen;
mod mpv;
mod sistema;
mod tema;
mod vistas;

use eframe::egui;
use formatos::Tipo;
use std::path::PathBuf;

fn main() {
    let args: Vec<std::ffi::OsString> = std::env::args_os().skip(1).collect();
    let tiene = |s: &str| args.iter().any(|a| a == s);
    // Órdenes que usa el instalador; no abren ventana.
    if tiene("--registrar") {
        std::process::exit(if sistema::registrar().is_ok() { 0 } else { 1 });
    }
    if tiene("--desregistrar") {
        sistema::desregistrar();
        return;
    }
    anotar_fallos();
    sistema::identidad();
    let rutas: Vec<PathBuf> =
        args.iter().filter(|a| !a.to_string_lossy().starts_with("--")).map(PathBuf::from).filter(|p| p.is_file()).collect();
    let tipo = rutas.first().map(|r| app::tipo_probable(r));
    // Un solo reproductor: dos canciones nunca suenan a la vez. Las imágenes sí abren ventanas aparte.
    if matches!(tipo, Some(Tipo::Audio | Tipo::Video)) && rutas.len() == 1 {
        let abs = std::path::absolute(&rutas[0]).unwrap_or_else(|_| rutas[0].clone());
        if sistema::enviar_a_abierta(&abs) {
            return;
        }
    }
    let preguntar = tiene("--predeterminado");
    let icono = image::load_from_memory(include_bytes!("../recursos/app_simple.png")).unwrap().into_rgba8();
    let tam = if tipo == Some(Tipo::Audio) { app::TAM_AUDIO } else { app::TAM_NORMAL };
    // En pantallas pequeñas o con escala alta, la ventana debe caber sobre la barra de tareas.
    const TITULO: f32 = 40.0;
    let mut sitio = None;
    let mut tam = tam;
    if let Some([x, y, w, h]) = sistema::area_libre() {
        tam = tam.min(egui::vec2(w - 24.0, h - TITULO - 16.0)).max(egui::vec2(540.0, 340.0));
        sitio = Some(egui::pos2(x + (w - tam.x) / 2.0, y + ((h - tam.y - TITULO) / 2.0).max(0.0)));
    }
    let mut ventana = egui::ViewportBuilder::default();
    if let Some(p) = sitio {
        ventana = ventana.with_position(p);
    }
    let opciones = eframe::NativeOptions {
        viewport: ventana
            .with_title("Repromedia")
            .with_app_id("repromedia")
            .with_inner_size(tam)
            .with_min_inner_size([540.0, 340.0])
            .with_drag_and_drop(true)
            .with_icon(egui::IconData { width: icono.width(), height: icono.height(), rgba: icono.into_raw() }),
        centered: sitio.is_none(),
        renderer: eframe::Renderer::Glow,
        ..Default::default()
    };
    let r = eframe::run_native(
        "Repromedia",
        opciones,
        Box::new(move |cc| Ok(Box::new(app::App::nueva(cc, rutas, preguntar).map_err(std::io::Error::other)?))),
    );
    if let Err(e) = r {
        anotar(&format!("inicio: {e}"));
        rfd::MessageDialog::new()
            .set_level(rfd::MessageLevel::Error)
            .set_title("Repromedia")
            .set_description(format!(
                "Repromedia no pudo iniciar la ventana gráfica. Actualice el controlador de su tarjeta de video.\n\nDetalle: {e}"
            ))
            .show();
        std::process::exit(1);
    }
}

fn anotar(t: &str) {
    let d = ajustes::carpeta();
    let _ = std::fs::create_dir_all(&d);
    let _ = std::fs::write(d.join("ultimo-error.txt"), format!("Repromedia {}\n{t}\n", actualizar::VERSION));
}

fn anotar_fallos() {
    let previo = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |i| {
        anotar(&i.to_string());
        previo(i);
    }));
}
