//! Paleta y piezas visuales con relieve suave.
use eframe::egui::{
    self, Align2, Color32, CornerRadius, CursorIcon, FontData, FontDefinitions, FontFamily, FontId, Mesh, Painter, Pos2, Rect,
    Response, Sense, Shadow, Shape, Stroke, StrokeKind, TextureId, Ui, Vec2, pos2, vec2,
};
use egui_phosphor::Variant;

pub const FONDO: Color32 = Color32::from_rgb(0x06, 0x14, 0x1B);
pub const PANEL: Color32 = Color32::from_rgb(0x11, 0x21, 0x2D);
pub const RELIEVE: Color32 = Color32::from_rgb(0x25, 0x37, 0x45);
pub const GRIS: Color32 = Color32::from_rgb(0x4A, 0x5C, 0x6A);
pub const SUAVE: Color32 = Color32::from_rgb(0x9B, 0xA8, 0xAB);
pub const CLARO: Color32 = Color32::from_rgb(0xCC, 0xD0, 0xCF);

pub fn mezcla(a: Color32, b: Color32, t: f32) -> Color32 {
    let t = t.clamp(0.0, 1.0);
    let m = |x: u8, y: u8| (x as f32 + (y as f32 - x as f32) * t).round() as u8;
    Color32::from_rgb(m(a.r(), b.r()), m(a.g(), b.g()), m(a.b(), b.b()))
}

pub fn con_alfa(c: Color32, a: u8) -> Color32 {
    Color32::from_rgba_unmultiplied(c.r(), c.g(), c.b(), a)
}

pub fn medio(t: f32) -> FontId {
    FontId::new(t, FontFamily::Name("medio".into()))
}
pub fn negrita(t: f32) -> FontId {
    FontId::new(t, FontFamily::Name("negrita".into()))
}
pub fn normal(t: f32) -> FontId {
    FontId::proportional(t)
}
pub fn lleno(t: f32) -> FontId {
    FontId::new(t, FontFamily::Name("lleno".into()))
}
pub fn trazo(t: f32) -> FontId {
    FontId::new(t, FontFamily::Name("trazo".into()))
}

pub fn instalar(ctx: &egui::Context) {
    let mut f = FontDefinitions::empty();
    let mut poner = |n: &str, b: &'static [u8]| {
        f.font_data.insert(n.into(), FontData::from_static(b).into());
    };
    poner("poppins", include_bytes!("../recursos/Poppins-Regular.ttf"));
    poner("poppins-medio", include_bytes!("../recursos/Poppins-Medium.ttf"));
    poner("poppins-negrita", include_bytes!("../recursos/Poppins-Bold.ttf"));
    poner("ph", Variant::Regular.font_bytes());
    poner("ph-lleno", Variant::Fill.font_bytes());
    for (fam, fuentes) in [
        (FontFamily::Proportional, vec!["poppins", "ph"]),
        (FontFamily::Monospace, vec!["poppins", "ph"]),
        (FontFamily::Name("medio".into()), vec!["poppins-medio", "ph"]),
        (FontFamily::Name("negrita".into()), vec!["poppins-negrita", "ph"]),
        (FontFamily::Name("trazo".into()), vec!["ph", "poppins"]),
        (FontFamily::Name("lleno".into()), vec!["ph-lleno", "poppins"]),
    ] {
        f.families.insert(fam, fuentes.into_iter().map(String::from).collect());
    }
    ctx.set_fonts(f);
    ctx.set_theme(egui::Theme::Dark);
    ctx.all_styles_mut(|s| {
        let v = &mut s.visuals;
        *v = egui::Visuals::dark();
        v.panel_fill = FONDO;
        v.window_fill = PANEL;
        v.extreme_bg_color = FONDO;
        v.faint_bg_color = PANEL;
        v.override_text_color = Some(CLARO);
        v.window_stroke = Stroke::new(1.0, RELIEVE);
        v.window_corner_radius = CornerRadius::same(18);
        v.menu_corner_radius = CornerRadius::same(12);
        v.window_shadow = Shadow { offset: [0, 10], blur: 34, spread: 0, color: Color32::from_black_alpha(150) };
        v.popup_shadow = Shadow { offset: [0, 6], blur: 20, spread: 0, color: Color32::from_black_alpha(130) };
        v.selection.bg_fill = GRIS;
        v.selection.stroke = Stroke::new(1.0, CLARO);
        for (w, fondo) in [
            (&mut v.widgets.noninteractive, PANEL),
            (&mut v.widgets.inactive, PANEL),
            (&mut v.widgets.hovered, RELIEVE),
            (&mut v.widgets.active, GRIS),
            (&mut v.widgets.open, RELIEVE),
        ] {
            w.bg_fill = fondo;
            w.weak_bg_fill = fondo;
            w.bg_stroke = Stroke::NONE;
            w.fg_stroke = Stroke::new(1.0, CLARO);
            w.corner_radius = CornerRadius::same(8);
            w.expansion = 0.0;
        }
        v.widgets.noninteractive.bg_stroke = Stroke::new(1.0, RELIEVE);
        s.spacing.item_spacing = vec2(8.0, 6.0);
        s.spacing.button_padding = vec2(10.0, 6.0);
        s.spacing.menu_margin = egui::Margin::same(8);
        s.interaction.tooltip_delay = 0.5;
        s.animation_time = 0.14;
        for (_, id) in s.text_styles.iter_mut() {
            *id = normal(13.5);
        }
        s.text_styles.insert(egui::TextStyle::Small, normal(11.5));
    });
}

