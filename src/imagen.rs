//! Lectura, edición y guardado de imágenes.
use crate::formatos::extension;
use eframe::egui::{Color32, ColorImage};
use image::codecs::{gif::GifDecoder, jpeg::JpegDecoder, png::PngDecoder, webp::WebPDecoder};
use image::metadata::Orientation;
use image::{AnimationDecoder, DynamicImage, GenericImageView, ImageDecoder, ImageEncoder, ImageFormat, ImageReader, RgbaImage};
use std::io::{BufReader, BufWriter, Cursor};
use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

const RAW: &[&str] = &["dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "pef", "srw"];
/// Tope de memoria para animaciones largas (se muestran los cuadros que quepan).
const TOPE_ANIMACION: usize = 600 << 20;

pub struct Cargada {
    pub base: Arc<DynamicImage>,
    pub icc: Option<Vec<u8>>,
    pub exif: Option<Vec<u8>>,
    /// Vacío si la imagen no es animada.
    pub cuadros: Vec<(ColorImage, Duration)>,
    pub vista: ColorImage,
}

pub fn cargar(ruta: &Path, lado_max: usize) -> Result<Cargada, String> {
    let ext = extension(ruta);
    if !ruta.exists() {
        return Err("No se encontró el archivo.".into());
    }
    let mut icc = None;
    let mut exif = None;
    let mut cuadros = vec![];
    let img = if ext == "svg" {
        leer_svg(ruta)?
    } else if let Some(i) = (ext == "psd").then(|| leer_psd(ruta)).flatten() {
        i
    } else if RAW.contains(&ext.as_str()) {
        raw_incrustada(ruta).or_else(|| crate::sistema::leer_imagen(ruta).ok()).map(Ok).unwrap_or_else(|| otra(ruta))?
    } else {
        match directa(ruta, &mut icc, &mut exif) {
            Some(i) => {
                cuadros = animacion(ruta, lado_max);
                i
            }
            None => otra(ruta)?,
        }
    };
    let vista = a_vista(&img, lado_max);
    Ok(Cargada { base: Arc::new(img), icc, exif, cuadros, vista })
}

fn directa(ruta: &Path, icc: &mut Option<Vec<u8>>, exif: &mut Option<Vec<u8>>) -> Option<DynamicImage> {
    let mut lector = ImageReader::open(ruta).ok()?.with_guessed_format().ok()?;
    lector.no_limits();
    lector.format()?;
    let mut dec = lector.into_decoder().ok()?;
    *icc = dec.icc_profile().ok().flatten();
    *exif = dec.exif_metadata().ok().flatten();
    let giro = dec.orientation().unwrap_or(Orientation::NoTransforms);
    let mut img = DynamicImage::from_decoder(dec).ok()?;
    img.apply_orientation(giro);
    Some(img)
}

fn otra(ruta: &Path) -> Result<DynamicImage, String> {
    crate::sistema::leer_imagen(ruta).or_else(|_| {
        // FFmpeg arma bien las fotos HEIC de teléfono, que vienen en mosaico; mpv lee AVIF y JXL.
        con_ffmpeg(ruta)
            .ok_or(())
            .or_else(|_| crate::mpv::leer_imagen(ruta).map(DynamicImage::ImageRgba8))
            .map_err(|_| "No se pudo leer esta imagen: está dañada o su formato no está disponible en este equipo.".to_string())
    })
}

/// Imagen combinada que Photoshop guarda al final del PSD (8 y 16 bits; RGB, gris y CMYK).
fn leer_psd(ruta: &Path) -> Option<DynamicImage> {
    let d = std::fs::read(ruta).ok()?;
    let n16 = |p: usize| d.get(p..p + 2).map(|b| u16::from_be_bytes([b[0], b[1]]) as usize);
    let n32 = |p: usize| d.get(p..p + 4).map(|b| u32::from_be_bytes([b[0], b[1], b[2], b[3]]) as usize);
    if !d.starts_with(b"8BPS\0\x01") {
        return None;
    }
    let (canales, h, w, bits, modo) = (n16(12)?, n32(14)?, n32(18)?, n16(22)?, n16(24)?);
    if w == 0 || h == 0 || w > 30000 || h > 30000 || !(bits == 8 || bits == 16) {
        return None;
    }
    let (color, cmyk) = match modo {
        1 | 8 => (1, false),
        3 => (3, false),
        4 => (4, true),
        _ => return None,
    };
    if canales < color {
        return None;
    }
    let mut p = 26;
    for _ in 0..3 {
        p += 4 + n32(p)?;
    }
    let (compresion, paso) = (n16(p)?, bits / 8);
    p += 2;
    let usar = color;
    let mut planos: Vec<Vec<u8>> = Vec::with_capacity(usar);
    match compresion {
        0 => {
            for c in 0..usar {
                let ini = p + c * w * h * paso;
                planos.push(d.get(ini..ini + w * h * paso)?.iter().step_by(paso).copied().collect());
            }
        }
        1 => {
            let mut fila = p + canales * h * 2;
            for c in 0..usar {
                let mut plano = Vec::with_capacity(w * h);
                for y in 0..h {
                    let largo = n16(p + (c * h + y) * 2)?;
                    let src = d.get(fila..fila + largo)?;
                    fila += largo;
                    let mut l = Vec::with_capacity(w * paso);
                    let mut i = 0;
                    while i < src.len() && l.len() < w * paso {
                        let n = src[i] as i8 as i32;
                        i += 1;
                        if n >= 0 {
                            let fin = (i + n as usize + 1).min(src.len());
                            l.extend_from_slice(&src[i..fin]);
                            i = fin;
                        } else if n != -128 {
                            l.extend(std::iter::repeat_n(*src.get(i)?, (1 - n) as usize));
                            i += 1;
                        }
                    }
                    l.resize(w * paso, 0);
                    plano.extend(l.iter().step_by(paso));
                }
                planos.push(plano);
            }
        }
        _ => return None,
    }
    let mut px = Vec::with_capacity(w * h * 3);
    for i in 0..w * h {
        if cmyk {
            let k = planos[3][i] as u32;
            px.extend((0..3).map(|c| (planos[c][i] as u32 * k / 255) as u8));
        } else {
            px.extend((0..3).map(|c| planos[if color == 1 { 0 } else { c }][i]));
        }
    }
    image::RgbImage::from_raw(w as u32, h as u32, px).map(DynamicImage::ImageRgb8)
}

fn con_ffmpeg(ruta: &Path) -> Option<DynamicImage> {
    let mut o = std::process::Command::new(crate::corte::ffmpeg());
    o.args(["-hide_banner", "-nostdin", "-loglevel", "error", "-i"]).arg(std::path::absolute(ruta).ok()?);
    o.args(["-frames:v", "1", "-pix_fmt", "rgba", "-c:v", "tiff", "-f", "image2pipe", "-"]);
    o.stdin(std::process::Stdio::null()).stderr(std::process::Stdio::null());
    crate::sistema::sin_consola(&mut o);
    let r = o.output().ok()?;
    let i = image::load_from_memory_with_format(&r.stdout, ImageFormat::Tiff).ok()?.into_rgba8();
    let opaca = i.pixels().all(|p| p[3] == 255);
    let i = DynamicImage::ImageRgba8(i);
    Some(if opaca { DynamicImage::ImageRgb8(i.into_rgb8()) } else { i })
}

fn animacion(ruta: &Path, lado_max: usize) -> Vec<(ColorImage, Duration)> {
    let abrir = || std::fs::File::open(ruta).ok().map(BufReader::new);
    let formato = ImageReader::open(ruta).ok().and_then(|r| r.with_guessed_format().ok()).and_then(|r| r.format());
    let cuadros = match formato {
        Some(ImageFormat::Gif) => abrir().and_then(|r| GifDecoder::new(r).ok()).map(|d| d.into_frames()),
        Some(ImageFormat::WebP) => {
            abrir().and_then(|r| WebPDecoder::new(r).ok()).filter(|d| d.has_animation()).map(|d| d.into_frames())
        }
        Some(ImageFormat::Png) => abrir()
            .and_then(|r| PngDecoder::new(r).ok())
            .filter(|d| d.is_apng().unwrap_or(false))
            .and_then(|d| d.apng().ok())
            .map(|d| d.into_frames()),
        _ => None,
    };
    let Some(cuadros) = cuadros else { return vec![] };
    let mut v = vec![];
    let mut usado = 0;
    for c in cuadros.map_while(Result::ok) {
        let d: Duration = c.delay().into();
        // Igual que los navegadores: un retardo casi nulo se muestra a 100 ms.
        let d = if d < Duration::from_millis(11) { Duration::from_millis(100) } else { d };
        let img = a_vista(&DynamicImage::ImageRgba8(c.into_buffer()), lado_max);
        usado += img.pixels().len() * 4;
        v.push((img, d));
        if usado > TOPE_ANIMACION {
            break;
        }
    }
    if v.len() < 2 { vec![] } else { v }
}

fn leer_svg(ruta: &Path) -> Result<DynamicImage, String> {
    use resvg::{tiny_skia, usvg};
    let datos = std::fs::read(ruta).map_err(|e| e.to_string())?;
    let fuentes = usvg::FontdbResolver::system();
    let res = usvg::Resolvers { font: &fuentes, ..Default::default() };
    let arbol = usvg::Tree::from_data(&datos, &usvg::Options::default(), &res)
        .map_err(|_| "El archivo SVG está dañado.".to_string())?;
    let t = arbol.size();
    // Los vectores se dibujan grandes para que acercar no los haga borrosos.
    let e = (2400.0 / t.width().max(t.height())).max(1.0).min(8192.0 / t.width().max(t.height()));
    let (w, h) = (((t.width() * e).ceil() as u32).max(1), ((t.height() * e).ceil() as u32).max(1));
    let mut lienzo = tiny_skia::Pixmap::new(w, h).ok_or("La imagen es demasiado grande.")?;
    resvg::render(&arbol, tiny_skia::Transform::from_scale(e, e), &mut lienzo.as_mut());
    let mut px = Vec::with_capacity((w * h * 4) as usize);
    for p in lienzo.pixels() {
        let c = p.demultiply();
        px.extend_from_slice(&[c.red(), c.green(), c.blue(), c.alpha()]);
    }
    Ok(DynamicImage::ImageRgba8(RgbaImage::from_raw(w, h, px).ok_or("SVG vacío")?))
}

/// Las cámaras guardan dentro del RAW un JPG completo: abre al instante y con el color de la cámara.
fn raw_incrustada(ruta: &Path) -> Option<DynamicImage> {
    let datos = std::fs::read(ruta).ok()?;
    let mut mejor: Option<(u64, usize)> = None;
    let mut i = 0;
    let mut vistos = 0;
    while i + 4 < datos.len() && vistos < 60 {
        if datos[i] == 0xFF && datos[i + 1] == 0xD8 && datos[i + 2] == 0xFF {
            vistos += 1;
            if let Ok(d) = JpegDecoder::new(Cursor::new(&datos[i..])) {
                let (w, h) = d.dimensions();
                let area = w as u64 * h as u64;
                if mejor.is_none_or(|m| area > m.0) {
                    mejor = Some((area, i));
                }
            }
            i += 3;
        } else {
            i += 1;
        }
    }
    let (area, pos) = mejor?;
    if area < 640 * 400 {
        return None;
    }
    let mut dec = JpegDecoder::new(Cursor::new(&datos[pos..])).ok()?;
    let propio = dec.orientation().unwrap_or(Orientation::NoTransforms);
    let giro = if propio == Orientation::NoTransforms {
        Orientation::from_exif_chunk(&datos).unwrap_or(propio)
    } else {
        propio
    };
    let mut img = DynamicImage::from_decoder(dec).ok()?;
    img.apply_orientation(giro);
    Some(img)
}

/// Copia para la tarjeta gráfica, reducida si supera el tamaño que admite.
pub fn a_vista(img: &DynamicImage, lado_max: usize) -> ColorImage {
    let (w, h) = img.dimensions();
    let chica;
    let img = if w.max(h) as usize > lado_max {
        chica = img.thumbnail(lado_max as u32, lado_max as u32);
        &chica
    } else {
        img
    };
    let tam = [img.width() as usize, img.height() as usize];
    match img {
        DynamicImage::ImageRgb8(b) => ColorImage::from_rgb(tam, b.as_raw()),
        i if !i.color().has_alpha() => ColorImage::from_rgb(tam, i.to_rgb8().as_raw()),
        i => ColorImage::from_rgba_unmultiplied(tam, i.to_rgba8().as_raw()),
    }
}

// ───────────────────────────── Edición ─────────────────────────────

#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Marco {
    /// x0, y0, x1, y1 en píxeles de la imagen tal como se ve en ese momento.
    pub r: [f32; 4],
    pub color: Color32,
    pub grosor: f32,
}

