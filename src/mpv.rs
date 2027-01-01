//! Enlace mínimo con libmpv. La biblioteca se carga solo cuando hace falta
//! (al abrir video o audio), así el visor de imágenes abre sin ese peso.
use eframe::glow::{self, HasContext};
use libloading::Library;
use std::ffi::{CStr, CString, c_char, c_int, c_void};
use std::path::{Path, PathBuf};
use std::sync::{Arc, OnceLock};

type Mango = *mut c_void;
pub type ObtenerProc = Arc<dyn Fn(&CStr) -> *const c_void + Send + Sync>;

#[repr(C)]
struct Evento {
    id: c_int,
    error: c_int,
    respuesta: u64,
    datos: *mut c_void,
}
#[repr(C)]
struct EventoPropiedad {
    nombre: *const c_char,
    formato: c_int,
    datos: *mut c_void,
}
#[repr(C)]
struct EventoFin {
    razon: c_int,
    error: c_int,
}
#[repr(C)]
#[derive(Clone, Copy)]
struct ParamRender {
    tipo: c_int,
    datos: *mut c_void,
}
#[repr(C)]
struct InicioGl {
    obtener: unsafe extern "C" fn(*mut c_void, *const c_char) -> *mut c_void,
    ctx: *mut c_void,
}
#[repr(C)]
struct Fbo {
    fbo: c_int,
    w: c_int,
    h: c_int,
    formato: c_int,
}
#[repr(C)]
#[derive(Clone, Copy)]
union ValorNodo {
    texto: *mut c_char,
    entero: i64,
    lista: *mut ListaNodo,
    bytes: *mut BytesNodo,
}
#[repr(C)]
struct Nodo {
    u: ValorNodo,
    formato: c_int,
}
#[repr(C)]
struct ListaNodo {
    num: c_int,
    valores: *mut Nodo,
    claves: *mut *mut c_char,
}
#[repr(C)]
struct BytesNodo {
    datos: *mut c_void,
    tam: usize,
}

const F_TEXTO: c_int = 1;
const F_BANDERA: c_int = 3;
const F_ENTERO: c_int = 4;
const F_DOBLE: c_int = 5;
const F_MAPA: c_int = 8;
const F_BYTES: c_int = 9;

macro_rules! api {
    ($($campo:ident : $sim:literal => fn($($t:ty),*) $(-> $r:ty)?;)*) => {
        pub struct Api { _lib: Library, $($campo: unsafe extern "C" fn($($t),*) $(-> $r)?,)* }
        impl Api {
            unsafe fn cargar(lib: Library) -> Result<Self, String> {
                unsafe {
                    $(let $campo = *lib.get::<unsafe extern "C" fn($($t),*) $(-> $r)?>($sim)
                        .map_err(|e| e.to_string())?;)*
                    Ok(Self { _lib: lib, $($campo,)* })
                }
            }
        }
    };
}

api! {
    crear: b"mpv_create\0" => fn() -> Mango;
    iniciar: b"mpv_initialize\0" => fn(Mango) -> c_int;
    destruir: b"mpv_terminate_destroy\0" => fn(Mango);
    opcion: b"mpv_set_option_string\0" => fn(Mango, *const c_char, *const c_char) -> c_int;
    orden_async: b"mpv_command_async\0" => fn(Mango, u64, *const *const c_char) -> c_int;
    orden_ret: b"mpv_command_ret\0" => fn(Mango, *const *const c_char, *mut Nodo) -> c_int;
    liberar_nodo: b"mpv_free_node_contents\0" => fn(*mut Nodo);
    leer_texto: b"mpv_get_property_string\0" => fn(Mango, *const c_char) -> *mut c_char;
    liberar: b"mpv_free\0" => fn(*mut c_void);
    observar: b"mpv_observe_property\0" => fn(Mango, u64, *const c_char, c_int) -> c_int;
    esperar: b"mpv_wait_event\0" => fn(Mango, f64) -> *mut Evento;
    al_despertar: b"mpv_set_wakeup_callback\0" => fn(Mango, Option<unsafe extern "C" fn(*mut c_void)>, *mut c_void);
    texto_error: b"mpv_error_string\0" => fn(c_int) -> *const c_char;
    r_crear: b"mpv_render_context_create\0" => fn(*mut Mango, Mango, *mut ParamRender) -> c_int;
    r_aviso: b"mpv_render_context_set_update_callback\0" => fn(Mango, Option<unsafe extern "C" fn(*mut c_void)>, *mut c_void);
    r_estado: b"mpv_render_context_update\0" => fn(Mango) -> u64;
    r_pintar: b"mpv_render_context_render\0" => fn(Mango, *mut ParamRender) -> c_int;
    r_liberar: b"mpv_render_context_free\0" => fn(Mango);
}

