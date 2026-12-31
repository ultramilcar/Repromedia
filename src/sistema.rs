//! Lo que depende del sistema: registro de formatos, predeterminados, Papelera,
//! lector de imágenes de Windows, color de la barra de título y ventana única.
//! Todo se registra solo para el usuario actual, sin permisos de administrador.

#[cfg(windows)]
pub use win::*;

#[cfg(windows)]
mod win {
    use crate::formatos::{Tipo, descripcion};
    use image::DynamicImage;
    use std::io::Write;
    use std::os::windows::ffi::OsStrExt;
    use std::os::windows::process::CommandExt;
    use std::path::{Path, PathBuf};
    use std::process::Command;
    use windows::Win32::Foundation::{CloseHandle, GENERIC_READ, HWND};
    use windows::Win32::Graphics::Dwm::*;
    use windows::Win32::Graphics::Imaging::*;
    use windows::Win32::Storage::FileSystem::{FILE_FLAG_FIRST_PIPE_INSTANCE, PIPE_ACCESS_INBOUND, ReadFile};
    use windows::Win32::System::Com::*;
    use windows::Win32::System::Pipes::*;
    use windows::Win32::UI::Shell::*;
    use windows::Win32::UI::WindowsAndMessaging::{ASFW_ANY, AllowSetForegroundWindow, SW_SHOWNORMAL};
    use windows::core::{HSTRING, PCWSTR, w};
    use windows_registry::CURRENT_USER;

    const CLASES: &str = r"Software\Classes";
    const PROPIA: &str = r"Software\Repromedia";

    fn exe() -> PathBuf {
        std::env::current_exe().unwrap_or_default()
    }

    /// Icono dentro del ejecutable (los números los fija build.rs).
    fn icono(tipo: Tipo) -> u32 {
        match tipo {
            Tipo::Video => 2,
            Tipo::Audio => 3,
            Tipo::Imagen => 4,
        }
    }

    fn progid(ext: &str) -> String {
        format!("Repromedia.{ext}")
    }

    pub fn identidad() {
        unsafe {
            let _ = SetCurrentProcessExplicitAppUserModelID(w!("BernardoFunes.Repromedia"));
        }
    }

    pub fn registrar() -> Result<(), String> {
        let r = (|| -> windows_registry::Result<()> {
            let exe = exe().to_string_lossy().into_owned();
            let orden = format!("\"{exe}\" \"%1\"");
            let cap = CURRENT_USER.create(format!(r"{PROPIA}\Capabilities"))?;
            cap.set_string("ApplicationName", "Repromedia")?;
            cap.set_string("ApplicationDescription", "Reproductor de video y audio, y visor de imágenes")?;
            cap.set_string("ApplicationIcon", format!("{exe},0"))?;
            let asoc = cap.create("FileAssociations")?;
            CURRENT_USER
                .create(r"Software\RegisteredApplications")?
                .set_string("Repromedia", format!(r"{PROPIA}\Capabilities"))?;
            let ap = CURRENT_USER.create(format!(r"{CLASES}\Applications\Repromedia.exe"))?;
            ap.set_string("FriendlyAppName", "Repromedia")?;
            ap.create(r"shell\open\command")?.set_string("", &orden)?;
            let soporta = ap.create("SupportedTypes")?;
            for tipo in Tipo::TODOS {
                let ico = format!("{exe},-{}", icono(tipo));
                for ext in tipo.extensiones() {
                    let id = progid(ext);
                    let k = CURRENT_USER.create(format!(r"{CLASES}\{id}"))?;
                    k.set_string("", descripcion(tipo, ext))?;
                    k.set_string("FriendlyTypeName", descripcion(tipo, ext))?;
                    k.create("DefaultIcon")?.set_string("", &ico)?;
                    let abrir = k.create(r"shell\open")?;
                    abrir.set_string("FriendlyAppName", "Repromedia")?;
                    abrir.create("command")?.set_string("", &orden)?;
                    // Miniatura limpia, sin marco de película ni sombra.
                    k.set_u32("Treatment", 0)?;
                    if tipo == Tipo::Audio {
                        // Audio: nunca carátula, siempre su icono. Windows la busca aunque la clave esté
                        // vacía; con el generador de fotos, que no lee audio, se queda en el icono.
                        k.set_string("TypeOverlay", "")?;
                        k.create(r"ShellEx\{E357FCCD-A995-4576-B01F-234630154E96}")?
                            .set_string("", "{C7657C4A-9F68-40FA-A4DF-96BC08EB3551}")?;
                    } else {
                        // Video e imagen: miniatura con el icono en la esquina inferior derecha.
                        k.set_string("TypeOverlay", &ico)?;
                        // Generadores de miniaturas del propio Windows (fotos y fotograma de video).
                        let g = if tipo == Tipo::Video {
                            "{9DBD2C50-62AD-11D0-B806-00C04FD706EC}"
                        } else {
                            "{C7657C4A-9F68-40FA-A4DF-96BC08EB3551}"
                        };
                        k.create(r"ShellEx\{E357FCCD-A995-4576-B01F-234630154E96}")?.set_string("", g)?;
                    }
                    let e = format!(".{ext}");
                    asoc.set_string(&e, &id)?;
                    soporta.set_string(&e, "")?;
                    CURRENT_USER.create(format!(r"{CLASES}\{e}\OpenWithProgids"))?.set_string(&id, "")?;
                }
            }
            Ok(())
        })();
        avisar_cambio();
        r.map_err(|e| e.to_string())
    }

