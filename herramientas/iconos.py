#!/usr/bin/env python3
"""Arma la fuente de iconos de Repromedia (Windows y Android) con Hugeicons Free, licencia MIT.

Uso: iconos.py <carpeta de @hugeicons/core-free-icons>   (necesita fonttools y skia-pathops)
"""
import re
import sys
from pathlib import Path

import pathops
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.cu2quPen import Cu2QuPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.svgLib.path import parse_path

RAIZ = Path(__file__).resolve().parent.parent
FUENTE = Path(sys.argv[1]) / "dist/esm"
GROSOR = 1.6  # de 24
E = 1024
F = 100  # se calcula en grande para no perder precisión en las curvas

# nombre: (icono de Hugeicons, nombre en Android o None, nombre en Windows o None). «~» lo refleja.
I = [
    ("Clapperboard", "Video", "FILM_SLATE"), ("Image03", "Imagen", "IMAGE"), ("SafeBox", "Boveda", None),
    ("SquareLock02", "Candado", None), ("Settings01", "Ajustes", None), ("ArrowLeft01", "Atras", "CARET_LEFT"),
    ("ArrowRight01", "Derecha", "CARET_RIGHT"), ("Cancel01", "Cerrar", "X"), ("Tick02", "Listo", "CHECK"),
    ("Add01", "Mas", None), ("MinusSign", "Menos", None), ("MoreHorizontal", "Puntos", "DOTS_THREE"),
    ("Play", "Reproducir", "PLAY"), ("Pause", "Pausa", "PAUSE"), ("Stop", None, "STOP"),
    ("Previous", None, "SKIP_BACK"), ("Next", None, "SKIP_FORWARD"), ("Refresh", "Repetir GirarDer", "ARROW_CLOCKWISE"),
    ("~Refresh", "Restaurar GirarIzq", "ARROW_COUNTER_CLOCKWISE"), ("GoBackward15Sec", "Retroceder", None),
    ("GoForward15Sec", "Adelantar", None), ("Repeat", None, "REPEAT"), ("VolumeHigh", "Volumen", "SPEAKER_HIGH"),
    ("VolumeLow", "VolumenBajo", "SPEAKER_LOW"), ("VolumeMute01", None, "SPEAKER_NONE"),
    ("VolumeMute02", "Silencio", "SPEAKER_X"), ("ScreenRotation", "Rotar", None), ("PencilEdit02", "Editar", "PENCIL_SIMPLE"),
    ("Scissor", "Tijeras", "SCISSORS"), ("Share08", "Compartir", None), ("Delete02", "Borrar", None),
    ("Folder01", "Carpeta", "FOLDER"), ("FolderOpen", None, "FOLDER_OPEN"), ("Rectangular", "Marco", "RECTANGLE"),
    ("Crop", "Recortar", "CROP"), ("ArrowTurnBackward", "Deshacer", "ARROW_U_UP_LEFT"), ("Copy01", "Copia", "COPY"),
    ("ArrowLeftRight", "Sustituir", "SWAP"), ("FingerPrint", "Huella", None), ("borrado", "Borrado", None),
    ("Reload", "Actualizar", "ARROWS_CLOCKWISE"), ("Download01", "Descargar", "DOWNLOAD_SIMPLE"),
    ("InformationCircle", "Info", "INFO"), ("AlertCircle", "Aviso", "WARNING_CIRCLE"),
    ("CheckmarkCircle02", "Hecho", "CHECK_CIRCLE"), ("LinkSquare02", "Sacar", "ARROW_SQUARE_OUT"), ("Key01", "Llave", None),
    ("ArrowExpand01", None, "CORNERS_OUT"), ("ArrowShrink02", None, "CORNERS_IN"), ("SearchAdd", None, "MAGNIFYING_GLASS_PLUS"),
    ("SearchMinus", None, "MAGNIFYING_GLASS_MINUS"), ("Playlist02", None, "PLAYLIST"), ("Location01", None, "MAP_PIN"),
    ("MusicNote03", None, "MUSIC_NOTES"), ("Subtitle", None, "SUBTITLES"),
    ("ArrowLeft02", "Volver", None), ("MoreVertical", "Menu", None), ("FullScreen", "Completa", None), ("PencilIcon", "Lapiz", None),
]
RELLENOS = {"Play", "Pause", "Stop", "Previous", "Next"}
PROPIOS = {"borrado": ["M8.2 5.5H18C19.93 5.5 21.5 7.07 21.5 9V15C21.5 16.93 19.93 18.5 18 18.5H8.2C7.1 18.5 6.1 18 5.4 17.2L2.9 13.9C2 12.8 2 11.2 2.9 10.1L5.4 6.8C6.1 6 7.1 5.5 8.2 5.5Z",
                       "M11 9.5L16 14.5M16 9.5L11 14.5"]}


