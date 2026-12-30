//! Dibujo de cada pantalla.
use crate::actualizar::VERSION;
use crate::app::*;
use crate::archivos::nombre;
use crate::corte::{escribir_tiempo, leer_tiempo};
use crate::formatos::Tipo;
use crate::imagen::{Marco, Paso, radio_marco};
use crate::sistema;
use crate::tema::*;
use eframe::egui::{
    self, Align, Align2, Color32, CursorIcon, Layout, PointerButton, Pos2, Rect, Response, Sense, Stroke, StrokeKind, Ui, UiBuilder,
    Vec2, pos2, vec2,
};
use egui_phosphor::regular as ico;
use std::time::{Duration, Instant};

const LEJOS: Rect = Rect { min: pos2(0.0, 0.0), max: pos2(1.0, 1.0) };

impl App {
    pub fn dibujar(&mut self, ui: &mut Ui, frame: &mut eframe::Frame) {
        let r = ui.max_rect();
        fondo(ui.painter(), r);
        let bloqueado = self.dialogo.is_some();
        ui.add_enabled_ui(!bloqueado, |ui| {
            // El color lo decide cada pieza; aquí solo se corta la interacción.
            if let (Some(e), Some(_)) = (self.error.clone(), self.tipo) {
                self.vista_error(ui, r, &e);
            } else {
                match self.tipo {
                    None => self.vista_inicio(ui, r),
                    Some(Tipo::Audio) => self.vista_audio(ui, r),
                    Some(Tipo::Video) => self.vista_video(ui, r, frame),
                    Some(Tipo::Imagen) => self.vista_imagen(ui, r),
                }
            }
        });
        if self.ctx.input(|i| !i.raw.hovered_files.is_empty()) {
            ui.painter().rect_filled(r, 0, Color32::from_black_alpha(150));
            ui.painter().rect_stroke(r.shrink(18.0), 22, Stroke::new(2.0, SUAVE), StrokeKind::Inside);
            ui.painter().text(r.center(), Align2::CENTER_CENTER, "Suelte para abrir", negrita(22.0), CLARO);
        }
        self.notas_flotantes(ui, r);
        self.dialogos();
    }

    // ───────────── Inicio y error ─────────────

    fn vista_inicio(&mut self, ui: &mut Ui, r: Rect) {
        let c = r.center();
        let alto = r.height();
        let l = (alto * 0.36).clamp(110.0, 230.0);
        let logo = Rect::from_center_size(pos2(c.x, c.y - alto * 0.12), Vec2::splat(l));
        ui.painter().image(self.logo.id(), logo, LEJOS, Color32::WHITE);
        ui.painter().text(
            pos2(c.x, logo.bottom() + 26.0),
            Align2::CENTER_CENTER,
            "Arrastre aquí un video, un audio o una imagen",
            normal(14.5),
            SUAVE,
        );
        let fila = Rect::from_center_size(pos2(c.x, logo.bottom() + 72.0), vec2(r.width(), 40.0));
        centrado(ui, "abrir", fila, |ui| {
            if pildora(ui, ico::FOLDER_OPEN, "Abrir archivo", true, true).clicked() {
                self.elegir_archivo();
            }
        });
        let pie = Rect::from_center_size(pos2(c.x, r.bottom() - 34.0), vec2(r.width(), 40.0));
        centrado(ui, "pie", pie, |ui| {
            if enlace(ui, ico::CHECK_CIRCLE, "Programa predeterminado").clicked() {
                self.abrir_predeterminado(false);
            }
            ui.add_space(14.0);
            if enlace(ui, ico::ARROWS_CLOCKWISE, "Buscar actualizaciones").clicked() {
                self.buscar_actualizacion();
            }
        });
    }

    fn vista_error(&mut self, ui: &mut Ui, r: Rect, e: &str) {
        let c = r.center();
        ui.painter().text(c - vec2(0.0, 74.0), Align2::CENTER_CENTER, ico::WARNING_CIRCLE, trazo(46.0), SUAVE);
        if let Some(a) = &self.actual {
            let g = texto_corto(ui, &nombre(a), negrita(16.0), CLARO, r.width() - 80.0);
            ui.painter().galley(c - vec2(g.size().x / 2.0, 36.0), g, CLARO);
        }
        let g = ui.painter().layout(e.to_string(), normal(13.5), SUAVE, (r.width() - 100.0).min(560.0));
        ui.painter().galley(c - vec2(g.size().x / 2.0, 6.0), g, SUAVE);
        centrado(ui, "error", Rect::from_center_size(c + vec2(0.0, 66.0), vec2(r.width(), 40.0)), |ui| {
            if self.lista.len() > 1 && pildora(ui, ico::CARET_LEFT, "Anterior", false, true).clicked() {
                self.mover(-1);
            }
            if pildora(ui, ico::FOLDER_OPEN, "Abrir archivo", true, true).clicked() {
                self.elegir_archivo();
            }
            if self.lista.len() > 1 && pildora(ui, ico::CARET_RIGHT, "Siguiente", false, true).clicked() {
                self.mover(1);
            }
        });
    }

    // ───────────── Audio ─────────────

    fn vista_audio(&mut self, ui: &mut Ui, r: Rect) {
        let con_disco = r.width() > 660.0;
        let m = 40.0;
        let radio = (r.height() * 0.45).min(r.width() * 0.215);
        let der = if con_disco { r.right() - radio * 2.0 - 78.0 } else { r.right() - m };
        let izq = Rect::from_min_max(pos2(r.left() + m, r.top()), pos2(der, r.bottom()));
        // El bloque de controles se centra en vertical y no crece sin límite.
        let alto = 312.0f32.min(r.height() - 24.0);
        let ancho = izq.width().min(560.0);
        let izq = Rect::from_center_size(izq.center(), vec2(ancho, alto));

        if con_disco {
            let c = pos2(r.right() - radio - 34.0, r.center().y);
            if !self.en_pausa() {
                let dt = self.ctx.input(|i| i.stable_dt).min(0.1);
                self.angulo = (self.angulo + dt * 0.55) % std::f32::consts::TAU;
                self.ctx.request_repaint_after(Duration::from_millis(33));
            }
            vinilo(ui.painter(), c, radio, self.angulo, self.caratula.as_ref().map(|t| t.id()));
        }

        // Encabezado: abrir, título y artista, menú.
        let y = izq.top() + 24.0;
        if boton_icono_en(ui, "abrir", pos2(izq.left() + 12.0, y), ico::FOLDER_OPEN, "Abrir archivo", false).clicked() {
            self.elegir_archivo();
        }
        let x0 = izq.left() + 44.0;
        let ancho_t = izq.right() - 44.0 - x0;
        let t = texto_corto(ui, &self.etiquetas.titulo, negrita(18.0), CLARO, ancho_t);
        let sin_artista = self.etiquetas.artista.is_empty();
        ui.painter().galley(pos2(x0, y - if sin_artista { 13.0 } else { 20.0 }), t, CLARO);
        if !sin_artista {
            let t = texto_corto(ui, &self.etiquetas.artista, normal(12.5), SUAVE, ancho_t);
            ui.painter().galley(pos2(x0, y + 7.0), t, SUAVE);
        }
        let b = boton_icono_en(ui, "menu", pos2(izq.right() - 12.0, y), ico::DOTS_THREE, "Más opciones", false);
        self.menu(&b);
        let y = y + 44.0;
        ui.painter().hline(izq.x_range(), y, Stroke::new(1.0, con_alfa(Color32::BLACK, 90)));
        ui.painter().hline(izq.x_range(), y + 1.0, Stroke::new(1.0, con_alfa(GRIS, 50)));

        if self.edicion.is_some() {
            self.linea_tiempo(ui, Rect::from_min_size(pos2(izq.left(), y + 26.0), vec2(izq.width(), 26.0)));
            let fila = Rect::from_min_size(pos2(izq.left(), y + 90.0), vec2(izq.width(), 40.0));
            self.campos_tramo(ui, fila);
            let fila = Rect::from_min_size(pos2(izq.left(), y + 158.0), vec2(izq.width(), 40.0));
            self.botones_tramo(ui, fila);
            return;
        }

        // Fila de iconos.
        let yi = y + 34.0;
        let xs = |i: f32| izq.left() + 14.0 + (izq.width() - 28.0) * i / 3.0;
        if boton_icono_en(ui, "editar", pos2(xs(0.0), yi), ico::SCISSORS, "Guardar un tramo (E)", false).clicked() {
            self.editar();
        }
        let rep = self.ajustes.repetir;
        if boton_icono_en(ui, "repetir", pos2(xs(1.0), yi), ico::REPEAT, "Repetir", rep).clicked() {
            self.alternar_repetir();
        }
        let b = boton_icono_en(ui, "lista", pos2(xs(2.0), yi), ico::PLAYLIST, "Audios de la carpeta", false);
        self.popup_lista(&b);
        let icono_vol = self.icono_volumen();
        let b = boton_icono_en(ui, "volumen", pos2(xs(3.0), yi), icono_vol, "Volumen", false);
        self.popup_volumen(&b);

        self.linea_tiempo(ui, Rect::from_min_size(pos2(izq.left(), y + 62.0), vec2(izq.width(), 26.0)));

        // Botones grandes en relieve.
        let rb = 34.0;
        let yb = (y + 106.0 + rb + 22.0).min(izq.bottom() - rb + 6.0);
        let xb = |i: f32| izq.left() + rb + 4.0 + (izq.width() - 2.0 * rb - 8.0) * i / 2.0;
        let varios = self.lista.len() > 1;
        if boton_redondo(ui, "ant", pos2(xb(0.0), yb), rb, ico::SKIP_BACK, "Anterior", varios).clicked() {
            // Como en cualquier reproductor: primero vuelve al inicio de la canción.
            if self.tiempo().0 > 4.0 { self.buscar_a(0.0, true) } else { self.mover(-1) }
        }
        let i = if self.en_pausa() { ico::PLAY } else { ico::PAUSE };
        if boton_redondo(ui, "play", pos2(xb(1.0), yb), rb, i, "Reproducir o pausar (espacio)", true).clicked() {
            self.alternar_pausa();
        }
        if boton_redondo(ui, "sig", pos2(xb(2.0), yb), rb, ico::SKIP_FORWARD, "Siguiente", varios).clicked() {
            self.mover(1);
        }
    }