    pub fn desregistrar() {
        for tipo in Tipo::TODOS {
            for ext in tipo.extensiones() {
                let id = progid(ext);
                let _ = CURRENT_USER.remove_tree(format!(r"{CLASES}\{id}"));
                if let Ok(k) =
                    CURRENT_USER.options().read().write().open(format!(r"{CLASES}\.{ext}\OpenWithProgids"))
                {
                    let _ = k.remove_value(&id);
                }
            }
        }
        let _ = CURRENT_USER.remove_tree(format!(r"{CLASES}\Applications\Repromedia.exe"));
        let _ = CURRENT_USER.remove_tree(PROPIA);
        if let Ok(k) = CURRENT_USER.options().read().write().open(r"Software\RegisteredApplications") {
            let _ = k.remove_value("Repromedia");
        }
        avisar_cambio();
    }

    fn avisar_cambio() {
        unsafe { SHChangeNotify(SHCNE_ASSOCCHANGED, SHCNF_IDLIST, None, None) }
    }

    /// Para cada formato, si Windows ya lo abre con Repromedia.
    pub fn predeterminados() -> Vec<(Tipo, &'static str, bool)> {
        unsafe {
            let _ = CoInitializeEx(None, COINIT_APARTMENTTHREADED);
            let reg: Option<IApplicationAssociationRegistration> =
                CoCreateInstance(&ApplicationAssociationRegistration, None, CLSCTX_INPROC_SERVER).ok();
            Tipo::TODOS
                .into_iter()
                .flat_map(|t| t.extensiones().iter().map(move |e| (t, *e)))
                .map(|(t, e)| {
                    let q = HSTRING::from(format!(".{e}"));
                    let si = reg
                        .as_ref()
                        .and_then(|r| r.QueryCurrentDefault(&q, AT_FILEEXTENSION, AL_EFFECTIVE).ok())
                        .map(|p| {
                            let s = p.to_string().unwrap_or_default();
                            CoTaskMemFree(Some(p.0 as *const _));
                            s.eq_ignore_ascii_case(&progid(e)) || s.eq_ignore_ascii_case(r"Applications\Repromedia.exe")
                        })
                        .unwrap_or(false);
                    (t, e, si)
                })
                .collect()
        }
    }

    pub fn abrir_predeterminados() {
        abrir_en_windows("ms-settings:defaultapps?registeredAppUser=Repromedia");
    }

    fn abrir_en_windows(que: &str) {
        unsafe {
            ShellExecuteW(None, w!("open"), &HSTRING::from(que), PCWSTR::null(), PCWSTR::null(), SW_SHOWNORMAL);
        }
    }

    pub fn mostrar_en_carpeta(ruta: &Path) {
        let abs = std::path::absolute(ruta).unwrap_or_else(|_| ruta.into());
        let _ = Command::new("explorer.exe").raw_arg(format!("/select,\"{}\"", abs.display())).spawn();
    }