#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Paso {
    GirarDerecha,
    GirarIzquierda,
    Recortar([u32; 4]),
    Marco(Marco),
}

/// Aplica los pasos en orden. Los marcos quedan aparte, en coordenadas finales.
pub fn aplicar(base: &DynamicImage, pasos: &[Paso]) -> (DynamicImage, Vec<Marco>) {
    let mut img: Option<DynamicImage> = None;
    let mut marcos: Vec<Marco> = vec![];
    for p in pasos {
        let actual = img.as_ref().unwrap_or(base);
        let (w, h) = (actual.width() as f32, actual.height() as f32);
        match *p {
            Paso::GirarDerecha => {
                img = Some(actual.rotate90());
                marcos.iter_mut().for_each(|m| m.r = [h - m.r[3], m.r[0], h - m.r[1], m.r[2]]);
            }
            Paso::GirarIzquierda => {
                img = Some(actual.rotate270());
                marcos.iter_mut().for_each(|m| m.r = [m.r[1], w - m.r[2], m.r[3], w - m.r[0]]);
            }
            Paso::Recortar([x0, y0, x1, y1]) => {
                img = Some(actual.crop_imm(x0, y0, x1 - x0, y1 - y0));
                let (dx, dy) = (x0 as f32, y0 as f32);
                marcos.iter_mut().for_each(|m| m.r = [m.r[0] - dx, m.r[1] - dy, m.r[2] - dx, m.r[3] - dy]);
            }
            Paso::Marco(m) => marcos.push(m),
        }
    }
    (img.unwrap_or_else(|| base.clone()), marcos)
}