/// Fondo con luz suave desde arriba a la izquierda.
pub fn fondo(p: &Painter, r: Rect) {
    let mut m = Mesh::default();
    m.colored_vertex(r.left_top(), mezcla(PANEL, RELIEVE, 0.35));
    m.colored_vertex(r.right_top(), PANEL);
    m.colored_vertex(r.right_bottom(), FONDO);
    m.colored_vertex(r.left_bottom(), mezcla(FONDO, PANEL, 0.6));
    m.add_triangle(0, 1, 2);
    m.add_triangle(0, 2, 3);
    p.add(m);
}

fn disco_degradado(p: &Painter, c: Pos2, r: f32, arriba: Color32, abajo: Color32) {
    let n = 72;
    let mut m = Mesh::default();
    m.colored_vertex(c, mezcla(arriba, abajo, 0.5));
    for i in 0..n {
        let a = i as f32 / n as f32 * std::f32::consts::TAU;
        let d = vec2(a.cos(), a.sin());
        m.colored_vertex(c + d * r, mezcla(arriba, abajo, (d.x + d.y) / 2.83 + 0.5));
        m.add_triangle(0, 1 + i, 1 + (i + 1) % n);
    }
    p.add(m);
}

/// Círculo en relieve: luz arriba a la izquierda, sombra abajo a la derecha.
pub fn circulo_relieve(p: &Painter, c: Pos2, r: f32, encima: f32, hundido: bool) {
    let caja = Rect::from_center_size(c, Vec2::splat(r * 2.0));
    let esq = CornerRadius::same(r.min(255.0) as u8);
    let k = (r / 34.0).clamp(0.6, 3.0);
    if !hundido {
        let d = (7.0 * k) as i8;
        p.add(Shadow { offset: [d, d], blur: (18.0 * k) as u8, spread: 0, color: Color32::from_black_alpha(130) }.as_shape(caja, esq));
        let l = -(5.0 * k) as i8;
        p.add(Shadow { offset: [l, l], blur: (16.0 * k) as u8, spread: 0, color: con_alfa(GRIS, 46) }.as_shape(caja, esq));
    }
    let (a, b) = (mezcla(PANEL, RELIEVE, 0.75 + 0.25 * encima), mezcla(FONDO, PANEL, 0.75 + 0.4 * encima));
    let (a, b) = if hundido { (b, a) } else { (a, b) };
    disco_degradado(p, c, r, a, b);
    p.circle_stroke(c, r - 0.4, Stroke::new(1.2, con_alfa(GRIS, if hundido { 60 } else { 80 + (60.0 * encima) as u8 })));
}

/// Barra o panel en relieve.
pub fn panel_relieve(p: &Painter, r: Rect, radio: u8, opaco: bool) {
    p.add(Shadow { offset: [6, 10], blur: 30, spread: 0, color: Color32::from_black_alpha(150) }.as_shape(r, radio));
    p.add(Shadow { offset: [-3, -3], blur: 14, spread: 0, color: con_alfa(GRIS, 26) }.as_shape(r, radio));
    p.rect(r, radio, if opaco { PANEL } else { con_alfa(PANEL, 238) }, Stroke::new(1.0, con_alfa(GRIS, 90)), StrokeKind::Inside);
}

/// Botón redondo grande en relieve.
pub fn boton_redondo(ui: &mut Ui, id: &str, c: Pos2, r: f32, icono: &str, pista: &str, activo: bool) -> Response {
    let caja = Rect::from_center_size(c, Vec2::splat(r * 2.0));
    let resp = ui.interact(caja, ui.scope_id().with(id), if activo { Sense::click() } else { Sense::hover() });
    let e = ui.ctx().animate_bool(resp.id, activo && resp.hovered());
    let hundido = resp.is_pointer_button_down_on();
    circulo_relieve(ui.painter(), c, r, e, hundido);
    let col = if activo { mezcla(CLARO, Color32::WHITE, e * 0.6) } else { GRIS };
    ui.painter().text(c, Align2::CENTER_CENTER, icono, lleno(r * 0.72), col);
    if activo { resp.on_hover_cursor(CursorIcon::PointingHand).on_hover_text(pista) } else { resp }
}