pub fn carpeta_motores() -> PathBuf {
    #[cfg(test)]
    if let Some(d) = std::env::var_os("REPROMEDIA_MOTORES") {
        return d.into();
    }
    std::env::current_exe().ok().and_then(|p| p.parent().map(Path::to_path_buf)).unwrap_or_default().join("motores")
}

fn api() -> Result<&'static Api, String> {
    static API: OnceLock<Result<Api, String>> = OnceLock::new();
    API.get_or_init(|| {
        let mut candidatos = vec![carpeta_motores().join(if cfg!(windows) { "libmpv-2.dll" } else { "libmpv.so.2" })];
        if !cfg!(windows) {
            candidatos.push("libmpv.so.2".into());
        }
        let mut fallo = String::new();
        for c in candidatos {
            match unsafe { Library::new(&c) } {
                Ok(l) => return unsafe { Api::cargar(l) },
                Err(e) => fallo = e.to_string(),
            }
        }
        Err(format!("No se encontró el motor de reproducción. Reinstale Repromedia. ({fallo})"))
    })
    .as_ref()
    .map_err(|e| e.clone())
}

fn c(s: &str) -> CString {
    CString::new(s.replace('\0', "")).unwrap()
}

unsafe extern "C" fn despertar(ctx: *mut c_void) {
    let f = unsafe { &*(ctx as *const Box<dyn Fn() + Send + Sync>) };
    f();
}

unsafe extern "C" fn proc_gl(ctx: *mut c_void, nombre: *const c_char) -> *mut c_void {
    let f = unsafe { &*(ctx as *const ObtenerProc) };
    f(unsafe { CStr::from_ptr(nombre) }) as *mut c_void
}

pub enum Aviso {
    Cargado,
    Error(String),
}

#[derive(Clone)]
pub struct Pista {
    pub id: String,
    pub tipo: String,
    pub etiqueta: String,
    pub activa: bool,
}

#[derive(Default)]
pub struct Estado {
    pub tiempo: f64,
    pub duracion: f64,
    pub pausa: bool,
    pub fin: bool,
    pub ancho: i64,
    pub alto: i64,
    pub titulo: String,
}

pub struct Mpv {
    api: &'static Api,
    m: Mango,
    render: Mango,
    pub estado: Estado,
    pub textura: Option<(glow::Texture, glow::Framebuffer, [i32; 2])>,
    aviso: *mut Box<dyn Fn() + Send + Sync>,
    obtener: *mut ObtenerProc,
    forzar: bool,
}