/// Radio de las esquinas de un marco, compartido por la vista previa y el guardado.
pub fn radio_marco(m: &Marco) -> f32 {
    (m.grosor * 1.6).min((m.r[2] - m.r[0]).min(m.r[3] - m.r[1]) / 2.0).max(0.0)
}

pub fn dibujar_marcos(img: DynamicImage, marcos: &[Marco]) -> DynamicImage {
    if marcos.is_empty() {
        return img;
    }
    let alfa = img.color().has_alpha();
    let mut b = img.into_rgba8();
    let (w, h) = (b.width() as i64, b.height() as i64);
    for m in marcos {
        let [x0, y0, x1, y1] = m.r;
        let (cx, cy, mx, my) = ((x0 + x1) / 2.0, (y0 + y1) / 2.0, (x1 - x0) / 2.0, (y1 - y0) / 2.0);
        let (g, r) = (m.grosor / 2.0, radio_marco(m));
        let col = m.color;
        let lim = |v: f32, max: i64| (v as i64).clamp(0, max);
        for y in lim(y0 - g - 1.0, h)..lim(y1 + g + 2.0, h) {
            for x in lim(x0 - g - 1.0, w)..lim(x1 + g + 2.0, w) {
                // Distancia al borde de un rectángulo redondeado.
                let qx = (x as f32 + 0.5 - cx).abs() - mx + r;
                let qy = (y as f32 + 0.5 - cy).abs() - my + r;
                let d = qx.max(qy).min(0.0) + qx.max(0.0).hypot(qy.max(0.0)) - r;
                let a = (g - d.abs() + 0.5).clamp(0.0, 1.0);
                if a > 0.0 {
                    let p = b.get_pixel_mut(x as u32, y as u32);
                    for (i, c) in [col.r(), col.g(), col.b(), 255].into_iter().enumerate() {
                        p[i] = (p[i] as f32 * (1.0 - a) + c as f32 * a).round() as u8;
                    }
                }
            }
        }
    }
    let i = DynamicImage::ImageRgba8(b);
    if alfa { i } else { DynamicImage::ImageRgb8(i.into_rgb8()) }
}