/// Botón pequeño, solo icono.
pub fn boton_icono(ui: &mut Ui, icono: &str, pista: &str, marcado: bool, activo: bool) -> Response {
    let (caja, resp) = ui.allocate_exact_size(Vec2::splat(36.0), if activo { Sense::click() } else { Sense::hover() });
    pintar_icono(ui, caja, &resp, icono, marcado, activo);
    if activo { resp.on_hover_cursor(CursorIcon::PointingHand).on_hover_text(pista) } else { resp }
}

pub fn boton_icono_en(ui: &mut Ui, id: &str, c: Pos2, icono: &str, pista: &str, marcado: bool) -> Response {
    let caja = Rect::from_center_size(c, Vec2::splat(38.0));
    let resp = ui.interact(caja, ui.scope_id().with(id), Sense::click());
    pintar_icono(ui, caja, &resp, icono, marcado, true);
    resp.on_hover_cursor(CursorIcon::PointingHand).on_hover_text(pista)
}

fn pintar_icono(ui: &Ui, caja: Rect, resp: &Response, icono: &str, marcado: bool, activo: bool) {
    let e = ui.ctx().animate_bool(resp.id, activo && resp.hovered());
    let c = caja.center();
    let r = caja.width() / 2.0;
    if marcado {
        ui.painter().circle(c, r, con_alfa(GRIS, 110), Stroke::new(1.0, con_alfa(SUAVE, 90)));
    } else if e > 0.0 {
        ui.painter().circle_filled(c, r, con_alfa(GRIS, (e * 70.0) as u8));
    }
    let col = if !activo { GRIS } else if marcado { Color32::WHITE } else { mezcla(SUAVE, Color32::WHITE, 0.45 + e * 0.5) };
    let baja = if activo && resp.is_pointer_button_down_on() { 1.0 } else { 0.0 };
    ui.painter().text(c + vec2(0.0, baja), Align2::CENTER_CENTER, icono, trazo(20.0), col);
}

/// Botón con texto. `fuerte` usa el tono claro de la paleta.
pub fn pildora(ui: &mut Ui, icono: &str, texto: &str, fuerte: bool, activo: bool) -> Response {
    let tinta = if !activo { GRIS } else if fuerte { FONDO } else { CLARO };
    let g = ui.painter().layout_no_wrap(texto.to_string(), medio(13.5), tinta);
    let ancho_ico = if icono.is_empty() { 0.0 } else if texto.is_empty() { 16.0 } else { 24.0 };
    let tam = vec2(g.size().x + ancho_ico + 30.0, 36.0);
    let (caja, resp) = ui.allocate_exact_size(tam, if activo { Sense::click() } else { Sense::hover() });
    let e = ui.ctx().animate_bool(resp.id, activo && resp.hovered());
    let hundido = activo && resp.is_pointer_button_down_on();
    let p = ui.painter();
    if activo && !hundido {
        p.add(Shadow { offset: [3, 4], blur: 12, spread: 0, color: Color32::from_black_alpha(110) }.as_shape(caja, 18));
    }
    let fondo = match (fuerte && activo, hundido) {
        (true, false) => mezcla(CLARO, Color32::WHITE, e * 0.5),
        (true, true) => SUAVE,
        (false, false) => mezcla(mezcla(PANEL, RELIEVE, 0.7), GRIS, e * 0.5),
        (false, true) => PANEL,
    };
    p.rect(caja, 18, fondo, Stroke::new(1.0, con_alfa(GRIS, if fuerte { 0 } else { 110 })), StrokeKind::Inside);
    let mut x = caja.left() + 15.0;
    if ancho_ico > 0.0 {
        p.text(pos2(x + 8.0, caja.center().y), Align2::CENTER_CENTER, icono, trazo(17.0), tinta);
        x += ancho_ico;
    }
    let y = caja.center().y - g.size().y / 2.0;
    p.galley(pos2(x, y), g, tinta);
    if activo { resp.on_hover_cursor(CursorIcon::PointingHand) } else { resp }
}