    pub fn sin_consola(c: &mut Command) {
        c.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
    }

    pub fn a_papelera(ruta: &Path) -> Result<(), String> {
        let abs = std::path::absolute(ruta).map_err(|e| e.to_string())?;
        let mut de: Vec<u16> = abs.as_os_str().encode_wide().collect();
        de.extend([0, 0]);
        let mut op = SHFILEOPSTRUCTW {
            wFunc: FO_DELETE,
            pFrom: PCWSTR(de.as_ptr()),
            // Si la unidad no tiene Papelera, Windows pregunta antes de borrar para siempre.
            fFlags: (FOF_ALLOWUNDO.0 | FOF_NOCONFIRMATION.0 | FOF_SILENT.0 | FOF_NOERRORUI.0 | FOF_WANTNUKEWARNING.0) as u16,
            ..Default::default()
        };
        let r = unsafe { SHFileOperationW(&mut op) };
        if r != 0 {
            return Err(format!("Windows respondió con el código {r}"));
        }
        if op.fAnyOperationsAborted.as_bool() {
            return Err("se canceló".into());
        }
        Ok(())
    }

    /// Lector de imágenes de Windows: HEIC, AVIF, JXR y RAW, según los códecs del equipo.
    pub fn leer_imagen(ruta: &Path) -> Result<DynamicImage, String> {
        let abs = std::path::absolute(ruta).map_err(|e| e.to_string())?;
        (|| -> windows::core::Result<DynamicImage> {
            unsafe {
                let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
                let f: IWICImagingFactory = CoCreateInstance(&CLSID_WICImagingFactory, None, CLSCTX_INPROC_SERVER)?;
                let d = f.CreateDecoderFromFilename(
                    &HSTRING::from(abs.as_os_str()),
                    None,
                    GENERIC_READ,
                    WICDecodeMetadataCacheOnDemand,
                )?;
                let cuadro = d.GetFrame(0)?;
                let c = WICConvertBitmapSource(&GUID_WICPixelFormat32bppRGBA, &cuadro)?;
                let (mut w, mut h) = (0, 0);
                c.GetSize(&mut w, &mut h)?;
                let mut px = vec![0u8; w as usize * h as usize * 4];
                c.CopyPixels(std::ptr::null(), w * 4, &mut px)?;
                let opaca = px.chunks_exact(4).all(|p| p[3] == 255);
                let b = image::RgbaImage::from_raw(w, h, px).unwrap();
                let i = DynamicImage::ImageRgba8(b);
                Ok(if opaca { DynamicImage::ImageRgb8(i.into_rgb8()) } else { i })
            }
        })()
        .map_err(|e| e.message())
    }

    /// Barra de título de Windows 11 con el color de la paleta (en Windows 10 queda oscura).
    pub fn vestir_ventana(hwnd: isize) {
        let h = HWND(hwnd as *mut _);
        let fijar = |a: DWMWINDOWATTRIBUTE, v: u32| unsafe {
            let _ = DwmSetWindowAttribute(h, a, &v as *const u32 as *const _, 4);
        };
        fijar(DWMWA_USE_IMMERSIVE_DARK_MODE, 1);
        fijar(DWMWA_CAPTION_COLOR, 0x001B1406); // #06141B en orden BGR
        fijar(DWMWA_BORDER_COLOR, 0x00453725);
        fijar(DWMWA_TEXT_COLOR, 0x00ABA89B);
    }

    /// Área libre de la pantalla principal (sin la barra de tareas), en puntos.
    pub fn area_libre() -> Option<[f32; 4]> {
        use windows::Win32::Foundation::RECT;
        use windows::Win32::UI::HiDpi::GetDpiForSystem;
        use windows::Win32::UI::WindowsAndMessaging::{SPI_GETWORKAREA, SYSTEM_PARAMETERS_INFO_UPDATE_FLAGS, SystemParametersInfoW};
        let mut r = RECT::default();
        unsafe {
            let nada = SYSTEM_PARAMETERS_INFO_UPDATE_FLAGS(0);
            SystemParametersInfoW(SPI_GETWORKAREA, 0, Some(&mut r as *mut RECT as *mut _), nada).ok()?;
            let e = GetDpiForSystem() as f32 / 96.0;
            Some([r.left as f32 / e, r.top as f32 / e, (r.right - r.left) as f32 / e, (r.bottom - r.top) as f32 / e])
        }
    }