    // ───────────── Video ─────────────

    fn vista_video(&mut self, ui: &mut Ui, r: Rect, frame: &mut eframe::Frame) {
        let ppp = self.ctx.pixels_per_point();
        let (w, h) = ((r.width() * ppp).round() as i32, (r.height() * ppp).round() as i32);
        let gl = self.gl.clone();
        if let Some(m) = &mut self.mpv {
            if m.pintar(&gl, w, h) {
                if let Some((t, _, tam)) = m.textura {
                    self.video = Some((frame.register_native_glow_texture(t), tam));
                }
            }
            if let (Some((id, _)), true) = (self.video, m.estado.ancho > 0) {
                ui.painter().rect_filled(r, 0, FONDO);
                ui.painter().image(id, r, LEJOS, Color32::WHITE);
            }
        }
        // Clic: pausa. Doble clic: pantalla completa.
        let zona = ui.interact(r, ui.scope_id().with("video"), Sense::click());
        if zona.clicked() && self.edicion.is_none() {
            self.alternar_pausa();
        }
        if zona.double_clicked() {
            self.fijar_pantalla_completa(!self.pantalla_completa);
        }

        let quieto = self.ultimo_movimiento.elapsed();
        let visible = quieto < Duration::from_millis(2600)
            || self.en_pausa()
            || self.edicion.is_some()
            || self.arrastre.is_some()
            || egui::Popup::is_any_open(&self.ctx);
        let a = self.ctx.animate_bool_with_time(ui.scope_id().with("barra"), visible, 0.22);
        if visible {
            self.ctx.request_repaint_after(Duration::from_millis(2650).saturating_sub(quieto).max(Duration::from_millis(30)));
        } else if zona.hovered() {
            self.ctx.set_cursor_icon(CursorIcon::None);
        }
        if a <= 0.01 {
            return;
        }
        let editando = self.edicion.is_some();
        let alto = if editando { 158.0 } else { 104.0 };
        let ancho = (r.width() - 40.0).min(840.0);
        let barra = Rect::from_center_size(pos2(r.center().x, r.bottom() - 22.0 - alto / 2.0 + (1.0 - a) * 16.0), vec2(ancho, alto));
        ui.scope(|ui| {
            ui.multiply_opacity(a);
            if !visible {
                ui.disable();
            }
            ui.interact(barra, ui.scope_id().with("tapa"), Sense::click_and_drag()); // la barra no deja pasar clics al video
            panel_relieve(ui.painter(), barra, 24, false);
            let dentro = barra.shrink2(vec2(22.0, 0.0));
            self.linea_tiempo(ui, Rect::from_min_size(pos2(dentro.left(), barra.top() + 12.0), vec2(dentro.width(), 26.0)));
            if editando {
                let f = Rect::from_min_size(pos2(dentro.left(), barra.top() + 62.0), vec2(dentro.width(), 38.0));
                self.campos_tramo(ui, f);
                let f = Rect::from_min_size(pos2(dentro.left(), barra.top() + 108.0), vec2(dentro.width(), 38.0));
                self.botones_tramo(ui, f);
                return;
            }
            let y = barra.bottom() - 28.0;
            let estrecha = dentro.width() < 520.0;
            // Izquierda: volumen y lista.
            let fila = Rect::from_min_max(pos2(dentro.left() - 6.0, y - 19.0), pos2(dentro.center().x - 74.0, y + 19.0));
            hijo(ui, "izq", fila, Layout::left_to_right(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 2.0;
                if boton_icono(ui, self.icono_volumen(), "Silenciar (M)", false, true).clicked() {
                    self.alternar_silencio();
                }
                if !estrecha {
                    let v = if self.ajustes.silencio { 0.0 } else { self.ajustes.volumen as f32 / 100.0 };
                    if let Some(v) = deslizador(ui, 96.0, v) {
                        self.cambiar_volumen(v as f64 * 100.0);
                    }
                }
                let b = boton_icono(ui, ico::PLAYLIST, "Videos de la carpeta", false, true);
                self.popup_lista(&b);
            });
            // Centro: relieve como en el audio.
            let c = dentro.center().x;
            let varios = self.lista.len() > 1;
            if boton_redondo(ui, "ant", pos2(c - 50.0, y), 16.0, ico::SKIP_BACK, "Anterior", varios).clicked() {
                self.mover(-1);
            }
            let i = if self.en_pausa() { ico::PLAY } else { ico::PAUSE };
            if boton_redondo(ui, "play", pos2(c, y), 21.0, i, "Reproducir o pausar (espacio)", true).clicked() {
                self.alternar_pausa();
            }
            if boton_redondo(ui, "sig", pos2(c + 50.0, y), 16.0, ico::SKIP_FORWARD, "Siguiente", varios).clicked() {
                self.mover(1);
            }
            // Derecha: edición, menú y pantalla completa.
            let fila = Rect::from_min_max(pos2(c + 74.0, y - 19.0), pos2(dentro.right() + 6.0, y + 19.0));
            hijo(ui, "der", fila, Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 2.0;
                let i = if self.pantalla_completa { ico::CORNERS_IN } else { ico::CORNERS_OUT };
                if boton_icono(ui, i, "Pantalla completa (F)", false, true).clicked() {
                    self.fijar_pantalla_completa(!self.pantalla_completa);
                }
                let b = boton_icono(ui, ico::DOTS_THREE, "Más opciones", false, true);
                self.menu(&b);
                if !estrecha {
                    let rep = self.ajustes.repetir;
                    if boton_icono(ui, ico::REPEAT, "Repetir", rep, true).clicked() {
                        self.alternar_repetir();
                    }
                }
                if boton_icono(ui, ico::SCISSORS, "Guardar un tramo (E)", false, true).clicked() {
                    self.editar();
                }
            });
        });
    }

    // ───────────── Línea de tiempo y tramo ─────────────

    fn linea_tiempo(&mut self, ui: &mut Ui, r: Rect) {
        let (t, d) = self.tiempo();
        let activo = d > 0.0;
        let caja = Rect::from_min_size(r.min, vec2(r.width(), 22.0));
        let y = caja.center().y;
        let x_de = |t: f64| caja.left() + caja.width() * if activo { (t / d).clamp(0.0, 1.0) as f32 } else { 0.0 };
        let t_de = |x: f32| ((x - caja.left()) / caja.width()).clamp(0.0, 1.0) as f64 * d;
        let resp = ui.interact(caja.expand2(vec2(6.0, 2.0)), ui.scope_id().with("linea"), if activo { Sense::click_and_drag() } else { Sense::hover() });
        let encima = resp.hovered() || resp.dragged();

        // Marcadores del tramo: se arrastran y muestran el punto exacto.
        let tramo = self.edicion.as_ref().map(|e| (e.ini, e.fin));
        let mut asas: Vec<(Response, bool)> = vec![];
        if let Some((a, b)) = tramo {
            for (k, x) in [("ini", a), ("fin", b)] {
                let lado = if k == "ini" { -7.0 } else { 7.0 };
                let z = Rect::from_center_size(pos2(x_de(x) + lado, y), vec2(18.0, 34.0));
                let q = ui.interact(z, ui.scope_id().with(("asa", k)), Sense::drag()).on_hover_cursor(CursorIcon::ResizeHorizontal);
                asas.push((q, k == "ini"));
            }
        }
        let mut en_asa = false;
        for (q, es_ini) in &asas {
            if let Some(p) = q.interact_pointer_pos().filter(|_| q.dragged() || q.drag_stopped()) {
                en_asa = true;
                let n = t_de(p.x + if *es_ini { 7.0 } else { -7.0 });
                if let Some(e) = &mut self.edicion {
                    e.probando = false;
                }
                if *es_ini { self.fijar_tramo(Some(n), None) } else { self.fijar_tramo(None, Some(n)) }
                let e = self.edicion.as_ref().map(|e| if *es_ini { e.ini } else { e.fin }).unwrap_or(n);
                self.buscar_a(e, q.drag_stopped());
            }
        }
        if !en_asa && activo {
            if let Some(p) = resp.interact_pointer_pos() {
                if resp.dragged() || resp.drag_stopped() || resp.clicked() {
                    self.buscar_a(t_de(p.x), !resp.dragged());
                }
            }
        }

        let p = ui.painter();
        p.line_segment([pos2(caja.left(), y), pos2(caja.right(), y)], Stroke::new(3.0, con_alfa(GRIS, 120)));
        let x = x_de(self.tiempo().0);
        if let Some((a, b)) = self.edicion.as_ref().map(|e| (e.ini, e.fin)) {
            let z = Rect::from_min_max(pos2(x_de(a), y - 9.0), pos2(x_de(b), y + 9.0));
            p.rect_filled(z, 3, con_alfa(SUAVE, 70));
            p.line_segment([pos2(z.left(), y), pos2(z.right(), y)], Stroke::new(3.0, SUAVE));
            for (x, l) in [(z.left(), -1.0), (z.right(), 1.0)] {
                let asa = Rect::from_center_size(pos2(x + l * 5.0, y), vec2(10.0, 26.0));
                p.rect(asa, 4, CLARO, Stroke::NONE, StrokeKind::Inside);
                p.line_segment([asa.center() - vec2(0.0, 5.0), asa.center() + vec2(0.0, 5.0)], Stroke::new(1.5, GRIS));
            }
            p.line_segment([pos2(x, y - 13.0), pos2(x, y + 13.0)], Stroke::new(2.0, Color32::WHITE));
        } else {
            p.line_segment([pos2(caja.left(), y), pos2(x, y)], Stroke::new(3.0, CLARO));
            let rr = if encima { 7.5 } else { 6.0 };
            p.circle(pos2(x, y), rr, CLARO, Stroke::new(2.0, FONDO));
            if encima {
                if let Some(q) = resp.hover_pos().filter(|_| activo) {
                    let txt = escribir_tiempo(t_de(q.x), false);
                    let g = p.layout_no_wrap(txt, medio(11.5), CLARO);
                    let c = Rect::from_center_size(pos2(q.x, caja.top() - 12.0), g.size() + vec2(14.0, 6.0));
                    p.rect_filled(c, 8, con_alfa(RELIEVE, 240));
                    p.galley(c.center() - g.size() / 2.0, g, CLARO);
                }
            }
        }
        let yt = caja.bottom() + 8.0;
        p.text(pos2(caja.left(), yt), Align2::LEFT_CENTER, escribir_tiempo(self.arrastre.unwrap_or(t), false), medio(11.5), CLARO);
        p.text(pos2(caja.right(), yt), Align2::RIGHT_CENTER, escribir_tiempo(d, false), medio(11.5), SUAVE);
    }

    fn campos_tramo(&mut self, ui: &mut Ui, fila: Rect) {
        let ahora = self.tiempo().0;
        centrado(ui, "campos", fila, |ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            for es_ini in [true, false] {
                if !es_ini {
                    ui.add_space(14.0);
                }
                ui.label(egui::RichText::new(if es_ini { "Inicio" } else { "Fin" }).font(medio(13.0)).color(SUAVE));
                let Some(e) = &mut self.edicion else { return };
                let txt = if es_ini { &mut e.txt_ini } else { &mut e.txt_fin };
                let q = ui.add(
                    egui::TextEdit::singleline(txt)
                        .font(medio(14.0))
                        .desired_width(68.0)
                        .align(Align2::CENTER_CENTER)
                        .margin(egui::Margin::symmetric(8, 7)),
                );
                if q.lost_focus() {
                    match leer_tiempo(txt) {
                        Some(t) => {
                            if es_ini { self.fijar_tramo(Some(t), None) } else { self.fijar_tramo(None, Some(t)) }
                            let e = self.edicion.as_ref().map(|e| if es_ini { e.ini } else { e.fin }).unwrap_or(t);
                            self.buscar_a(e, true);
                        }
                        None => self.fijar_tramo(None, None), // texto inválido: vuelve el valor anterior
                    }
                }
                let pista = if es_ini { "Poner el inicio en el punto actual" } else { "Poner el fin en el punto actual" };
                if boton_icono(ui, ico::MAP_PIN, pista, false, true).clicked() {
                    if es_ini { self.fijar_tramo(Some(ahora), None) } else { self.fijar_tramo(None, Some(ahora)) }
                }
            }
            if let Some(e) = &self.edicion {
                if ui.available_width() > 0.0 && fila.width() > 520.0 {
                    ui.add_space(10.0);
                    ui.label(egui::RichText::new(format!("Dura {}", escribir_tiempo(e.fin - e.ini, true))).font(normal(12.5)).color(SUAVE));
                }
            }
        });
    }

    fn botones_tramo(&mut self, ui: &mut Ui, fila: Rect) {
        let probando = self.edicion.as_ref().is_some_and(|e| e.probando);
        let libre = !self.ocupado;
        let estrecha = fila.width() < 500.0;
        let puede = self.actual.as_ref().is_some_and(|a| crate::corte::puede_sustituir(a));
        centrado(ui, "botones", fila, |ui| {
            let (i, t) = if probando { (ico::STOP, "Detener") } else { (ico::PLAY, "Probar") };
            if pildora(ui, i, if estrecha { "" } else { t }, false, libre).clicked() {
                self.probar_tramo();
            }
            if pildora(ui, ico::COPY, "Guardar copia", true, libre).clicked() {
                self.guardar_tramo(false);
            }
            let b = pildora(ui, ico::SWAP, "Sustituir original", false, libre && puede);
            if puede {
                if b.on_hover_text("El original queda en la Papelera").clicked() {
                    self.guardar_tramo(true);
                }
            } else {
                b.on_hover_text("Este formato solo se puede leer. Guárdelo como copia.");
            }
            if self.ocupado {
                ui.add(egui::Spinner::new().size(18.0).color(SUAVE));
            } else if boton_icono(ui, ico::X, "Salir de la edición (Esc)", false, true).clicked() {
                self.salir_tramo();
            }
        });
    }

    // ───────────── Imágenes ─────────────

    fn vista_imagen(&mut self, ui: &mut Ui, r: Rect) {
        if self.imagen.is_none() {
            if self.cargando.is_some_and(|c| c.elapsed() > Duration::from_millis(250)) {
                ui.put(Rect::from_center_size(r.center(), Vec2::splat(34.0)), egui::Spinner::new().size(34.0).color(SUAVE));
            }
            if self.cargando.is_some() {
                self.ctx.request_repaint_after(Duration::from_millis(100));
            }
            return;
        }
        self.animar();
        let editando = self.imagen.as_ref().is_some_and(|v| v.edicion.is_some());
        let zona = ui.interact(r, ui.scope_id().with("imagen"), Sense::click_and_drag());
        let (util, tam) = {
            let v = self.imagen.as_ref().unwrap();
            let tam = match &v.edicion {
                Some(e) => e.tam(),
                None => vec2(v.datos.base.width() as f32, v.datos.base.height() as f32),
            };
            // Al editar se deja libre el espacio de la barra.
            let util = if editando { Rect::from_min_max(r.min + vec2(34.0, 26.0), r.max - vec2(34.0, 150.0)) } else { r };
            (util, tam)
        };
        let ppp = self.ctx.pixels_per_point();
        let ajuste = (util.width() / tam.x).min(util.height() / tam.y);
        let ajuste = if editando { ajuste } else { ajuste.min(1.0 / ppp) }; // sin ampliar las pequeñas
        let v = self.imagen.as_mut().unwrap();
        let mut esc = v.zoom.unwrap_or(ajuste);

        if !editando {
            // Rueda o gesto: acerca hacia el puntero.
            let (rueda, gesto) = ui.input(|i| (i.smooth_scroll_delta().y, i.zoom_delta()));
            let factor = if zona.hovered() { gesto * (rueda / 260.0).exp() } else { 1.0 };
            if (factor - 1.0).abs() > 1e-4 {
                let nuevo = (esc * factor).clamp(ajuste.min(1.0 / ppp) * 0.999, (24.0 / ppp).max(ajuste * 4.0));
                let p = zona.hover_pos().unwrap_or(util.center()) - util.center();
                v.centro = p - (p - v.centro) * (nuevo / esc);
                esc = nuevo;
                v.zoom = if nuevo <= ajuste { None } else { Some(nuevo) };
            }
            if zona.double_clicked() {
                if v.zoom.is_some() {
                    v.zoom = None;
                } else {
                    let nuevo = if ajuste >= 0.99 / ppp { ajuste * 2.0 } else { 1.0 / ppp };
                    let p = zona.interact_pointer_pos().unwrap_or(util.center()) - util.center();
                    v.centro = p - (p - v.centro) * (nuevo / esc);
                    v.zoom = Some(nuevo);
                }
                esc = v.zoom.unwrap_or(ajuste);
            }
            if zona.dragged() && v.zoom.is_some() {
                v.centro += zona.drag_delta();
            }
        }
        let visto = tam * esc;
        if v.zoom.is_none() {
            v.centro = Vec2::ZERO;
        } else {
            let lim = ((visto - util.size()) / 2.0).max(Vec2::ZERO);
            v.centro = v.centro.clamp(-lim, lim);
            if zona.hovered() && lim != Vec2::ZERO {
                self.ctx.set_cursor_icon(if zona.dragged() { CursorIcon::Grabbing } else { CursorIcon::Grab });
            }
        }
        let caja = Rect::from_center_size(util.center() + v.centro, visto);
        // Alineada al píxel para que se vea nítida al 100 %.
        let caja = Rect::from_min_size(pos2((caja.min.x * ppp).round() / ppp, (caja.min.y * ppp).round() / ppp), caja.size());
        ui.painter().image(v.textura.id(), caja, LEJOS, Color32::WHITE);

        if editando {
            self.lienzo_edicion(ui, &zona, caja, esc);
            self.barra_edicion_imagen(ui, r);
        } else {
            self.barra_imagen(ui, r, esc * ppp);
        }
    }

    fn animar(&mut self) {
        let Some(v) = &mut self.imagen else { return };
        if v.edicion.is_some() || v.datos.cuadros.is_empty() {
            return;
        }
        let dura = v.datos.cuadros[v.cuadro].1;
        if v.desde.elapsed() >= dura {
            v.cuadro = (v.cuadro + 1) % v.datos.cuadros.len();
            v.desde = Instant::now();
            v.textura.set(v.datos.cuadros[v.cuadro].0.clone(), egui::TextureOptions::LINEAR);
        }
        let falta = v.datos.cuadros[v.cuadro].1.saturating_sub(v.desde.elapsed());
        self.ctx.request_repaint_after(falta);
    }

    fn barra_imagen(&mut self, ui: &mut Ui, r: Rect, escala: f32) {
        let quieto = self.ultimo_movimiento.elapsed();
        let visible = quieto < Duration::from_millis(2600) || egui::Popup::is_any_open(&self.ctx);
        let a = self.ctx.animate_bool_with_time(ui.scope_id().with("barra"), visible, 0.22);
        if visible {
            self.ctx.request_repaint_after(Duration::from_millis(2650).saturating_sub(quieto).max(Duration::from_millis(30)));
        } else if self.pantalla_completa {
            self.ctx.set_cursor_icon(CursorIcon::None);
        }
        if a <= 0.01 {
            return;
        }
        ui.scope(|ui| {
            ui.multiply_opacity(a);
            if self.lista.len() > 1 {
                let y = r.center().y;
                if boton_redondo(ui, "ant", pos2(r.left() + 42.0, y), 22.0, ico::CARET_LEFT, "Anterior", true).clicked() {
                    self.mover(-1);
                }
                if boton_redondo(ui, "sig", pos2(r.right() - 42.0, y), 22.0, ico::CARET_RIGHT, "Siguiente", true).clicked() {
                    self.mover(1);
                }
            }
            let ancho = (r.width() - 40.0).min(440.0);
            let barra = Rect::from_center_size(pos2(r.center().x, r.bottom() - 48.0 + (1.0 - a) * 16.0), vec2(ancho, 54.0));
            ui.interact(barra, ui.scope_id().with("tapa"), Sense::click_and_drag());
            panel_relieve(ui.painter(), barra, 27, false);
            centrado(ui, "imagen", barra, |ui| {
                ui.spacing_mut().item_spacing.x = 5.0;
                let cuenta = format!("{} / {}", self.indice + 1, self.lista.len());
                ui.label(egui::RichText::new(cuenta).font(medio(12.5)).color(SUAVE));
                ui.add_space(6.0);
                if boton_icono(ui, ico::MAGNIFYING_GLASS_MINUS, "Alejar", false, true).clicked() {
                    self.acercar(1.0 / 1.35, escala);
                }
                let (z, q) = ui.allocate_exact_size(vec2(46.0, 30.0), Sense::click());
                let txt = format!("{:.0} %", escala * 100.0);
                ui.painter().text(z.center(), Align2::CENTER_CENTER, txt, medio(12.5), CLARO);
                if q.on_hover_text("Ajustar a la ventana (0)").on_hover_cursor(CursorIcon::PointingHand).clicked() {
                    if let Some(v) = &mut self.imagen {
                        v.zoom = None;
                    }
                }
                if boton_icono(ui, ico::MAGNIFYING_GLASS_PLUS, "Acercar", false, true).clicked() {
                    self.acercar(1.35, escala);
                }
                ui.add_space(6.0);
                if boton_icono(ui, ico::PENCIL_SIMPLE, "Editar (E)", false, true).clicked() {
                    self.editar();
                }
                let i = if self.pantalla_completa { ico::CORNERS_IN } else { ico::CORNERS_OUT };
                if boton_icono(ui, i, "Pantalla completa (F)", false, true).clicked() {
                    self.fijar_pantalla_completa(!self.pantalla_completa);
                }
                let b = boton_icono(ui, ico::DOTS_THREE, "Más opciones", false, true);
                self.menu(&b);
            });
        });
    }

    fn acercar(&mut self, k: f32, escala: f32) {
        let ppp = self.ctx.pixels_per_point();
        if let Some(v) = &mut self.imagen {
            let esc = escala / ppp;
            let n = (esc * k).clamp(0.02, 24.0);
            v.centro *= n / esc;
            v.zoom = Some(n);
        }
    }

    /// Dibuja marcos y recorte sobre la imagen y atiende el mouse.
    fn lienzo_edicion(&mut self, ui: &mut Ui, zona: &Response, caja: Rect, esc: f32) {
        let Some(e) = self.imagen.as_mut().and_then(|v| v.edicion.as_mut()) else { return };
        let tam = e.tam();
        let a_img = |p: Pos2| ((p - caja.min) / esc).to_pos2().clamp(Pos2::ZERO, tam.to_pos2());
        let a_pant = |p: Pos2| caja.min + p.to_vec2() * esc;
        let pintor = ui.painter().with_clip_rect(caja);
        let mut paso = None;

        let pintar = |m: &Marco| {
            let q = Rect::from_min_max(a_pant(pos2(m.r[0], m.r[1])), a_pant(pos2(m.r[2], m.r[3])));
            let radio = (radio_marco(m) * esc).min(255.0) as u8;
            pintor.rect_stroke(q, radio, Stroke::new(m.grosor * esc, m.color), StrokeKind::Middle);
        };
        for m in &e.marcos {
            pintar(m);
        }
        let origen = ui.input(|i| i.pointer.press_origin());
        match e.herramienta {
            Herramienta::Marco => {
                if zona.hovered() && zona.hover_pos().is_some_and(|p| caja.contains(p)) {
                    self.ctx.set_cursor_icon(CursorIcon::Crosshair);
                }
                if zona.drag_started_by(PointerButton::Primary) {
                    if let Some(p) = origen.filter(|p| caja.expand(14.0).contains(*p)) {
                        e.trazando = Some([a_img(p), a_img(p)]);
                    }
                }
                let g = e.grosor_px();
                if let (Some(t), Some(p)) = (&mut e.trazando, zona.interact_pointer_pos()) {
                    t[1] = a_img(p);
                }
                if let Some([a, b]) = e.trazando {
                    let q = Rect::from_two_pos(a, b);
                    let m = Marco { r: [q.min.x, q.min.y, q.max.x, q.max.y], color: e.color, grosor: g };
                    pintar(&m);
                    if zona.drag_stopped() {
                        e.trazando = None;
                        if q.width() * esc > 6.0 && q.height() * esc > 6.0 {
                            paso = Some(Paso::Marco(m));
                        }
                    }
                }
            }
            Herramienta::Recortar => {
                let q = Rect::from_min_max(a_pant(e.recorte.min), a_pant(e.recorte.max));
                // Lo que queda fuera se oscurece.
                let osc = Color32::from_black_alpha(165);
                for z in [
                    Rect::from_min_max(caja.min, pos2(caja.right(), q.top())),
                    Rect::from_min_max(pos2(caja.left(), q.bottom()), caja.max),
                    Rect::from_min_max(pos2(caja.left(), q.top()), pos2(q.left(), q.bottom())),
                    Rect::from_min_max(pos2(q.right(), q.top()), pos2(caja.right(), q.bottom())),
                ] {
                    pintor.rect_filled(z, 0, osc);
                }
                let p = ui.painter();
                p.rect_stroke(q, 0, Stroke::new(1.5, CLARO), StrokeKind::Middle);
                for i in 1..3 {
                    let f = i as f32 / 3.0;
                    let s = Stroke::new(1.0, con_alfa(CLARO, 60));
                    p.vline(q.left() + q.width() * f, q.y_range(), s);
                    p.hline(q.x_range(), q.top() + q.height() * f, s);
                }
                let mut asas = vec![];
                for sx in [-1i8, 0, 1] {
                    for sy in [-1i8, 0, 1] {
                        if (sx, sy) != (0, 0) {
                            let c = q.center() + vec2(sx as f32 * q.width() / 2.0, sy as f32 * q.height() / 2.0);
                            p.circle(c, if sx * sy != 0 { 6.5 } else { 5.0 }, CLARO, Stroke::new(2.0, FONDO));
                            asas.push((c, (sx, sy)));
                        }
                    }
                }
                let sobre = |p: Pos2| {
                    asas.iter()
                        .filter(|(c, _)| c.distance(p) < 20.0)
                        .min_by(|a, b| a.0.distance(p).total_cmp(&b.0.distance(p)))
                        .map(|a| a.1)
                        .or(q.contains(p).then_some((0, 0)))
                };
                if let Some(s) = e.agarre.or_else(|| zona.hover_pos().and_then(sobre)) {
                    self.ctx.set_cursor_icon(match s {
                        (0, 0) => CursorIcon::Move,
                        (0, _) => CursorIcon::ResizeVertical,
                        (_, 0) => CursorIcon::ResizeHorizontal,
                        (a, b) if a == b => CursorIcon::ResizeNwSe,
                        _ => CursorIcon::ResizeNeSw,
                    });
                }
                if zona.drag_started_by(PointerButton::Primary) {
                    e.agarre = origen.and_then(sobre);
                }
                if let Some((sx, sy)) = e.agarre.filter(|_| zona.dragged()) {
                    let d = zona.drag_delta() / esc;
                    let min = (16.0 / esc).min(tam.min_elem());
                    if (sx, sy) == (0, 0) {
                        let d = d.clamp(-e.recorte.min.to_vec2(), tam - e.recorte.max.to_vec2());
                        e.recorte = e.recorte.translate(d);
                    } else if let Some(p) = zona.interact_pointer_pos().map(a_img) {
                        match sx {
                            -1 => e.recorte.min.x = p.x.min(e.recorte.max.x - min),
                            1 => e.recorte.max.x = p.x.max(e.recorte.min.x + min),
                            _ => {}
                        }
                        match sy {
                            -1 => e.recorte.min.y = p.y.min(e.recorte.max.y - min),
                            1 => e.recorte.max.y = p.y.max(e.recorte.min.y + min),
                            _ => {}
                        }
                    }
                }
                if zona.drag_stopped() {
                    e.agarre = None;
                }
            }
        }
        if let Some(p) = paso {
            self.dar_paso(p);
        }
    }

    fn barra_edicion_imagen(&mut self, ui: &mut Ui, r: Rect) {
        let impide = self.impide_sustituir();
        let Some(e) = self.imagen.as_ref().and_then(|v| v.edicion.as_ref()) else { return };
        let (h, color, grosor, hay, rec) = (e.herramienta, e.color, e.grosor, !e.pasos.is_empty(), e.recorte);
        let completo = rec.size() == e.tam();
        let barra = Rect::from_center_size(pos2(r.center().x, r.bottom() - 74.0), vec2((r.width() - 24.0).min(760.0), 108.0));
        ui.interact(barra, ui.scope_id().with("tapa"), Sense::click_and_drag());
        panel_relieve(ui.painter(), barra, 24, true);
        let estrecha = barra.width() < 640.0;
        let arriba = Rect::from_min_size(barra.min + vec2(0.0, 9.0), vec2(barra.width(), 40.0));
        let abajo = Rect::from_min_size(barra.min + vec2(0.0, 58.0), vec2(barra.width(), 40.0));
        centrado(ui, "herr", arriba, |ui| {
            ui.spacing_mut().item_spacing.x = 5.0;
            if boton_icono(ui, ico::RECTANGLE, "Marco para señalar", h == Herramienta::Marco, true).clicked() {
                self.usar(Herramienta::Marco);
            }
            if boton_icono(ui, ico::CROP, "Recortar", h == Herramienta::Recortar, true).clicked() {
                self.usar(Herramienta::Recortar);
            }
            if boton_icono(ui, ico::ARROW_COUNTER_CLOCKWISE, "Rotar a la izquierda", false, true).clicked() {
                self.dar_paso(Paso::GirarIzquierda);
            }
            if boton_icono(ui, ico::ARROW_CLOCKWISE, "Rotar a la derecha", false, true).clicked() {
                self.dar_paso(Paso::GirarDerecha);
            }
            if boton_icono(ui, ico::ARROW_U_UP_LEFT, "Deshacer (Ctrl+Z)", false, hay).clicked() {
                self.deshacer();
            }
            separador(ui);
            match h {
                Herramienta::Marco => {
                    for c in COLORES {
                        let (z, q) = ui.allocate_exact_size(Vec2::splat(26.0), Sense::click());
                        ui.painter().circle(z.center(), 9.0, c, Stroke::new(1.0, con_alfa(SUAVE, 120)));
                        if c == color {
                            ui.painter().circle_stroke(z.center(), 12.0, Stroke::new(2.0, CLARO));
                        }
                        if q.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                            self.con_edicion(|e| e.color = c);
                        }
                    }
                    separador(ui);
                    for (i, t) in ["Delgado", "Medio", "Grueso"].into_iter().enumerate() {
                        let (z, q) = ui.allocate_exact_size(vec2(30.0, 30.0), Sense::click());
                        if i == grosor {
                            ui.painter().rect_filled(z, 8, con_alfa(GRIS, 120));
                        }
                        let y = z.center().y;
                        let s = Stroke::new([1.5, 3.0, 5.5][i], CLARO);
                        ui.painter().line_segment([pos2(z.left() + 6.0, y), pos2(z.right() - 6.0, y)], s);
                        if q.on_hover_text(t).on_hover_cursor(CursorIcon::PointingHand).clicked() {
                            self.con_edicion(|e| e.grosor = i);
                        }
                    }
                }
                Herramienta::Recortar => {
                    let t = format!("{:.0} × {:.0} px", rec.width(), rec.height());
                    ui.label(egui::RichText::new(t).font(medio(13.0)).color(SUAVE));
                    if pildora(ui, ico::CHECK, "Aplicar recorte", false, !completo).clicked() {
                        self.aplicar_recorte();
                    }
                }
            }
        });
        let listo = !self.ocupado && (hay || (h == Herramienta::Recortar && !completo));
        centrado(ui, "guardar", abajo, |ui| {
            if pildora(ui, ico::COPY, "Guardar copia", true, listo).clicked() {
                self.guardar_imagen(false);
            }
            let b = pildora(ui, ico::SWAP, "Sustituir original", false, listo && impide.is_none());
            match impide {
                Some(m) => {
                    b.on_hover_text(m);
                }
                None => {
                    if b.on_hover_text("El original queda en la Papelera").clicked() {
                        self.guardar_imagen(true);
                    }
                }
            }
            if self.ocupado {
                ui.add(egui::Spinner::new().size(18.0).color(SUAVE));
            } else if pildora(ui, ico::X, if estrecha { "" } else { "Cancelar" }, false, true).clicked() {
                self.salir_imagen();
            }
        });
    }

    fn con_edicion(&mut self, f: impl FnOnce(&mut EdicionImagen)) {
        if let Some(e) = self.imagen.as_mut().and_then(|v| v.edicion.as_mut()) {
            f(e);
        }
    }

    fn usar(&mut self, h: Herramienta) {
        self.con_edicion(|e| {
            e.herramienta = h;
            e.recorte = Rect::from_min_size(Pos2::ZERO, e.tam());
        });
    }

    // ───────────── Menús ─────────────

    fn icono_volumen(&self) -> &'static str {
        match self.ajustes.volumen {
            _ if self.ajustes.silencio => ico::SPEAKER_X,
            v if v < 1.0 => ico::SPEAKER_NONE,
            v if v < 50.0 => ico::SPEAKER_LOW,
            _ => ico::SPEAKER_HIGH,
        }
    }

    fn popup_volumen(&mut self, b: &Response) {
        egui::Popup::menu(b).align(egui::RectAlign::TOP).close_behavior(egui::PopupCloseBehavior::CloseOnClickOutside).show(|ui| {
            ui.horizontal(|ui| {
                if boton_icono(ui, self.icono_volumen(), "Silenciar (M)", self.ajustes.silencio, true).clicked() {
                    self.alternar_silencio();
                }
                let v = if self.ajustes.silencio { 0.0 } else { self.ajustes.volumen as f32 / 100.0 };
                if let Some(v) = deslizador(ui, 150.0, v) {
                    self.cambiar_volumen(v as f64 * 100.0);
                }
                ui.add_sized(
                    vec2(30.0, 20.0),
                    egui::Label::new(egui::RichText::new(format!("{:.0}", if self.ajustes.silencio { 0.0 } else { self.ajustes.volumen })).font(medio(12.5))),
                );
            });
        });
    }

    fn popup_lista(&mut self, b: &Response) {
        let mut elegido = None;
        egui::Popup::menu(b).align(egui::RectAlign::TOP).width(330.0).show(|ui| {
            let alto = 26.0;
            egui::ScrollArea::vertical().max_height(230.0).show_rows(ui, alto, self.lista.len(), |ui, filas| {
                for i in filas {
                    let (z, q) = ui.allocate_exact_size(vec2(ui.available_width(), alto - 4.0), Sense::click());
                    let actual = i == self.indice;
                    if actual || q.hovered() {
                        ui.painter().rect_filled(z, 7, con_alfa(GRIS, if actual { 110 } else { 60 }));
                    }
                    let col = if actual { Color32::WHITE } else { CLARO };
                    let g = texto_corto(ui, &nombre(&self.lista[i]), normal(12.5), col, z.width() - 18.0);
                    let y = z.center().y - g.size().y / 2.0;
                    ui.painter().galley(pos2(z.left() + 9.0, y), g, col);
                    if q.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                        elegido = Some(self.lista[i].clone());
                    }
                }
            });
        });
        if let Some(r) = elegido {
            egui::Popup::close_all(&self.ctx);
            self.abrir_de_lista(&r);
        }
    }

    fn menu(&mut self, b: &Response) {
        egui::Popup::menu(b).align(egui::RectAlign::TOP_END).align_alternatives(&[egui::RectAlign::BOTTOM_END]).width(250.0).show(|ui| {
            if opcion(ui, ico::FOLDER_OPEN, "Abrir archivo…", false) {
                self.elegir_archivo();
            }
            if let Some(a) = self.actual.clone() {
                if opcion(ui, ico::FOLDER, "Mostrar en su carpeta", false) {
                    sistema::mostrar_en_carpeta(&a);
                }
            }
            if self.tipo == Some(Tipo::Video) {
                for (tipo, prop, titulo, icono) in
                    [("audio", "aid", "Audio", ico::SPEAKER_HIGH), ("sub", "sid", "Subtítulos", ico::SUBTITLES)]
                {
                    let ps: Vec<_> = self.pistas.iter().filter(|p| p.tipo == tipo).cloned().collect();
                    if ps.len() < if tipo == "sub" { 1 } else { 2 } {
                        continue;
                    }
                    linea_menu(ui);
                    ui.label(egui::RichText::new(titulo).font(medio(11.5)).color(SUAVE));
                    let mut nuevo = None;
                    if tipo == "sub" && opcion(ui, icono, "Sin subtítulos", ps.iter().all(|p| !p.activa)) {
                        nuevo = Some("no".to_string());
                    }
                    for p in &ps {
                        if opcion(ui, icono, &p.etiqueta, p.activa) {
                            nuevo = Some(p.id.clone());
                        }
                    }
                    if let (Some(n), Some(m)) = (nuevo, &self.mpv) {
                        m.fijar(prop, &n);
                        self.pistas.iter_mut().filter(|p| p.tipo == tipo).for_each(|p| p.activa = p.id == n);
                    }
                }
            }
            linea_menu(ui);
            if opcion(ui, ico::CHECK_CIRCLE, "Programa predeterminado…", false) {
                self.abrir_predeterminado(false);
            }
            if opcion(ui, ico::ARROWS_CLOCKWISE, "Buscar actualizaciones…", false) {
                self.buscar_actualizacion();
            }
            if opcion(ui, ico::INFO, "Acerca de Repromedia", false) {
                self.dialogo = Some(Dialogo::Acerca);
            }
        });
    }

    // ───────────── Avisos y diálogos ─────────────

    fn notas_flotantes(&mut self, ui: &mut Ui, r: Rect) {
        let ahora = Instant::now();
        self.notas.retain(|n| n.hasta > ahora);
        let mut y = r.top() + 20.0;
        let mut quitar = None;
        for (i, n) in self.notas.iter().enumerate() {
            let col = if n.error { Color32::from_rgb(0xF0, 0xB4, 0xA8) } else { CLARO };
            let g = ui.painter().layout(n.texto.clone(), medio(13.0), col, (r.width() - 190.0).clamp(160.0, 520.0));
            let extra = if n.ruta.is_some() { 118.0 } else { 0.0 };
            let caja = Rect::from_center_size(
                pos2(r.center().x, y + (g.size().y + 22.0) / 2.0),
                vec2(g.size().x + 62.0 + extra, g.size().y + 22.0),
            );
            y = caja.bottom() + 10.0;
            let toque = ui.interact(caja, ui.scope_id().with(("nota", i)), Sense::click());
            panel_relieve(ui.painter(), caja, 20, true);
            let icono = if n.error { ico::WARNING_CIRCLE } else { ico::CHECK_CIRCLE };
            ui.painter().text(pos2(caja.left() + 24.0, caja.center().y), Align2::CENTER_CENTER, icono, trazo(19.0), col);
            let pos = pos2(caja.left() + 44.0, caja.center().y - g.size().y / 2.0);
            ui.painter().galley(pos, g, col);
            if let Some(ruta) = &n.ruta {
                let z = Rect::from_center_size(pos2(caja.right() - 62.0, caja.center().y), vec2(100.0, 26.0));
                let q = ui.interact(z, ui.scope_id().with(("ver", i)), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
                let c = if q.hovered() { Color32::WHITE } else { SUAVE };
                ui.painter().text(z.center(), Align2::CENTER_CENTER, "Ver carpeta", medio(12.5), c);
                if q.clicked() {
                    sistema::mostrar_en_carpeta(ruta);
                    quitar = Some(i);
                }
            }
            if toque.clicked() {
                quitar = Some(i);
            }
            self.ctx.request_repaint_after(n.hasta - ahora);
        }
        if let Some(i) = quitar {
            self.notas.remove(i);
        }
    }

    fn dialogos(&mut self) {
        let Some(d) = self.dialogo.take() else { return };
        let ctx = self.ctx.clone();
        let ocupado = matches!(d, Dialogo::Actualizacion(EstadoActualizacion::Descargando(_)));
        let marco = egui::Frame::window(&ctx.global_style()).inner_margin(26).corner_radius(24);
        let mut cerrar = false;
        let mut otro: Option<Dialogo> = None;
        let mut descargar = None;
        let m = egui::Modal::new(egui::Id::unique("dialogo")).frame(marco).backdrop_color(Color32::from_black_alpha(150)).show(&ctx, |ui| {
            ui.set_width(440.0f32.min(ctx.content_rect().width() - 90.0));
            ui.spacing_mut().item_spacing.y = 10.0;
            match &d {
                Dialogo::Predeterminado { primera } => cerrar = self.dialogo_predeterminado(ui, *primera),
                Dialogo::Actualizacion(e) => {
                    titulo(ui, "Actualizaciones");
                    match e {
                        EstadoActualizacion::Buscando => {
                            ui.horizontal(|ui| {
                                ui.add(egui::Spinner::new().size(18.0).color(SUAVE));
                                parrafo(ui, "Buscando una versión nueva…");
                            });
                        }
                        EstadoActualizacion::AlDia => parrafo(ui, &format!("Tiene la última versión de Repromedia ({VERSION}).")),
                        EstadoActualizacion::Hay(n) => {
                            parrafo(ui, &format!("Hay una versión nueva: {}. Usted tiene la {VERSION}.", n.version));
                            if !n.notas.is_empty() {
                                egui::ScrollArea::vertical().max_height(120.0).show(ui, |ui| {
                                    ui.label(egui::RichText::new(&n.notas).font(normal(12.5)).color(SUAVE));
                                });
                            }
                        }
                        EstadoActualizacion::Descargando(a) => {
                            let f = a.load(std::sync::atomic::Ordering::Relaxed) as f32 / 1000.0;
                            parrafo(ui, "Descargando. Al terminar, Repromedia se cierra, se actualiza y se vuelve a abrir.");
                            let (z, _) = ui.allocate_exact_size(vec2(ui.available_width(), 8.0), Sense::hover());
                            ui.painter().rect_filled(z, 4, RELIEVE);
                            let hecho = Rect::from_min_size(z.min, vec2(z.width() * f.clamp(0.02, 1.0), z.height()));
                            ui.painter().rect_filled(hecho, 4, CLARO);
                        }
                        EstadoActualizacion::Error(t) => parrafo(ui, t),
                    }
                    if !ocupado {
                        ui.add_space(6.0);
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| match e {
                            EstadoActualizacion::Hay(n) => {
                                if pildora(ui, ico::DOWNLOAD_SIMPLE, "Actualizar", true, true).clicked() {
                                    descargar = Some(n.clone());
                                }
                                cerrar |= pildora(ui, "", "Después", false, true).clicked();
                            }
                            _ => cerrar |= pildora(ui, "", "Cerrar", true, true).clicked(),
                        });
                    }
                }
                Dialogo::Acerca => {
                    ui.vertical_centered(|ui| {
                        ui.add(egui::Image::new((self.logo.id(), Vec2::splat(112.0))));
                        ui.label(egui::RichText::new(format!("Versión {VERSION}")).font(medio(14.0)).color(CLARO));
                        ui.label(
                            egui::RichText::new("Bernardo Funes · San Salvador, El Salvador").font(normal(12.5)).color(SUAVE),
                        );
                        ui.label(
                            egui::RichText::new("Usa mpv y FFmpeg (licencia LGPL) para reproducir y cortar. Las licencias están en la carpeta del programa.")
                                .font(normal(11.5))
                                .color(SUAVE),
                        );
                        ui.add_space(6.0);
                        ui.horizontal(|ui| {
                            ui.add_space((ui.available_width() - 262.0).max(0.0) / 2.0);
                            if pildora(ui, ico::ARROWS_CLOCKWISE, "Actualizaciones", false, true).clicked() {
                                otro = Some(Dialogo::Actualizacion(EstadoActualizacion::Buscando));
                            }
                            cerrar |= pildora(ui, "", "Cerrar", true, true).clicked();
                        });
                    });
                }
            }
        });
        if let Some(n) = descargar {
            self.descargar_actualizacion(n);
        } else if otro.is_some() {
            self.buscar_actualizacion();
        } else if !(cerrar || (m.should_close() && !ocupado)) {
            // Sigue abierto, salvo que una acción haya puesto otro en su lugar.
            if self.dialogo.is_none() {
                self.dialogo = Some(d);
            }
        } else if matches!(d, Dialogo::Predeterminado { .. }) && !self.ajustes.predeterminado_visto {
            self.ajustes.predeterminado_visto = true;
            self.ajustes.guardar();
        }
    }

    fn dialogo_predeterminado(&mut self, ui: &mut Ui, primera: bool) -> bool {
        // Al volver de la Configuración de Windows se actualiza la cuenta.
        if self.ctx.input(|i| i.events.iter().any(|e| matches!(e, egui::Event::WindowFocused(true)))) {
            self.consultar_formatos();
        }
        titulo(ui, if primera { "¿Usar Repromedia como programa predeterminado?" } else { "Programa predeterminado" });
        parrafo(
            ui,
            "Repromedia puede abrir todos sus videos, audios e imágenes. Por seguridad, Windows pide que usted lo confirme: \
             en la ventana que se abrirá, elija cada formato y seleccione Repromedia.",
        );
        ui.add_space(2.0);
        for t in Tipo::TODOS {
            let del: Vec<_> = self.formatos.iter().filter(|f| f.0 == t).collect();
            let listos = del.iter().filter(|f| f.2).count();
            let icono = match t {
                Tipo::Video => ico::FILM_SLATE,
                Tipo::Audio => ico::MUSIC_NOTES,
                Tipo::Imagen => ico::IMAGE,
            };
            let q = ui.horizontal(|ui| {
                ui.label(egui::RichText::new(icono).font(trazo(19.0)).color(SUAVE));
                ui.label(egui::RichText::new(t.nombre()).font(medio(13.5)).color(CLARO));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let (txt, col) = if del.is_empty() {
                        ("…".to_string(), SUAVE)
                    } else {
                        (format!("{listos} de {} formatos", del.len()), if listos == del.len() { CLARO } else { SUAVE })
                    };
                    ui.label(egui::RichText::new(txt).font(normal(12.5)).color(col));
                });
            });
            let faltan: Vec<String> = del.iter().filter(|f| !f.2).map(|f| format!(".{}", f.1)).collect();
            if !faltan.is_empty() {
                q.response.on_hover_text(format!("Faltan: {}", faltan.join(" ")));
            }
        }
        ui.add_space(8.0);
        let mut cerrar = false;
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            if pildora(ui, ico::ARROW_SQUARE_OUT, "Elegir en Windows", true, true).clicked() {
                sistema::abrir_predeterminados();
            }
            cerrar = pildora(ui, "", if primera { "Ahora no" } else { "Cerrar" }, false, true).clicked();
        });
        cerrar
    }
}