/// Deslizador horizontal de 0 a 1.
pub fn deslizador(ui: &mut Ui, ancho: f32, valor: f32) -> Option<f32> {
    let (caja, resp) = ui.allocate_exact_size(vec2(ancho, 28.0), Sense::click_and_drag());
    let util = caja.shrink2(vec2(7.0, 0.0));
    let nuevo = resp.interact_pointer_pos().filter(|_| resp.dragged() || resp.clicked() || resp.is_pointer_button_down_on());
    let nuevo = nuevo.map(|p| ((p.x - util.left()) / util.width()).clamp(0.0, 1.0));
    let v = nuevo.unwrap_or(valor).clamp(0.0, 1.0);
    let y = caja.center().y;
    let x = util.left() + util.width() * v;
    let p = ui.painter();
    p.line_segment([pos2(util.left(), y), pos2(util.right(), y)], Stroke::new(3.0, RELIEVE));
    p.line_segment([pos2(util.left(), y), pos2(x, y)], Stroke::new(3.0, SUAVE));
    p.circle_filled(pos2(x, y), 5.5, CLARO);
    resp.on_hover_cursor(CursorIcon::PointingHand);
    nuevo
}

/// Disco de vinilo con la carátula al centro.
pub fn vinilo(p: &Painter, c: Pos2, r: f32, angulo: f32, caratula: Option<TextureId>) {
    // Base en relieve.
    circulo_relieve(p, c, r, 0.0, false);
    let rd = r * 0.86;
    disco_degradado(p, c, rd, Color32::from_rgb(0x0B, 0x19, 0x22), Color32::from_rgb(0x03, 0x0B, 0x10));
    p.circle_stroke(c, rd, Stroke::new(1.5, Color32::from_black_alpha(170)));
    // Surcos.
    let interior = r * 0.56;
    let n = 15;
    for i in 1..n {
        let q = interior + (rd - interior) * i as f32 / n as f32;
        let a = if i % 4 == 0 { 34 } else { 17 };
        p.circle_stroke(c, q, Stroke::new(1.0, con_alfa(GRIS, a)));
    }
    // Reflejos fijos, como la luz sobre un disco que gira.
    for centro in [-2.2f32, 0.94] {
        let (pasos, media) = (18, 0.38);
        let mut m = Mesh::default();
        for i in 0..=pasos {
            let t = i as f32 / pasos as f32;
            let a = centro + (t * 2.0 - 1.0) * media;
            let brillo = ((t * std::f32::consts::PI).sin().powi(2) * 30.0) as u8;
            let d = vec2(a.cos(), a.sin());
            m.colored_vertex(c + d * (interior + 1.0), con_alfa(SUAVE, brillo / 2));
            m.colored_vertex(c + d * (rd - 2.0), con_alfa(SUAVE, brillo));
            if i > 0 {
                let k = (i as u32) * 2;
                m.add_triangle(k - 2, k - 1, k);
                m.add_triangle(k - 1, k, k + 1);
            }
        }
        p.add(m);
    }
    // Carátula.
    let rc = interior;
    match caratula {
        Some(t) => {
            let n = 96;
            let mut m = Mesh::with_texture(t);
            let mut v = |d: Vec2| {
                m.vertices.push(egui::epaint::Vertex {
                    pos: c + egui::emath::Rot2::from_angle(angulo) * d * rc,
                    uv: pos2(0.5 + d.x / 2.0, 0.5 + d.y / 2.0),
                    color: Color32::WHITE,
                });
            };
            v(Vec2::ZERO);
            for i in 0..n {
                let a = i as f32 / n as f32 * std::f32::consts::TAU;
                v(vec2(a.cos(), a.sin()));
            }
            for i in 0..n {
                m.add_triangle(0, 1 + i, 1 + (i + 1) % n);
            }
            p.add(m);
        }
        None => {
            disco_degradado(p, c, rc, GRIS, PANEL);
            let g = p.layout_no_wrap(egui_phosphor::regular::MUSIC_NOTES.into(), trazo(rc * 0.8), CLARO);
            let rot = egui::emath::Rot2::from_angle(angulo);
            let pos = c - rot * (g.size() / 2.0);
            p.add(Shape::Text(egui::epaint::TextShape::new(pos, g, CLARO).with_angle(angulo)));
        }
    }
    p.circle_stroke(c, rc, Stroke::new(2.0, Color32::from_black_alpha(190)));
    p.circle_filled(c, r * 0.035, FONDO);
    p.circle_stroke(c, r * 0.035, Stroke::new(1.0, con_alfa(SUAVE, 90)));
}

/// Texto en una línea que se corta con «…» si no cabe.
pub fn texto_corto(ui: &Ui, texto: &str, fuente: FontId, color: Color32, ancho: f32) -> std::sync::Arc<egui::Galley> {
    let mut t = egui::text::LayoutJob::single_section(texto.to_string(), egui::TextFormat::simple(fuente, color));
    t.wrap = egui::text::TextWrapping::truncate_at_width(ancho);
    ui.painter().layout_job(t)
}