    fn tubo() -> String {
        let u: String =
            std::env::var("USERNAME").unwrap_or_default().chars().map(|c| if c.is_alphanumeric() { c } else { '_' }).collect();
        format!(r"\\.\pipe\Repromedia-{u}")
    }

    /// Si ya hay un reproductor abierto, le entrega el archivo.
    pub fn enviar_a_abierta(ruta: &Path) -> bool {
        let Ok(mut f) = std::fs::OpenOptions::new().write(true).open(tubo()) else { return false };
        unsafe {
            let _ = AllowSetForegroundWindow(ASFW_ANY);
        }
        f.write_all(ruta.to_string_lossy().as_bytes()).is_ok()
    }

    /// Atiende los archivos que envíen otras ventanas.
    pub fn escuchar(recibir: impl Fn(PathBuf) + Send + 'static) {
        std::thread::spawn(move || unsafe {
            let t = CreateNamedPipeW(
                &HSTRING::from(tubo()),
                PIPE_ACCESS_INBOUND | FILE_FLAG_FIRST_PIPE_INSTANCE,
                PIPE_TYPE_BYTE | PIPE_READMODE_BYTE | PIPE_WAIT | PIPE_REJECT_REMOTE_CLIENTS,
                1,
                0,
                65536,
                0,
                None,
            );
            if t.is_invalid() {
                return; // otra ventana ya atiende
            }
            loop {
                // ERROR_PIPE_CONNECTED: el cliente llegó antes; también vale.
                if let Err(e) = ConnectNamedPipe(t, None) {
                    if e.code() != windows::Win32::Foundation::ERROR_PIPE_CONNECTED.to_hresult() {
                        break;
                    }
                }
                let mut todo = vec![];
                let mut b = [0u8; 4096];
                let mut n = 0u32;
                while todo.len() < 1 << 17 && ReadFile(t, Some(&mut b), Some(&mut n), None).is_ok() && n > 0 {
                    todo.extend_from_slice(&b[..n as usize]);
                }
                let _ = DisconnectNamedPipe(t);
                let p = PathBuf::from(String::from_utf8_lossy(&todo).into_owned());
                if p.is_file() {
                    recibir(p);
                }
            }
            let _ = CloseHandle(t);
        });
    }
}

// En otros sistemas solo se usa para desarrollar y probar.
#[cfg(not(windows))]
pub use otro::*;

#[cfg(not(windows))]
mod otro {
    use crate::formatos::Tipo;
    use std::path::{Path, PathBuf};
    use std::process::Command;

    pub fn identidad() {}
    pub fn registrar() -> Result<(), String> {
        Ok(())
    }
    pub fn desregistrar() {}
    pub fn predeterminados() -> Vec<(Tipo, &'static str, bool)> {
        Tipo::TODOS
            .into_iter()
            .flat_map(|t| t.extensiones().iter().enumerate().map(move |(i, e)| (t, *e, i < 2 && t != Tipo::Audio)))
            .collect()
    }
    pub fn abrir_predeterminados() {}
    pub fn mostrar_en_carpeta(_: &Path) {}
    pub fn sin_consola(_: &mut Command) {}
    pub fn a_papelera(ruta: &Path) -> Result<(), String> {
        let d = std::env::temp_dir().join("papelera-repromedia");
        std::fs::create_dir_all(&d).map_err(|e| e.to_string())?;
        std::fs::copy(ruta, d.join(ruta.file_name().unwrap())).map_err(|e| e.to_string())?;
        std::fs::remove_file(ruta).map_err(|e| e.to_string())
    }
    pub fn leer_imagen(_: &Path) -> Result<image::DynamicImage, String> {
        Err("no disponible".into())
    }
    pub fn vestir_ventana(_: isize) {}
    pub fn area_libre() -> Option<[f32; 4]> {
        None
    }
    pub fn enviar_a_abierta(_: &Path) -> bool {
        false
    }
    pub fn escuchar(_: impl Fn(PathBuf) + Send + 'static) {}
}