def trazos(n):
    if n in PROPIOS:
        return [(d, False, True) for d in PROPIOS[n]]
    r = []
    for tipo, at in re.findall(r'\["(\w+)", \{(.*?)\}\]', (FUENTE / f"{n.removesuffix('Icon')}Icon.js").read_text()):
        a = dict(re.findall(r'(\w+): "([^"]*)"', at))
        if tipo == "path":
            d = a["d"]
        elif tipo == "circle":
            x, y, q = (float(a[k]) for k in ("cx", "cy", "r"))
            d = f"M{x - q} {y}A{q} {q} 0 1 1 {x + q} {y}A{q} {q} 0 1 1 {x - q} {y}Z"
        else:
            sys.exit(f"{n}: no se maneja <{tipo}>")
        r.append((d, a.get("fill", "none") != "none", "stroke" in a))
    return r


def contorno(n, lleno):
    espejo, n = n.startswith("~"), n.lstrip("~")
    b = pathops.OpBuilder(fix_winding=True, keep_starting_points=False)
    for d, relleno, linea in trazos(n):
        p = pathops.Path()
        parse_path(d, TransformPen(p.getPen(glyphSet=None), (F, 0, 0, F, 0, 0)))
        if relleno or lleno:
            b.add(p, pathops.PathOp.UNION)
        # Cada trazo por separado: unidos antes de engrosarlos, Skia a veces pierde un pedazo.
        for parte in re.findall(r"M[^M]+", d) if linea else []:
            q = pathops.Path()
            parse_path(parte, TransformPen(q.getPen(glyphSet=None), (F, 0, 0, F, 0, 0)))
            q.stroke(GROSOR * F, pathops.LineCap.ROUND_CAP, pathops.LineJoin.ROUND_JOIN, 4)
            q.convertConicsToQuads()
            q.simplify(fix_winding=True)
            b.add(q, pathops.PathOp.UNION)
    total = b.resolve()
    k = E / 24 / F
    g = TTGlyphPen(None)
    # 960 arriba y 64 abajo de la línea base: la caja de 24 × 24 queda centrada en el renglón.
    total.draw(TransformPen(Cu2QuPen(g, 1.0, reverse_direction=False), (-k if espejo else k, 0, 0, -k, E if espejo else 0, 960)))
    return g.glyph()


def fuente(lleno, salidas):
    nombres = [".notdef"] + [f"i{j}" for j in range(len(I))]
    f = FontBuilder(E, isTTF=True)
    f.setupGlyphOrder(nombres)
    f.setupCharacterMap({0xE000 + j: f"i{j}" for j in range(len(I))})
    g = {".notdef": TTGlyphPen(None).glyph()}
    g |= {f"i{j}": contorno(n, lleno and n in RELLENOS) for j, (n, _, _) in enumerate(I)}
    f.setupGlyf(g)
    f.setupHorizontalMetrics({n: (E, g[n].xMin if g[n].numberOfContours else 0) for n in nombres})
    f.setupHorizontalHeader(ascent=960, descent=-64)
    f.setupNameTable({"familyName": "Repromedia Iconos" + (" Lleno" if lleno else ""), "styleName": "Regular",
                      "licenseDescription": "Hugeicons Free, licencia MIT"})
    f.setupOS2(sTypoAscender=960, sTypoDescender=-64, usWinAscent=960, usWinDescent=64)
    f.setupPost()
    for s in salidas:
        f.save(RAIZ / s)


A = "android/app/src/main/"
fuente(False, ["recursos/iconos.ttf", A + "res/font/iconos.ttf"])
fuente(True, ["recursos/iconos-lleno.ttf", A + "res/font/iconos_lleno.ttf"])
AVISO = "Iconos de Hugeicons (licencia MIT). Lo genera herramientas/iconos.py."
(RAIZ / "src/iconos.rs").write_text(f"//! {AVISO}\n" + "".join(f'pub const {w}: &str = "\\u{{{0xE000 + j:X}}}";\n' for j, (_, _, w) in enumerate(I) if w))
(RAIZ / (A + "java/com/bernardofunes/repromedia/Ico.kt")).write_text(
    f"package com.bernardofunes.repromedia\n\n/** {AVISO} */\nobject Ico {{\n"
    + "".join(f'    const val {k} = "\\u{0xE000 + j:X}"\n' for j, (_, a, _) in enumerate(I) if a for k in a.split()) + "}\n")