impl Mpv {
    pub fn nuevo(aviso: impl Fn() + Send + Sync + 'static, obtener: ObtenerProc) -> Result<Self, String> {
        let api = api()?;
        unsafe {
            let m = (api.crear)();
            if m.is_null() {
                return Err("No se pudo iniciar el motor de reproducción.".into());
            }
            let op = |k: &str, v: &str| (api.opcion)(m, c(k).as_ptr(), c(v).as_ptr());
            for (k, v) in [
                // Perfil ligero, pero con buena reducción de videos grandes.
                ("profile", "fast"),
                ("dscale", "hermite"),
                ("correct-downscaling", "yes"),
                ("vo", "libmpv"),
                ("hwdec", "auto-safe"),
                ("config", "no"),
                ("load-scripts", "no"),
                ("ytdl", "no"),
                ("terminal", "no"),
                ("osc", "no"),
                ("osd-level", "0"),
                ("input-default-bindings", "no"),
                ("input-media-keys", "no"),
                ("idle", "yes"),
                ("keep-open", "yes"),
                ("audio-display", "no"),
                ("sub-auto", "fuzzy"),
                ("volume-max", "100"),
                // Sin parlantes conectados el video se ve igual.
                ("audio-fallback-to-null", "yes"),
                ("video-timing-offset", "0"),
                ("audio-client-name", "Repromedia"),
                ("hr-seek", "yes"),
                // Fondo de la paleta alrededor del video (la opción cambió de nombre entre versiones).
                ("background", "color"),
                ("background-color", "#1E1E1E"),
                ("border-background", "color"),
                // Teclas multimedia del teclado en Windows.
                ("media-controls", "yes"),
            ] {
                op(k, v);
            }
            let e = (api.iniciar)(m);
            if e < 0 {
                let t = error(api, e);
                (api.destruir)(m);
                return Err(t);
            }
            for (k, f) in [
                ("time-pos", F_DOBLE),
                ("duration", F_DOBLE),
                ("pause", F_BANDERA),
                ("eof-reached", F_BANDERA),
                ("dwidth", F_ENTERO),
                ("dheight", F_ENTERO),
                ("media-title", F_TEXTO),
            ] {
                (api.observar)(m, 0, c(k).as_ptr(), f);
            }
            let aviso: *mut Box<dyn Fn() + Send + Sync> = Box::into_raw(Box::new(Box::new(aviso)));
            let obtener = Box::into_raw(Box::new(obtener));
            let mut yo = Self {
                api,
                m,
                render: std::ptr::null_mut(),
                estado: Estado::default(),
                textura: None,
                aviso,
                obtener,
                forzar: true,
            };
            (api.al_despertar)(m, Some(despertar), aviso as *mut c_void);
            let mut ini = InicioGl { obtener: proc_gl, ctx: obtener as *mut c_void };
            let mut p = [
                ParamRender { tipo: 1, datos: c"opengl".as_ptr() as *mut c_void },
                ParamRender { tipo: 2, datos: &mut ini as *mut _ as *mut c_void },
                ParamRender { tipo: 0, datos: std::ptr::null_mut() },
            ];
            let e = (api.r_crear)(&mut yo.render, m, p.as_mut_ptr());
            if e < 0 {
                yo.render = std::ptr::null_mut();
                return Err(format!("La tarjeta gráfica no permitió iniciar el video ({}).", error(api, e)));
            }
            (api.r_aviso)(yo.render, Some(despertar), aviso as *mut c_void);
            Ok(yo)
        }
    }

    pub fn orden(&self, args: &[&str]) {
        let cs: Vec<CString> = args.iter().map(|a| c(a)).collect();
        let mut ps: Vec<*const c_char> = cs.iter().map(|x| x.as_ptr()).collect();
        ps.push(std::ptr::null());
        unsafe { (self.api.orden_async)(self.m, 0, ps.as_ptr()) };
    }

    pub fn fijar(&self, prop: &str, valor: &str) {
        self.orden(&["set", prop, valor]);
    }

    fn leer(&self, prop: &str) -> Option<String> {
        unsafe {
            let p = (self.api.leer_texto)(self.m, c(prop).as_ptr());
            if p.is_null() {
                return None;
            }
            let s = CStr::from_ptr(p).to_string_lossy().into_owned();
            (self.api.liberar)(p as *mut c_void);
            Some(s)
        }
    }

    pub fn abrir(&mut self, ruta: &Path) {
        self.estado = Estado::default();
        self.fijar("pause", "no");
        // Ruta absoluta para que un nombre raro nunca se tome como protocolo u opción.
        let abs = std::path::absolute(ruta).unwrap_or_else(|_| ruta.to_path_buf());
        self.orden(&["loadfile", &abs.to_string_lossy(), "replace"]);
        self.forzar = true;
    }