/// Formatos en los que se puede escribir el mismo tipo de archivo.
pub fn se_puede_escribir(ext: &str) -> bool {
    matches!(
        ext,
        "jpg" | "jpeg" | "jpe" | "jfif" | "png" | "webp" | "bmp" | "dib" | "tif" | "tiff" | "tga" | "qoi" | "gif" | "ppm" | "pnm"
    )
}

pub fn guardar(img: &DynamicImage, destino: &Path, ext: &str, icc: Option<Vec<u8>>, exif: Option<Vec<u8>>) -> Result<(), String> {
    let r = (|| -> Result<(), String> {
        let f = std::fs::File::create(destino).map_err(|e| format!("No se pudo escribir en la carpeta: {e}"))?;
        let mut w = BufWriter::new(f);
        let e = |e: image::ImageError| format!("No se pudo guardar la imagen: {e}");
        let exif = exif.map(limpiar_exif);
        macro_rules! escribir {
            ($enc:expr, $img:expr) => {{
                let mut enc = $enc;
                if let Some(p) = icc {
                    let _ = enc.set_icc_profile(p);
                }
                if let Some(x) = exif {
                    let _ = enc.set_exif_metadata(x);
                }
                $img.write_with_encoder(enc).map_err(e)?
            }};
        }
        match ext {
            "jpg" | "jpeg" | "jpe" | "jfif" => {
                escribir!(image::codecs::jpeg::JpegEncoder::new_with_quality(&mut w, 95), DynamicImage::ImageRgb8(sobre_blanco(img)))
            }
            "webp" => {
                escribir!(image::codecs::webp::WebPEncoder::new_lossless(&mut w), DynamicImage::ImageRgba8(img.to_rgba8()))
            }
            "png" => escribir!(image::codecs::png::PngEncoder::new(&mut w), img),
            "tif" | "tiff" => escribir!(image::codecs::tiff::TiffEncoder::new(&mut w), img),
            "bmp" | "dib" => DynamicImage::ImageRgb8(sobre_blanco(img)).write_to(&mut w, ImageFormat::Bmp).map_err(e)?,
            "tga" => DynamicImage::ImageRgba8(img.to_rgba8()).write_to(&mut w, ImageFormat::Tga).map_err(e)?,
            "qoi" => DynamicImage::ImageRgba8(img.to_rgba8()).write_to(&mut w, ImageFormat::Qoi).map_err(e)?,
            "gif" => DynamicImage::ImageRgba8(img.to_rgba8()).write_to(&mut w, ImageFormat::Gif).map_err(e)?,
            "ppm" | "pnm" => DynamicImage::ImageRgb8(sobre_blanco(img)).write_to(&mut w, ImageFormat::Pnm).map_err(e)?,
            _ => return Err("Este formato no se puede guardar.".into()),
        }
        std::io::Write::flush(&mut w).map_err(|e| format!("No se pudo guardar la imagen: {e}"))
    })();
    if r.is_err() {
        let _ = std::fs::remove_file(destino);
    }
    r
}