// ───────────── Piezas sueltas ─────────────

fn hijo<R>(ui: &mut Ui, id: &str, r: Rect, l: Layout, f: impl FnOnce(&mut Ui) -> R) -> R {
    let mut h = ui.new_child(UiBuilder::new().id_salt(id).max_rect(r).layout(l));
    f(&mut h)
}

/// Fila centrada: usa el ancho medido en el cuadro anterior.
fn centrado(ui: &mut Ui, id: &str, r: Rect, f: impl FnOnce(&mut Ui)) {
    let clave = ui.scope_id().with(("ancho", id));
    let antes: Option<f32> = ui.ctx().data(|d| d.get_temp(clave));
    let w = antes.unwrap_or(0.0).min(r.width());
    let caja = Rect::from_min_size(pos2(r.center().x - w / 2.0, r.top()), vec2(r.width(), r.height()));
    let mut h = ui.new_child(UiBuilder::new().id_salt(id).max_rect(caja).layout(Layout::left_to_right(Align::Center)));
    if antes.is_none() {
        h.set_invisible();
    }
    f(&mut h);
    let nuevo = h.min_rect().width();
    if antes.is_none_or(|a| (a - nuevo).abs() > 0.5) {
        ui.ctx().data_mut(|d| d.insert_temp(clave, nuevo));
        ui.ctx().request_repaint();
    }
}