    pub fn detener(&mut self) {
        // Síncrono: al volver, el archivo ya no está en uso.
        unsafe {
            let a = [c"stop".as_ptr(), std::ptr::null()];
            (self.api.orden_ret)(self.m, a.as_ptr(), std::ptr::null_mut());
        }
        self.estado = Estado::default();
        for _ in 0..100 {
            if self.leer("idle-active").as_deref() == Some("yes") {
                break;
            }
            std::thread::sleep(std::time::Duration::from_millis(20));
        }
    }

    pub fn alternar_pausa(&mut self) {
        if self.estado.fin {
            self.ir_a(0.0, true);
            self.fijar("pause", "no");
        } else {
            self.orden(&["cycle", "pause"]);
        }
    }

    pub fn ir_a(&mut self, t: f64, exacto: bool) {
        self.estado.tiempo = t;
        self.estado.fin = false;
        self.orden(&["seek", &format!("{t:.3}"), if exacto { "absolute+exact" } else { "absolute+keyframes" }]);
    }

    /// Atiende los eventos pendientes sin bloquear.
    pub fn eventos(&mut self) -> Vec<Aviso> {
        let mut avisos = vec![];
        loop {
            let ev = unsafe { &*(self.api.esperar)(self.m, 0.0) };
            match ev.id {
                0 => break,
                7 if !ev.datos.is_null() => {
                    let f = unsafe { &*(ev.datos as *const EventoFin) };
                    if f.razon == 4 {
                        avisos.push(Aviso::Error(error(self.api, f.error)));
                    }
                }
                8 => avisos.push(Aviso::Cargado),
                22 if !ev.datos.is_null() => {
                    let p = unsafe { &*(ev.datos as *const EventoPropiedad) };
                    let n = unsafe { CStr::from_ptr(p.nombre) }.to_str().unwrap_or("");
                    let e = &mut self.estado;
                    unsafe {
                        match (n, p.formato) {
                            ("time-pos", F_DOBLE) => e.tiempo = *(p.datos as *const f64),
                            ("duration", F_DOBLE) => e.duracion = *(p.datos as *const f64),
                            ("pause", F_BANDERA) => e.pausa = *(p.datos as *const c_int) != 0,
                            ("eof-reached", F_BANDERA) => e.fin = *(p.datos as *const c_int) != 0,
                            ("dwidth", F_ENTERO) => e.ancho = *(p.datos as *const i64),
                            ("dheight", F_ENTERO) => e.alto = *(p.datos as *const i64),
                            ("media-title", F_TEXTO) => {
                                e.titulo = CStr::from_ptr(*(p.datos as *const *const c_char)).to_string_lossy().into_owned()
                            }
                            _ => {}
                        }
                    }
                }
                _ => {}
            }
        }
        avisos
    }

    pub fn pistas(&self) -> Vec<Pista> {
        let n: usize = self.leer("track-list/count").and_then(|s| s.parse().ok()).unwrap_or(0);
        (0..n)
            .filter_map(|i| {
                let g = |k: &str| self.leer(&format!("track-list/{i}/{k}"));
                let tipo = g("type")?;
                if tipo == "video" {
                    return None;
                }
                let id = g("id")?;
                let partes: Vec<String> = [g("title"), g("lang")].into_iter().flatten().filter(|s| !s.is_empty()).collect();
                let etiqueta = if partes.is_empty() { format!("Pista {id}") } else { partes.join(" · ") };
                Some(Pista { id, tipo, etiqueta, activa: g("selected").as_deref() == Some("yes") })
            })
            .collect()
    }

    /// Hay imagen en movimiento (una carátula incrustada no cuenta).
    pub fn tiene_video(&self) -> bool {
        let n: usize = self.leer("track-list/count").and_then(|s| s.parse().ok()).unwrap_or(0);
        (0..n).any(|i| {
            let g = |k: &str| self.leer(&format!("track-list/{i}/{k}"));
            g("type").as_deref() == Some("video") && g("albumart").as_deref() != Some("yes")
        })
    }

