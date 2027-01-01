//! Estado de la aplicación y acciones. El dibujo de cada pantalla está en vistas.rs.
use crate::actualizar::{self, Nueva};
use crate::ajustes::Ajustes;
use crate::archivos::{self, nombre};
use crate::corte;
use crate::formatos::{self, Tipo};
use crate::imagen::{self, Cargada, Marco, Paso};
use crate::mpv::{Aviso, Mpv, ObtenerProc, Pista};
use crate::sistema;
use eframe::egui::{self, Color32, Context, Key, Modifiers, Pos2, Rect, TextureHandle, TextureId, Vec2, ViewportCommand, vec2};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::mpsc::{Receiver, Sender, channel};
use std::time::{Duration, Instant};

pub const TAM_AUDIO: Vec2 = vec2(900.0, 372.0);
pub const TAM_NORMAL: Vec2 = vec2(1120.0, 720.0);

pub enum Mensaje {
    Abrir(PathBuf),
    AbrirDesdeOtra(PathBuf),
    Imagen(u64, Result<Box<Cargada>, String>),
    Etiquetas(u64, Etiquetas),
    TramoListo { sustituir: bool, origen: PathBuf, archivo: PathBuf, res: Result<(), String> },
    ImagenGuardada { sustituida: bool, ruta: PathBuf, res: Result<(), String> },
    Busqueda(Result<Option<Nueva>, String>),
    Descarga(Result<PathBuf, String>),
    Predeterminados(Vec<(Tipo, &'static str, bool)>),
}

#[derive(Default)]
pub struct Etiquetas {
    pub titulo: String,
    pub artista: String,
    pub caratula: Option<egui::ColorImage>,
}

/// Tramo que se está eligiendo en video o audio.
pub struct EdicionAv {
    pub ini: f64,
    pub fin: f64,
    pub txt_ini: String,
    pub txt_fin: String,
    pub probando: bool,
}

#[derive(Clone, Copy, PartialEq)]
pub enum Herramienta {
    Marco,
    Recortar,
}

pub struct EdicionImagen {
    pub pasos: Vec<Paso>,
    pub trabajo: Arc<image::DynamicImage>,
    pub marcos: Vec<Marco>,
    pub herramienta: Herramienta,
    pub color: Color32,
    pub grosor: usize,
    /// Marco que se está arrastrando, en píxeles de la imagen.
    pub trazando: Option<[Pos2; 2]>,
    pub recorte: Rect,
    pub agarre: Option<(i8, i8)>,
}

impl EdicionImagen {
    pub fn tam(&self) -> Vec2 {
        vec2(self.trabajo.width() as f32, self.trabajo.height() as f32)
    }
    pub fn grosor_px(&self) -> f32 {
        let t = self.tam();
        (t.max_elem() * [0.0025, 0.005, 0.010][self.grosor]).max(1.5 + self.grosor as f32)
    }
}

pub struct VistaImagen {
    pub datos: Box<Cargada>,
    pub textura: TextureHandle,
    pub cuadro: usize,
    pub desde: Instant,
    pub zoom: Option<f32>, // None: ajustada a la ventana
    pub centro: Vec2,      // desplazamiento en puntos
    pub edicion: Option<EdicionImagen>,
}

pub enum EstadoActualizacion {
    Buscando,
    AlDia,
    Hay(Nueva),
    Descargando(Arc<std::sync::atomic::AtomicU32>),
    Error(String),
}

pub enum Dialogo {
    Predeterminado { primera: bool },
    Actualizacion(EstadoActualizacion),
    Acerca,
}

pub struct Nota {
    pub texto: String,
    pub ruta: Option<PathBuf>,
    pub error: bool,
    pub hasta: Instant,
}

pub struct App {
    pub ctx: Context,
    pub gl: Arc<eframe::glow::Context>,
    obtener: ObtenerProc,
    tx: Sender<Mensaje>,
    rx: Receiver<Mensaje>,
    pub ajustes: Ajustes,
    pub actual: Option<PathBuf>,
    pub tipo: Option<Tipo>,
    pub lista: Vec<PathBuf>,
    pub indice: usize,
    turno: u64,
    pub mpv: Option<Mpv>,
    pub video: Option<(TextureId, [i32; 2])>,
    pub pistas: Vec<Pista>,
    pub etiquetas: Etiquetas,
    pub caratula: Option<TextureHandle>,
    pub angulo: f32,
    pub edicion: Option<EdicionAv>,
    pub ocupado: bool,
    pub arrastre: Option<f64>,
    pub ultimo_salto: Instant,
    pub imagen: Option<VistaImagen>,
    pub cargando: Option<Instant>,
    pub error: Option<String>,
    pub notas: Vec<Nota>,
    pub dialogo: Option<Dialogo>,
    pub formatos: Vec<(Tipo, &'static str, bool)>,
    pub ultimo_movimiento: Instant,
    pub pantalla_completa: bool,
    pub logo: TextureHandle,
    pub reanudar: Option<f64>,
    fin_previo: bool,
    escuchando: bool,
    titulo: String,
}

impl App {
    pub fn nueva(cc: &eframe::CreationContext<'_>, rutas: Vec<PathBuf>, preguntar: bool) -> Result<Self, String> {
        crate::tema::instalar(&cc.egui_ctx);
        #[allow(unused_variables)]
        {
            use raw_window_handle::{HasWindowHandle, RawWindowHandle};
            if let Ok(RawWindowHandle::Win32(h)) = cc.window_handle().map(|h| h.as_raw()) {
                sistema::vestir_ventana(h.hwnd.get());
            }
        }
        let (tx, rx) = channel();
        let logo = image::load_from_memory(include_bytes!("../recursos/app.png")).map_err(|e| e.to_string())?;
        let logo = cc.egui_ctx.load_texture("logo", imagen::a_vista(&logo, 4096), opciones_textura());
        let ajustes = Ajustes::leer();
        let mut app = Self {
            ctx: cc.egui_ctx.clone(),
            gl: cc.gl.clone().ok_or("Falta OpenGL")?,
            obtener: cc.get_proc_address.clone().ok_or("Falta OpenGL")?,
            tx,
            rx,
            actual: None,
            tipo: None,
            lista: vec![],
            indice: 0,
            turno: 0,
            mpv: None,
            video: None,
            pistas: vec![],
            etiquetas: Etiquetas::default(),
            caratula: None,
            angulo: 0.0,
            edicion: None,
            ocupado: false,
            arrastre: None,
            ultimo_salto: Instant::now(),
            imagen: None,
            cargando: None,
            error: None,
            notas: vec![],
            dialogo: None,
            formatos: vec![],
            ultimo_movimiento: Instant::now(),
            pantalla_completa: false,
            logo,
            reanudar: None,
            fin_previo: false,
            escuchando: false,
            titulo: String::new(),
            ajustes,
        };
        if rutas.len() > 1 {
            // Varios archivos elegidos: forman su propia lista.
            let tipo = tipo_probable(&rutas[0]);
            app.lista = rutas.iter().filter(|r| tipo_probable(r) == tipo).cloned().collect();
            app.abrir_de_lista(&rutas[0]);
        } else if let Some(r) = rutas.first() {
            app.abrir(r);
        }
        if preguntar || (rutas.is_empty() && !app.ajustes.predeterminado_visto) {
            app.abrir_predeterminado(true);
        }
        Ok(app)
    }

    pub fn tarea(&self, f: impl FnOnce() -> Mensaje + Send + 'static) {
        let (tx, ctx) = (self.tx.clone(), self.ctx.clone());
        std::thread::spawn(move || {
            let _ = tx.send(f());
            ctx.request_repaint();
        });
    }

    // ───────────── Abrir ─────────────

    pub fn abrir(&mut self, ruta: &Path) {
        let ruta = std::path::absolute(ruta).unwrap_or_else(|_| ruta.to_path_buf());
        self.lista = archivos::lista_carpeta(&ruta, tipo_probable(&ruta));
        self.abrir_de_lista(&ruta);
    }

    pub fn abrir_de_lista(&mut self, ruta: &Path) {
        let tipo = tipo_probable(ruta);
        self.indice = self.lista.iter().position(|p| p == ruta).unwrap_or(0);
        self.turno += 1;
        self.error = None;
        self.edicion = None;
        self.arrastre = None;
        self.reanudar = None;
        self.fin_previo = false;
        self.pistas.clear();
        let antes = self.tipo;
        self.tipo = Some(tipo);
        self.actual = Some(ruta.to_path_buf());
        self.ultimo_movimiento = Instant::now();
        // La ventana del audio es baja y ancha; la de video e imagen, amplia.
        if antes.is_some() && (antes == Some(Tipo::Audio)) != (tipo == Tipo::Audio) {
            self.acomodar_ventana(tipo);
        }
        if tipo == Tipo::Imagen {
            if let Some(m) = &mut self.mpv {
                m.detener();
            }
            self.cargando = Some(Instant::now());
            let (turno, r) = (self.turno, ruta.to_path_buf());
            let max = self.lado_max();
            self.tarea(move || Mensaje::Imagen(turno, imagen::cargar(&r, max).map(Box::new)));
        } else {
            self.imagen = None;
            self.cargando = None;
            self.etiquetas = Etiquetas { titulo: archivos::tallo(ruta), ..Default::default() };
            self.caratula = None;
            if tipo == Tipo::Audio {
                let (turno, r) = (self.turno, ruta.to_path_buf());
                self.tarea(move || Mensaje::Etiquetas(turno, leer_etiquetas(&r)));
            }
            if let Err(e) = self.asegurar_mpv() {
                self.error = Some(e);
                return;
            }
            let repetir = self.ajustes.repetir;
            let m = self.mpv.as_mut().unwrap();
            m.fijar("vid", if tipo == Tipo::Audio { "no" } else { "auto" });
            m.fijar("loop-file", if repetir { "inf" } else { "no" });
            m.abrir(ruta);
            if !self.escuchando {
                self.escuchando = true;
                let (tx, ctx) = (self.tx.clone(), self.ctx.clone());
                sistema::escuchar(move |p| {
                    let _ = tx.send(Mensaje::AbrirDesdeOtra(p));
                    ctx.request_repaint();
                });
            }
        }
    }

    pub fn lado_max(&self) -> usize {
        self.ctx.input(|i| i.max_texture_side).clamp(2048, 16384)
    }

    fn acomodar_ventana(&mut self, tipo: Tipo) {
        let libre = self.ctx.input(|i| !i.viewport().maximized.unwrap_or(false) && !i.viewport().fullscreen.unwrap_or(false));
        if libre {
            let mut t = if tipo == Tipo::Audio { TAM_AUDIO } else { TAM_NORMAL };
            if let Some([x, y, w, h]) = sistema::area_libre() {
                t = t.min(vec2(w - 24.0, h - 56.0));
                // Si al crecer se saldría de la pantalla principal, se vuelve a centrar.
                if let Some(o) = self.ctx.input(|i| i.viewport().outer_rect) {
                    let pantalla = Rect::from_min_size(egui::pos2(x, y), vec2(w, h));
                    if pantalla.contains(o.min) && !pantalla.contains_rect(Rect::from_min_size(o.min, t + vec2(0.0, 40.0))) {
                        let p = pantalla.min + ((pantalla.size() - t - vec2(0.0, 40.0)) / 2.0).max(Vec2::ZERO);
                        self.ctx.send_viewport_cmd(ViewportCommand::OuterPosition(p));
                    }
                }
            }
            self.ctx.send_viewport_cmd(ViewportCommand::InnerSize(t));
        }
    }

    fn asegurar_mpv(&mut self) -> Result<(), String> {
        if self.mpv.is_none() {
            let ctx = self.ctx.clone();
            // Un cuadro de margen agrupa los avisos seguidos y ahorra repintados.
            let m = Mpv::nuevo(move || ctx.request_repaint(), self.obtener.clone())?;
            self.mpv = Some(m);
            self.aplicar_volumen();
        }
        Ok(())
    }

    pub fn mover(&mut self, paso: i64) {
        let n = self.lista.len() as i64;
        if n < 2 || self.editando() {
            return;
        }
        let i = (self.indice as i64 + paso).rem_euclid(n) as usize;
        let r = self.lista[i].clone();
        if r.exists() {
            self.abrir_de_lista(&r);
        } else {
            // El archivo se borró o movió: se quita de la lista y se sigue.
            self.lista.remove(i);
            if i < self.indice {
                self.indice -= 1;
            }
            self.mover(paso);
        }
    }

    pub fn elegir_archivo(&self) {
        let dir = self.actual.as_ref().and_then(|p| p.parent()).map(Path::to_path_buf);
        let (tx, ctx) = (self.tx.clone(), self.ctx.clone());
        std::thread::spawn(move || {
            let todos: Vec<&str> = Tipo::TODOS.iter().flat_map(|t| t.extensiones().iter().copied()).collect();
            let mut d = rfd::FileDialog::new().set_title("Abrir en Repromedia").add_filter("Video, audio e imágenes", &todos);
            for t in Tipo::TODOS {
                d = d.add_filter(t.nombre(), t.extensiones());
            }
            d = d.add_filter("Todos los archivos", &["*"]);
            if let Some(x) = dir {
                d = d.set_directory(x);
            }
            if let Some(r) = d.pick_file() {
                let _ = tx.send(Mensaje::Abrir(r));
                ctx.request_repaint();
            }
        });
    }

    // ───────────── Reproducción ─────────────

    pub fn aplicar_volumen(&self) {
        if let Some(m) = &self.mpv {
            m.fijar("volume", &format!("{:.0}", self.ajustes.volumen));
            m.fijar("mute", if self.ajustes.silencio { "yes" } else { "no" });
        }
    }

    pub fn cambiar_volumen(&mut self, v: f64) {
        self.ajustes.volumen = v.clamp(0.0, 100.0);
        self.ajustes.silencio = false;
        self.aplicar_volumen();
    }

    pub fn alternar_silencio(&mut self) {
        self.ajustes.silencio = !self.ajustes.silencio;
        self.aplicar_volumen();
        self.ajustes.guardar();
    }

    pub fn alternar_repetir(&mut self) {
        self.ajustes.repetir = !self.ajustes.repetir;
        self.ajustes.guardar();
        if let Some(m) = &self.mpv {
            m.fijar("loop-file", if self.ajustes.repetir && self.edicion.is_none() { "inf" } else { "no" });
        }
    }

    pub fn alternar_pausa(&mut self) {
        if let Some(e) = &mut self.edicion {
            e.probando = false;
        }
        if let Some(m) = &mut self.mpv {
            m.alternar_pausa();
        }
    }

    pub fn saltar(&mut self, d: f64) {
        if let Some(m) = &mut self.mpv {
            let t = (m.estado.tiempo + d).clamp(0.0, (m.estado.duracion - 0.1).max(0.0));
            m.ir_a(t, true);
        }
    }

    /// Mientras se arrastra se piden saltos ligeros; al soltar, uno exacto.
    pub fn buscar_a(&mut self, t: f64, final_: bool) {
        self.arrastre = if final_ { None } else { Some(t) };
        if final_ || self.ultimo_salto.elapsed() > Duration::from_millis(70) {
            self.ultimo_salto = Instant::now();
            let exacto = final_ || self.edicion.is_some() || self.tipo == Some(Tipo::Audio);
            if let Some(m) = &mut self.mpv {
                m.ir_a(t, exacto);
            }
        }
    }

    pub fn tiempo(&self) -> (f64, f64) {
        let e = self.mpv.as_ref().map(|m| (m.estado.tiempo, m.estado.duracion)).unwrap_or_default();
        (self.arrastre.unwrap_or(e.0).clamp(0.0, e.1.max(0.0)), e.1)
    }

    pub fn en_pausa(&self) -> bool {
        self.mpv.as_ref().is_none_or(|m| m.estado.pausa || m.estado.fin)
    }

    // ───────────── Edición de video y audio ─────────────

    pub fn editar_tramo(&mut self) {
        if self.actual.as_ref().is_some_and(|a| !corte::puede_cortar(a)) {
            self.avisar("Este formato solo se puede reproducir; no admite guardar tramos.".into(), None);
            return;
        }
        let (t, d) = self.tiempo();
        if d <= 0.0 {
            return;
        }
        if let Some(m) = &self.mpv {
            m.fijar("pause", "yes");
            m.fijar("loop-file", "no");
        }
        let ini = if t >= d - 1.0 { 0.0 } else { t };
        let fin = (ini + 10.0).min(d);
        self.edicion = Some(EdicionAv {
            ini,
            fin,
            txt_ini: corte::escribir_tiempo(ini, true),
            txt_fin: corte::escribir_tiempo(fin, true),
            probando: false,
        });
    }

    pub fn salir_tramo(&mut self) {
        self.edicion = None;
        if let Some(m) = &self.mpv {
            m.fijar("loop-file", if self.ajustes.repetir { "inf" } else { "no" });
        }
    }

    pub fn fijar_tramo(&mut self, ini: Option<f64>, fin: Option<f64>) {
        let d = self.tiempo().1;
        let Some(e) = &mut self.edicion else { return };
        const MIN: f64 = 0.1;
        if let Some(t) = ini {
            e.ini = t.clamp(0.0, (d - MIN).max(0.0));
            if e.fin < e.ini + MIN {
                e.fin = (e.ini + MIN).min(d);
            }
        }
        if let Some(t) = fin {
            e.fin = t.clamp(MIN.min(d), d);
            if e.ini > e.fin - MIN {
                e.ini = (e.fin - MIN).max(0.0);
            }
        }
        e.txt_ini = corte::escribir_tiempo(e.ini, true);
        e.txt_fin = corte::escribir_tiempo(e.fin, true);
    }

    pub fn probar_tramo(&mut self) {
        let Some(e) = &mut self.edicion else { return };
        e.probando = !e.probando;
        let (si, ini) = (e.probando, e.ini);
        if let Some(m) = &mut self.mpv {
            if si {
                m.ir_a(ini, true);
            }
            m.fijar("pause", if si { "no" } else { "yes" });
        }
    }

    pub fn guardar_tramo(&mut self, sustituir: bool) {
        let (Some(origen), Some(tipo), Some(e)) = (self.actual.clone(), self.tipo, &self.edicion) else { return };
        if self.ocupado {
            return;
        }
        let (ini, fin) = (e.ini, e.fin);
        let ext = corte::ext_copia(&origen, tipo);
        let destino =
            if sustituir { archivos::ruta_temporal(&origen, &ext) } else { archivos::ruta_copia(&origen, "recorte", &ext) };
        if let Some(m) = &self.mpv {
            m.fijar("pause", "yes");
        }
        self.ocupado = true;
        self.tarea(move || {
            let res = corte::cortar(&origen, tipo, ini, fin, &destino);
            Mensaje::TramoListo { sustituir, origen, archivo: destino, res }
        });
    }

    fn tramo_listo(&mut self, sustituir: bool, origen: PathBuf, archivo: PathBuf, res: Result<(), String>) {
        self.ocupado = false;
        if let Err(e) = res {
            self.avisar_error(e);
            return;
        }
        if !sustituir {
            self.salir_tramo();
            self.releer_lista();
            self.avisar(format!("Guardado: {}", nombre(&archivo)), Some(archivo));
            return;
        }
        // Hay que soltar el archivo antes de moverlo.
        let es_actual = self.actual.as_ref() == Some(&origen);
        if es_actual {
            if let Some(m) = &mut self.mpv {
                m.detener();
            }
        }
        match archivos::sustituir(&origen, &archivo) {
            Ok(()) => self.avisar("Original sustituido. El anterior está en la Papelera.".into(), Some(origen.clone())),
            Err(e) => self.avisar_error(e),
        }
        if es_actual && origen.exists() {
            self.abrir_de_lista(&origen);
        }
    }

    // ───────────── Imagen ─────────────

    pub fn editar_imagen(&mut self) {
        // Mientras carga la siguiente todavía se ve la anterior: no se debe editar una por otra.
        if self.cargando.is_some() {
            return;
        }
        let Some(v) = &mut self.imagen else { return };
        let t = v.datos.base.clone();
        v.zoom = None;
        v.centro = Vec2::ZERO;
        v.edicion = Some(EdicionImagen {
            recorte: Rect::from_min_size(Pos2::ZERO, vec2(t.width() as f32, t.height() as f32)),
            trabajo: t,
            pasos: vec![],
            marcos: vec![],
            herramienta: Herramienta::Marco,
            color: COLORES[0],
            grosor: 1,
            trazando: None,
            agarre: None,
        });
        // Una animación se edita sobre su primer cuadro.
        if !v.datos.cuadros.is_empty() {
            v.textura.set(v.datos.vista.clone(), opciones_textura());
        }
    }

    pub fn salir_imagen(&mut self) {
        if let Some(v) = &mut self.imagen {
            if let Some(e) = v.edicion.take() {
                if !Arc::ptr_eq(&e.trabajo, &v.datos.base) {
                    v.textura.set(v.datos.vista.clone(), opciones_textura());
                }
            }
            v.zoom = None;
            v.centro = Vec2::ZERO;
        }
    }

    pub fn dar_paso(&mut self, p: Paso) {
        if let Some(e) = self.imagen.as_mut().and_then(|v| v.edicion.as_mut()) {
            e.pasos.push(p);
        }
        self.recalcular(!matches!(p, Paso::Marco(_)));
    }

    pub fn deshacer(&mut self) {
        let Some(e) = self.imagen.as_mut().and_then(|v| v.edicion.as_mut()) else { return };
        if let Some(p) = e.pasos.pop() {
            self.recalcular(!matches!(p, Paso::Marco(_)));
        }
    }

    fn recalcular(&mut self, pixeles: bool) {
        let max = self.lado_max();
        let Some(v) = &mut self.imagen else { return };
        let Some(e) = &mut v.edicion else { return };
        if pixeles {
            let cambia = e.pasos.iter().any(|p| !matches!(p, Paso::Marco(_)));
            if cambia {
                let (i, m) = imagen::aplicar(&v.datos.base, &e.pasos);
                v.textura.set(imagen::a_vista(&i, max), opciones_textura());
                e.trabajo = Arc::new(i);
                e.marcos = m;
            } else {
                e.trabajo = v.datos.base.clone();
                e.marcos = solo_marcos(&e.pasos);
                v.textura.set(v.datos.vista.clone(), opciones_textura());
            }
            v.zoom = None;
            v.centro = Vec2::ZERO;
        } else if e.pasos.iter().all(|p| matches!(p, Paso::Marco(_))) {
            e.marcos = solo_marcos(&e.pasos);
        } else {
            // Solo cambian los marcos: se rehacen las coordenadas sin tocar la textura.
            e.marcos = imagen::aplicar(&v.datos.base, &e.pasos).1;
        }
        e.recorte = Rect::from_min_size(Pos2::ZERO, e.tam());
        e.trazando = None;
        e.agarre = None;
    }

    pub fn aplicar_recorte(&mut self) -> bool {
        let Some(e) = self.imagen.as_ref().and_then(|v| v.edicion.as_ref()) else { return false };
        let t = e.tam();
        let r = [
            e.recorte.min.x.round().clamp(0.0, t.x - 1.0) as u32,
            e.recorte.min.y.round().clamp(0.0, t.y - 1.0) as u32,
            e.recorte.max.x.round().clamp(1.0, t.x) as u32,
            e.recorte.max.y.round().clamp(1.0, t.y) as u32,
        ];
        if r[2] <= r[0] || r[3] <= r[1] || (r[0] == 0 && r[1] == 0 && r[2] == t.x as u32 && r[3] == t.y as u32) {
            return false;
        }
        self.dar_paso(Paso::Recortar(r));
        true
    }

    /// Por qué no se puede sustituir esta imagen, si es el caso.
    pub fn impide_sustituir(&self) -> Option<&'static str> {
        let (Some(r), Some(v)) = (&self.actual, &self.imagen) else { return Some("") };
        if !v.datos.cuadros.is_empty() {
            return Some("Es una animación: al sustituirla perdería el movimiento. Guárdela como copia.");
        }
        if !imagen::se_puede_escribir(&formatos::extension(r)) {
            return Some("Este formato solo se puede leer. Guárdela como copia (PNG).");
        }
        None
    }

    pub fn guardar_imagen(&mut self, sustituir: bool) {
        if self.ocupado {
            return;
        }
        // Un recorte marcado y no aplicado también cuenta.
        if self.imagen.as_ref().and_then(|v| v.edicion.as_ref()).is_some_and(|e| e.herramienta == Herramienta::Recortar) {
            self.aplicar_recorte();
        }
        let (Some(origen), Some(v)) = (self.actual.clone(), &self.imagen) else { return };
        let Some(e) = &v.edicion else { return };
        if e.pasos.is_empty() {
            self.avisar("Todavía no hay cambios que guardar.".into(), None);
            return;
        }
        let (img, marcos) = (e.trabajo.clone(), e.marcos.clone());
        let (icc, exif) = (v.datos.icc.clone(), v.datos.exif.clone());
        let mut ext = formatos::extension(&origen);
        if !imagen::se_puede_escribir(&ext) || !v.datos.cuadros.is_empty() {
            ext = "png".into();
        }
        self.ocupado = true;
        self.tarea(move || {
            let lista = if marcos.is_empty() { None } else { Some(imagen::dibujar_marcos((*img).clone(), &marcos)) };
            let final_ = lista.as_ref().unwrap_or(&img);
            if sustituir {
                let tmp = archivos::ruta_temporal(&origen, &ext);
                let res = imagen::guardar(final_, &tmp, &ext, icc, exif).and_then(|_| archivos::sustituir(&origen, &tmp));
                Mensaje::ImagenGuardada { sustituida: true, ruta: origen, res }
            } else {
                let d = archivos::ruta_copia(&origen, "editada", &ext);
                let res = imagen::guardar(final_, &d, &ext, icc, exif);
                Mensaje::ImagenGuardada { sustituida: false, ruta: d, res }
            }
        });
    }

    // ───────────── Avisos y diálogos ─────────────

    pub fn avisar(&mut self, texto: String, ruta: Option<PathBuf>) {
        self.notas.push(Nota { texto, ruta, error: false, hasta: Instant::now() + Duration::from_secs(6) });
    }
    pub fn avisar_error(&mut self, texto: String) {
        self.notas.push(Nota { texto, ruta: None, error: true, hasta: Instant::now() + Duration::from_secs(10) });
    }

    fn releer_lista(&mut self) {
        if let (Some(a), Some(t)) = (&self.actual, self.tipo) {
            self.lista = archivos::lista_carpeta(a, t);
            self.indice = self.lista.iter().position(|p| p == a).unwrap_or(0);
        }
    }

    pub fn abrir_predeterminado(&mut self, primera: bool) {
        self.dialogo = Some(Dialogo::Predeterminado { primera });
        self.consultar_formatos();
    }

    pub fn consultar_formatos(&self) {
        self.tarea(|| Mensaje::Predeterminados(sistema::predeterminados()));
    }

    pub fn buscar_actualizacion(&mut self) {
        self.dialogo = Some(Dialogo::Actualizacion(EstadoActualizacion::Buscando));
        self.tarea(|| Mensaje::Busqueda(actualizar::buscar()));
    }

    pub fn descargar_actualizacion(&mut self, n: Nueva) {
        let avance = Arc::new(std::sync::atomic::AtomicU32::new(0));
        self.dialogo = Some(Dialogo::Actualizacion(EstadoActualizacion::Descargando(avance.clone())));
        let ctx = self.ctx.clone();
        self.tarea(move || {
            Mensaje::Descarga(actualizar::descargar(&n, |f| {
                avance.store((f * 1000.0) as u32, std::sync::atomic::Ordering::Relaxed);
                ctx.request_repaint();
            }))
        });
    }

    pub fn editando(&self) -> bool {
        self.edicion.is_some() || self.imagen.as_ref().is_some_and(|v| v.edicion.is_some())
    }

    pub fn fijar_pantalla_completa(&mut self, si: bool) {
        self.pantalla_completa = si;
        self.ctx.send_viewport_cmd(ViewportCommand::Fullscreen(si));
    }

    fn al_frente(&self) {
        self.ctx.send_viewport_cmd(ViewportCommand::Minimized(false));
        self.ctx.send_viewport_cmd(ViewportCommand::Focus);
    }

    fn atender(&mut self) {
        while let Ok(m) = self.rx.try_recv() {
            match m {
                Mensaje::Abrir(p) => self.abrir(&p),
                Mensaje::AbrirDesdeOtra(p) => {
                    self.al_frente();
                    if self.editando() || self.ocupado {
                        self.avisar(format!("Termine la edición para abrir «{}».", nombre(&p)), None);
                    } else {
                        self.abrir(&p);
                    }
                }
                Mensaje::Imagen(t, r) if t == self.turno => {
                    self.cargando = None;
                    match r {
                        Ok(d) => {
                            let textura = self.ctx.load_texture("imagen", d.vista.clone(), opciones_textura());
                            self.imagen = Some(VistaImagen {
                                datos: d,
                                textura,
                                cuadro: 0,
                                desde: Instant::now(),
                                zoom: None,
                                centro: Vec2::ZERO,
                                edicion: None,
                            });
                        }
                        Err(e) => {
                            self.imagen = None;
                            self.error = Some(e);
                        }
                    }
                }
                Mensaje::Etiquetas(t, e) if t == self.turno => {
                    self.caratula = e.caratula.clone().map(|c| self.ctx.load_texture("caratula", c, opciones_textura()));
                    self.etiquetas = Etiquetas { caratula: None, ..e };
                }
                Mensaje::TramoListo { sustituir, origen, archivo, res } => self.tramo_listo(sustituir, origen, archivo, res),
                Mensaje::ImagenGuardada { sustituida, ruta, res } => {
                    self.ocupado = false;
                    match res {
                        Err(e) => self.avisar_error(e),
                        Ok(()) => {
                            self.salir_imagen();
                            if sustituida {
                                self.avisar("Original sustituido. El anterior está en la Papelera.".into(), Some(ruta.clone()));
                                if self.actual.as_ref() == Some(&ruta) {
                                    self.abrir_de_lista(&ruta);
                                }
                            } else {
                                self.releer_lista();
                                self.avisar(format!("Guardado: {}", nombre(&ruta)), Some(ruta));
                            }
                        }
                    }
                }
                Mensaje::Busqueda(r) => {
                    if matches!(self.dialogo, Some(Dialogo::Actualizacion(EstadoActualizacion::Buscando))) {
                        self.dialogo = Some(Dialogo::Actualizacion(match r {
                            Ok(Some(n)) => EstadoActualizacion::Hay(n),
                            Ok(None) => EstadoActualizacion::AlDia,
                            Err(e) => EstadoActualizacion::Error(e),
                        }));
                    }
                }
                Mensaje::Descarga(r) => match r.and_then(|p| actualizar::instalar(&p)) {
                    Ok(()) => self.ctx.send_viewport_cmd(ViewportCommand::Close),
                    Err(e) => self.dialogo = Some(Dialogo::Actualizacion(EstadoActualizacion::Error(e))),
                },
                Mensaje::Predeterminados(v) => self.formatos = v,
                Mensaje::Imagen(..) | Mensaje::Etiquetas(..) => {} // de un archivo que ya se dejó atrás
            }
        }
    }

    fn atender_mpv(&mut self) {
        let Some(m) = &mut self.mpv else { return };
        for a in m.eventos() {
            match a {
                Aviso::Cargado => {
                    self.pistas = m.pistas();
                    if self.tipo == Some(Tipo::Video) && !m.tiene_video() {
                        // MP4 y similares que solo traen sonido se ven como audio.
                        self.tipo = Some(Tipo::Audio);
                    }
                    if let Some(t) = self.reanudar.take() {
                        m.ir_a(t, true);
                    }
                }
                Aviso::Error(e) => self.error = Some(e),
            }
        }
        // Prueba del tramo: se detiene al llegar al final marcado.
        if let Some(e) = &mut self.edicion {
            if e.probando && (m.estado.tiempo >= e.fin || m.estado.fin) {
                e.probando = false;
                m.fijar("pause", "yes");
            }
        }
        let fin = m.estado.fin;
        let termino = fin && !self.fin_previo;
        self.fin_previo = fin;
        // Al terminar una canción sigue la próxima de la carpeta; un video se queda al final.
        if termino && self.tipo == Some(Tipo::Audio) && self.edicion.is_none() && self.indice + 1 < self.lista.len() {
            self.mover(1);
        }
    }

    fn teclado(&mut self) {
        if self.ctx.egui_wants_keyboard_input() || self.dialogo.is_some() {
            return;
        }
        let ctx = self.ctx.clone();
        let tecla = |m: Modifiers, k: Key| ctx.input_mut(|i| i.consume_key(m, k));
        let n = Modifiers::NONE;
        if tecla(Modifiers::COMMAND, Key::O) {
            self.elegir_archivo();
        }
        if tecla(Modifiers::COMMAND, Key::Z) {
            self.deshacer();
        }
        if tecla(n, Key::F) || tecla(n, Key::F11) {
            self.fijar_pantalla_completa(!self.pantalla_completa);
        }
        if !egui::Popup::is_any_open(&self.ctx) && tecla(n, Key::Escape) {
            if self.edicion.is_some() {
                self.salir_tramo();
            } else if self.editando() {
                self.salir_imagen();
            } else if self.pantalla_completa {
                self.fijar_pantalla_completa(false);
            }
        }
        if tecla(n, Key::E) && !self.editando() {
            self.editar();
        }
        let (izq, der) = (tecla(n, Key::ArrowLeft), tecla(n, Key::ArrowRight));
        let (ant, sig) = (tecla(n, Key::PageUp), tecla(n, Key::PageDown));
        if ant {
            self.mover(-1);
        }
        if sig {
            self.mover(1);
        }
        match self.tipo {
            Some(Tipo::Imagen) => {
                if izq {
                    self.mover(-1);
                }
                if der || tecla(n, Key::Space) {
                    self.mover(1);
                }
                if tecla(n, Key::Enter) {
                    self.aplicar_recorte();
                }
                if tecla(n, Key::Num0) {
                    if let Some(v) = &mut self.imagen {
                        v.zoom = None;
                        v.centro = Vec2::ZERO;
                    }
                }
            }
            Some(_) => {
                if tecla(n, Key::Space) || tecla(n, Key::K) {
                    self.alternar_pausa();
                }
                if izq {
                    self.saltar(-5.0);
                }
                if der {
                    self.saltar(5.0);
                }
                let (sube, baja) = (tecla(n, Key::ArrowUp), tecla(n, Key::ArrowDown));
                if sube || baja {
                    self.cambiar_volumen(self.ajustes.volumen + if sube { 5.0 } else { -5.0 });
                }
                if tecla(n, Key::M) {
                    self.alternar_silencio();
                }
                if izq || der || sube || baja {
                    self.ultimo_movimiento = Instant::now();
                }
            }
            None => {}
        }
    }

    pub fn editar(&mut self) {
        match self.tipo {
            Some(Tipo::Imagen) => self.editar_imagen(),
            Some(_) if self.error.is_none() => self.editar_tramo(),
            _ => {}
        }
    }

    fn poner_titulo(&mut self) {
        let t = match &self.actual {
            Some(a) => format!("{} · Repromedia", nombre(a)),
            None => "Repromedia".into(),
        };
        if t != self.titulo {
            self.ctx.send_viewport_cmd(ViewportCommand::Title(t.clone()));
            self.titulo = t;
        }
    }
}

impl eframe::App for App {
    fn logic(&mut self, ctx: &Context, _: &mut eframe::Frame) {
        self.atender();
        self.atender_mpv();
        let soltado = ctx.input(|i| i.raw.dropped_files.first().map(|f| f.path().to_path_buf()));
        if let Some(p) = soltado {
            if !self.editando() && p.is_file() {
                self.abrir(&p);
            }
        }
        self.poner_titulo();
        // No se cierra a mitad de un guardado.
        if self.ocupado && ctx.input(|i| i.viewport().close_requested()) {
            ctx.send_viewport_cmd(ViewportCommand::CancelClose);
            self.avisar("Un momento: se está guardando el archivo.".into(), None);
        }
    }

    fn ui(&mut self, ui: &mut egui::Ui, frame: &mut eframe::Frame) {
        if self.ctx.input(|i| i.pointer.delta() != Vec2::ZERO || i.pointer.any_down()) {
            self.ultimo_movimiento = Instant::now();
        }
        if let Some(f) = self.ctx.input(|i| i.viewport().fullscreen) {
            // Windows también puede sacar la ventana de pantalla completa.
            if !f && self.pantalla_completa && self.ultimo_movimiento.elapsed() > Duration::from_secs(1) {
                self.pantalla_completa = false;
            }
        }
        self.teclado();
        self.dibujar(ui, frame);
    }

    fn on_exit(&mut self, _: Option<&eframe::glow::Context>) {
        self.ajustes.guardar();
        self.mpv = None; // antes de que se cierre OpenGL
    }

    fn clear_color(&self, _: &egui::Visuals) -> [f32; 4] {
        crate::tema::FONDO.to_normalized_gamma_f32()
    }
}

/// Colores para señalar; el primero es el habitual.
pub const COLORES: [Color32; 5] = [
    Color32::from_rgb(0xE5, 0x39, 0x35),
    Color32::from_rgb(0xFD, 0xD8, 0x35),
    Color32::from_rgb(0x1E, 0x88, 0xE5),
    Color32::from_rgb(0xFF, 0xFF, 0xFF),
    Color32::from_rgb(0x1E, 0x1E, 0x1E),
];

pub fn opciones_textura() -> egui::TextureOptions {
    egui::TextureOptions::LINEAR.with_mipmap_mode(Some(egui::TextureFilter::Linear))
}

fn solo_marcos(p: &[Paso]) -> Vec<Marco> {
    p.iter().filter_map(|p| if let Paso::Marco(m) = p { Some(*m) } else { None }).collect()
}

/// Por extensión; si es desconocida, por contenido.
pub fn tipo_probable(r: &Path) -> Tipo {
    formatos::tipo_de(r).unwrap_or_else(|| {
        let es_imagen =
            image::ImageReader::open(r).ok().and_then(|x| x.with_guessed_format().ok()).is_some_and(|x| x.format().is_some());
        if es_imagen { Tipo::Imagen } else { Tipo::Video }
    })
}

fn leer_etiquetas(r: &Path) -> Etiquetas {
    use lofty::prelude::*;
    let mut e = Etiquetas { titulo: archivos::tallo(r), ..Default::default() };
    // Una etiqueta mal formada no debe impedir que suene la canción.
    let leido = std::panic::catch_unwind(|| lofty::read_from_path(r).ok()).ok().flatten();
    let Some(f) = leido else { return e };
    let Some(t) = f.primary_tag().or_else(|| f.first_tag()) else { return e };
    if let Some(x) = t.title().filter(|x| !x.trim().is_empty()) {
        e.titulo = x.trim().to_string();
    }
    let album = t.album().map(|x| x.trim().to_string()).filter(|x| !x.is_empty());
    let artista = t.artist().map(|x| x.trim().to_string()).filter(|x| !x.is_empty());
    e.artista = [artista, album].into_iter().flatten().collect::<Vec<_>>().join(" · ");
    let foto = t
        .pictures()
        .iter()
        .find(|p| p.pic_type() == lofty::picture::PictureType::CoverFront)
        .or_else(|| t.pictures().first());
    if let Some(i) = foto.and_then(|p| image::load_from_memory(p.data()).ok()) {
        let l = i.width().min(i.height());
        let i = i.crop_imm((i.width() - l) / 2, (i.height() - l) / 2, l, l);
        let i = if l > 700 { i.thumbnail(700, 700) } else { i };
        e.caratula = Some(imagen::a_vista(&i, 4096));
    }
    e
}