fn separador(ui: &mut Ui) {
    let (z, _) = ui.allocate_exact_size(vec2(13.0, 24.0), Sense::hover());
    ui.painter().vline(z.center().x, z.y_range(), Stroke::new(1.0, con_alfa(GRIS, 130)));
}

fn linea_menu(ui: &mut Ui) {
    let (z, _) = ui.allocate_exact_size(vec2(ui.available_width(), 7.0), Sense::hover());
    ui.painter().hline(z.x_range(), z.center().y, Stroke::new(1.0, con_alfa(GRIS, 90)));
}

fn opcion(ui: &mut Ui, icono: &str, texto: &str, marcada: bool) -> bool {
    let (z, q) = ui.allocate_exact_size(vec2(ui.available_width(), 30.0), Sense::click());
    if q.hovered() {
        ui.painter().rect_filled(z, 8, con_alfa(GRIS, 90));
    }
    let y = z.center().y;
    ui.painter().text(pos2(z.left() + 17.0, y), Align2::CENTER_CENTER, icono, trazo(17.0), SUAVE);
    let g = texto_corto(ui, texto, normal(13.0), CLARO, z.width() - if marcada { 60.0 } else { 40.0 });
    ui.painter().galley(pos2(z.left() + 34.0, y - g.size().y / 2.0), g, CLARO);
    if marcada {
        ui.painter().text(pos2(z.right() - 14.0, y), Align2::CENTER_CENTER, ico::CHECK, trazo(15.0), CLARO);
    }
    q.on_hover_cursor(CursorIcon::PointingHand).clicked()
}

fn enlace(ui: &mut Ui, icono: &str, texto: &str) -> Response {
    let g = ui.painter().layout_no_wrap(texto.into(), normal(12.5), SUAVE);
    let (z, q) = ui.allocate_exact_size(g.size() + vec2(24.0, 10.0), Sense::click());
    let c = if q.hovered() { Color32::WHITE } else { SUAVE };
    ui.painter().text(pos2(z.left() + 8.0, z.center().y), Align2::CENTER_CENTER, icono, trazo(16.0), c);
    ui.painter().text(pos2(z.left() + 22.0, z.center().y), Align2::LEFT_CENTER, texto, normal(12.5), c);
    q.on_hover_cursor(CursorIcon::PointingHand)
}

fn titulo(ui: &mut Ui, t: &str) {
    ui.add(egui::Label::new(egui::RichText::new(t).font(negrita(18.0)).color(CLARO)).wrap());
}

fn parrafo(ui: &mut Ui, t: &str) {
    ui.add(egui::Label::new(egui::RichText::new(t).font(normal(13.5)).color(SUAVE)).wrap());
}