    /// Pinta el cuadro actual en la textura propia. Devuelve si hubo que crearla.
    pub fn pintar(&mut self, gl: &glow::Context, w: i32, h: i32) -> bool {
        let (w, h) = (w.max(2), h.max(2));
        let mut nueva = false;
        unsafe {
            if self.textura.is_none() {
                let (Ok(t), Ok(f)) = (gl.create_texture(), gl.create_framebuffer()) else { return false };
                self.textura = Some((t, f, [0, 0]));
                nueva = true;
            }
            let (t, f, tam) = self.textura.as_mut().unwrap();
            if *tam != [w, h] {
                gl.bind_texture(glow::TEXTURE_2D, Some(*t));
                gl.tex_image_2d(
                    glow::TEXTURE_2D,
                    0,
                    glow::RGBA8 as i32,
                    w,
                    h,
                    0,
                    glow::RGBA,
                    glow::UNSIGNED_BYTE,
                    glow::PixelUnpackData::Slice(None),
                );
                for (k, v) in [
                    (glow::TEXTURE_MIN_FILTER, glow::LINEAR),
                    (glow::TEXTURE_MAG_FILTER, glow::LINEAR),
                    (glow::TEXTURE_WRAP_S, glow::CLAMP_TO_EDGE),
                    (glow::TEXTURE_WRAP_T, glow::CLAMP_TO_EDGE),
                ] {
                    gl.tex_parameter_i32(glow::TEXTURE_2D, k, v as i32);
                }
                gl.bind_framebuffer(glow::FRAMEBUFFER, Some(*f));
                gl.framebuffer_texture_2d(glow::FRAMEBUFFER, glow::COLOR_ATTACHMENT0, glow::TEXTURE_2D, Some(*t), 0);
                gl.bind_texture(glow::TEXTURE_2D, None);
                *tam = [w, h];
                self.forzar = true;
            }
            let hay = (self.api.r_estado)(self.render) & 1 != 0;
            if (hay || self.forzar) && self.estado.ancho > 0 {
                self.forzar = false;
                // mpv espera OpenGL en su estado inicial; la interfaz lo deja cambiado.
                for e in [glow::SCISSOR_TEST, glow::BLEND, glow::CULL_FACE, glow::DEPTH_TEST, glow::STENCIL_TEST, glow::FRAMEBUFFER_SRGB]
                {
                    gl.disable(e);
                }
                gl.color_mask(true, true, true, true);
                gl.bind_vertex_array(None);
                gl.use_program(None);
                gl.pixel_store_i32(glow::UNPACK_ALIGNMENT, 4);
                let mut fbo = Fbo { fbo: f.0.get() as c_int, w, h, formato: 0 };
                let (mut voltear, mut esperar): (c_int, c_int) = (0, 0);
                let mut p = [
                    ParamRender { tipo: 3, datos: &mut fbo as *mut _ as *mut c_void },
                    ParamRender { tipo: 4, datos: &mut voltear as *mut _ as *mut c_void },
                    ParamRender { tipo: 12, datos: &mut esperar as *mut _ as *mut c_void },
                    ParamRender { tipo: 0, datos: std::ptr::null_mut() },
                ];
                (self.api.r_pintar)(self.render, p.as_mut_ptr());
            }
            gl.bind_framebuffer(glow::FRAMEBUFFER, None);
        }
        nueva
    }
}

impl Drop for Mpv {
    fn drop(&mut self) {
        unsafe {
            if !self.render.is_null() {
                (self.api.r_aviso)(self.render, None, std::ptr::null_mut());
                (self.api.r_liberar)(self.render);
            }
            (self.api.al_despertar)(self.m, None, std::ptr::null_mut());
            (self.api.destruir)(self.m);
            drop(Box::from_raw(self.aviso));
            drop(Box::from_raw(self.obtener));
        }
    }
}