fn sobre_blanco(img: &DynamicImage) -> image::RgbImage {
    if !img.color().has_alpha() {
        return img.to_rgb8();
    }
    let b = img.to_rgba8();
    image::RgbImage::from_fn(b.width(), b.height(), |x, y| {
        let p = b.get_pixel(x, y);
        let m = |c: u8| ((c as u32 * p[3] as u32 + 255 * (255 - p[3] as u32) + 127) / 255) as u8;
        image::Rgb([m(p[0]), m(p[1]), m(p[2])])
    })
}

/// Quita del EXIF la orientación (ya se aplicó) y la miniatura vieja, para que
/// el Explorador no muestre la imagen de antes de editar.
fn limpiar_exif(mut x: Vec<u8>) -> Vec<u8> {
    let _ = Orientation::remove_from_exif_chunk(&mut x);
    let grande = x.starts_with(b"MM");
    let n16 = |b: &[u8]| if grande { u16::from_be_bytes([b[0], b[1]]) } else { u16::from_le_bytes([b[0], b[1]]) };
    let n32 = |b: &[u8]| {
        let a = [b[0], b[1], b[2], b[3]];
        if grande { u32::from_be_bytes(a) } else { u32::from_le_bytes(a) }
    };
    if x.len() > 14 {
        let ifd0 = n32(&x[4..8]) as usize;
        if let Some(b) = x.get(ifd0..ifd0 + 2) {
            let sig = ifd0 + 2 + 12 * n16(b) as usize;
            if let Some(s) = x.get_mut(sig..sig + 4) {
                s.fill(0);
            }
        }
    }
    x
}

#[cfg(test)]
mod pruebas {
    use super::*;
    fn base() -> DynamicImage {
        DynamicImage::ImageRgb8(image::RgbImage::from_fn(40, 20, |x, y| image::Rgb([x as u8 * 6, y as u8 * 12, 0])))
    }
    #[test]
    fn girar_ida_y_vuelta() {
        let b = base();
        let m = Marco { r: [5.0, 3.0, 15.0, 9.0], color: Color32::RED, grosor: 2.0 };
        let (i, ms) = aplicar(&b, &[Paso::Marco(m), Paso::GirarDerecha]);
        assert_eq!((i.width(), i.height()), (20, 40));
        assert_eq!(ms[0].r, [11.0, 5.0, 17.0, 15.0]);
        let (i, ms) = aplicar(&b, &[Paso::Marco(m), Paso::GirarDerecha, Paso::GirarIzquierda]);
        assert_eq!(i.as_bytes(), b.as_bytes());
        assert_eq!(ms[0], m);
    }
    #[test]
    fn marco_sigue_al_contenido() {
        // El marco dibujado antes o después de girar debe pintar los mismos píxeles.
        let b = base();
        let m = Marco { r: [5.0, 3.0, 15.0, 9.0], color: Color32::RED, grosor: 2.0 };
        let (i, ms) = aplicar(&b, &[Paso::Marco(m), Paso::GirarIzquierda]);
        let uno = dibujar_marcos(i, &ms);
        let dos = dibujar_marcos(b, &[m]).rotate270();
        assert_eq!(uno.as_bytes(), dos.as_bytes());
    }
    #[test]
    fn guarda_y_relee() {
        let d = std::env::temp_dir().join(format!("rm-img-{}", std::process::id()));
        std::fs::create_dir_all(&d).unwrap();
        let (i, _) = aplicar(&base(), &[Paso::Recortar([10, 5, 30, 15])]);
        for e in ["jpg", "png", "webp", "bmp", "tif", "tga", "qoi", "gif", "ppm"] {
            let p = d.join(format!("a.{e}"));
            guardar(&i, &p, e, None, None).unwrap();
            let c = cargar(&p, 4096).unwrap();
            assert_eq!((c.base.width(), c.base.height()), (20, 10), "{e}");
        }
        std::fs::remove_dir_all(d).unwrap();
    }

    /// Abre todas las imágenes de muestra (640 x 400). Necesita REPROMEDIA_MUESTRAS.
    #[test]
    #[ignore]
    fn abre_muestras() {
        let dir = std::path::PathBuf::from(std::env::var_os("REPROMEDIA_MUESTRAS").unwrap());
        let mut malos = vec![];
        for p in std::fs::read_dir(dir).unwrap().flatten().map(|e| e.path()) {
            if crate::formatos::tipo_de(&p) != Some(crate::formatos::Tipo::Imagen) {
                continue;
            }
            let r = cargar(&p, 8192);
            let n = crate::archivos::nombre(&p);
            match &r {
                Ok(c) => {
                    // Las muestras son rojas a la izquierda y azules a la derecha.
                    let (w, h) = (c.base.width(), c.base.height());
                    let (a, b) = (c.base.get_pixel(w / 8, h / 2), c.base.get_pixel(w * 7 / 8, h / 2));
                    println!("{n:<20} {w}x{h} cuadros={} {:?} {:?}", c.cuadros.len(), a.0, b.0);
                    let bien = a[0] > 180 && a[2] < 90 && b[2] > 180 && b[0] < 90;
                    if !bien || (w as f32 / h as f32 - 1.6).abs() > 0.02 {
                        malos.push(n);
                    }
                }
                Err(e) => {
                    println!("{n:<20} {e}");
                    malos.push(n);
                }
            }
        }
        assert!(malos.is_empty(), "fallaron: {malos:?}");
    }
}