fn error(api: &Api, e: c_int) -> String {
    let t = unsafe { CStr::from_ptr((api.texto_error)(e)) }.to_string_lossy().into_owned();
    match e {
        -13 => "No se pudo abrir el archivo.".into(),
        -15 => "No se pudo iniciar la salida de video.".into(),
        -14 => "No se encontró un dispositivo de sonido.".into(),
        -16 => "El archivo no contiene audio ni video.".into(),
        -17 => "El archivo está dañado o su formato no se reconoce.".into(),
        _ => t,
    }
}

/// Último recurso para imágenes poco comunes (AVIF, JXL, PSD...): que las lea mpv.
pub fn leer_imagen(ruta: &Path) -> Result<image::RgbaImage, String> {
    let api = api()?;
    unsafe {
        let m = (api.crear)();
        if m.is_null() {
            return Err("No se pudo iniciar el lector de imágenes.".into());
        }
        struct Cierre(&'static Api, Mango);
        impl Drop for Cierre {
            fn drop(&mut self) {
                unsafe { (self.0.destruir)(self.1) }
            }
        }
        let _cierre = Cierre(api, m);
        for (k, v) in [
            ("vo", "null"),
            ("ao", "null"),
            ("config", "no"),
            ("load-scripts", "no"),
            ("ytdl", "no"),
            ("terminal", "no"),
            ("idle", "yes"),
            ("pause", "yes"),
            ("aid", "no"),
            ("sid", "no"),
            ("hwdec", "no"),
            ("image-display-duration", "inf"),
        ] {
            (api.opcion)(m, c(k).as_ptr(), c(v).as_ptr());
        }
        if (api.iniciar)(m) < 0 {
            return Err("No se pudo iniciar el lector de imágenes.".into());
        }
        let abs = std::path::absolute(ruta).unwrap_or_else(|_| ruta.to_path_buf());
        let (a, r) = (c("loadfile"), c(&abs.to_string_lossy()));
        let args = [a.as_ptr(), r.as_ptr(), std::ptr::null()];
        (api.orden_async)(m, 0, args.as_ptr());
        let limite = std::time::Instant::now() + std::time::Duration::from_secs(20);
        loop {
            let ev = &*(api.esperar)(m, 0.5);
            match ev.id {
                7 => {
                    let f = &*(ev.datos as *const EventoFin);
                    return Err(error(api, f.error));
                }
                21 => break,
                _ if std::time::Instant::now() > limite => return Err("La imagen tardó demasiado en abrir.".into()),
                _ => {}
            }
        }
        let (a, v) = (c("screenshot-raw"), c("video"));
        let args = [a.as_ptr(), v.as_ptr(), std::ptr::null()];
        let mut nodo = Nodo { u: ValorNodo { entero: 0 }, formato: 0 };
        if (api.orden_ret)(m, args.as_ptr(), &mut nodo) < 0 || nodo.formato != F_MAPA {
            return Err("No se pudo leer la imagen.".into());
        }
        let l = &*nodo.u.lista;
        let (mut w, mut h, mut paso, mut px) = (0usize, 0usize, 0usize, None);
        for i in 0..l.num as usize {
            let k = CStr::from_ptr(*l.claves.add(i)).to_str().unwrap_or("");
            let n = &*l.valores.add(i);
            match k {
                "w" => w = n.u.entero as usize,
                "h" => h = n.u.entero as usize,
                "stride" => paso = n.u.entero as usize,
                "data" if n.formato == F_BYTES => {
                    let b = &*n.u.bytes;
                    px = Some(std::slice::from_raw_parts(b.datos as *const u8, b.tam));
                }
                _ => {}
            }
        }
        let res = px.filter(|p| w > 0 && h > 0 && paso >= w * 4 && p.len() >= paso * (h - 1) + w * 4).map(|p| {
            let mut out = Vec::with_capacity(w * h * 4);
            for y in 0..h {
                for q in p[y * paso..y * paso + w * 4].chunks_exact(4) {
                    out.extend_from_slice(&[q[2], q[1], q[0], 255]);
                }
            }
            image::RgbaImage::from_raw(w as u32, h as u32, out).unwrap()
        });
        (api.liberar_nodo)(&mut nodo);
        res.ok_or_else(|| "No se pudo leer la imagen.".into())
    }
}
