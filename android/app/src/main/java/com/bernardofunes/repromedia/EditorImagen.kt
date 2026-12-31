package com.bernardofunes.repromedia

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Herramienta { Marco, Recortar }

@Composable
fun EditorImagen(modelo: Modelo, m: Medio) {
    val act = LocalActividad.current
    val base by produceState<Result<Bitmap>?>(null, m.uri) {
        value = withContext(Dispatchers.IO) { runCatching { EdicionImagen.leer(act, m.uri, 2048) } }
    }
    var pasos by remember { mutableStateOf(listOf<Paso>()) }
    var herramienta by remember { mutableStateOf(Herramienta.Marco) }
    var color by remember { mutableStateOf(EdicionImagen.COLORES[0]) }
    var grosor by remember { mutableIntStateOf(1) }
    var recorte by remember { mutableStateOf(Caja.TODO) }
    var trazo by remember { mutableStateOf<Caja?>(null) }
    var salir by remember { mutableStateOf(false) }

    val giros = pasos.filter { it !is Paso.Marco }
    // Los marcos no cambian la imagen: solo se vuelve a calcular al girar o recortar.
    val vista = remember(base, giros) { base?.getOrNull()?.let { EdicionImagen.aplicar(it, giros).first } }
    val marcos = remember(pasos) { marcosDe(pasos) }
    val recortando = herramienta == Herramienta.Recortar && recorte != Caja.TODO
    val hayCambios = pasos.isNotEmpty() || recortando

    fun dar(p: Paso) {
        pasos = pasos + p
        recorte = Caja.TODO
        trazo = null
    }
    fun guardar(sustituir: Boolean) {
        val finales = if (recortando) pasos + Paso.Recortar(recorte) else pasos
        val (ext, mime) = EdicionImagen.salida(m)
        act.acciones.guardarEdicion(
            m, sustituir, "${m.nombre.substringBeforeLast('.')} (editada).$ext", mime, { modelo.atras() },
        ) { EdicionImagen.guardar(act, m, finales, it) }
    }
    BackHandler { if (hayCambios) salir = true else modelo.atras() }

    Column(Modifier.fillMaxSize().background(Paleta.Fondo).safeDrawingPadding()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BotonIcono(Ico.Cerrar, "Salir de la edición") { if (hayCambios) salir = true else modelo.atras() }
            Texto("Editar", Modifier.weight(1f).padding(start = 6.dp), tam = 17.sp, peso = FontWeight.Bold)
            BotonIcono(Ico.Deshacer, "Deshacer", activo = pasos.isNotEmpty()) {
                pasos = pasos.dropLast(1)
                recorte = Caja.TODO
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            when {
                base?.isFailure == true -> Texto("No se pudo abrir esta imagen para editarla.", color = Paleta.Suave)
                vista == null -> Girando(32.dp)
                else -> Lienzo(
                    vista, marcos, herramienta, color, grosor, recorte, trazo,
                    onTrazo = { trazo = it }, onRecorte = { recorte = it },
                    onMarco = {
                        trazo = null
                        dar(Paso.Marco(MarcoDibujado(it, color, grosor)))
                    },
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(28.dp)).background(Paleta.Panel).padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Util(Ico.Marco, "Marco", herramienta == Herramienta.Marco) {
                    herramienta = Herramienta.Marco
                    recorte = Caja.TODO
                }
                Util(Ico.Recortar, "Recortar", herramienta == Herramienta.Recortar) { herramienta = Herramienta.Recortar }
                Util(Ico.GirarIzq, "Izquierda", false, "Rotar a la izquierda") { dar(Paso.GirarIzquierda) }
                Util(Ico.GirarDer, "Derecha", false, "Rotar a la derecha") { dar(Paso.GirarDerecha) }
            }
            Row(
                Modifier.fillMaxWidth().height(44.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (herramienta == Herramienta.Marco) {
                    EdicionImagen.COLORES.forEachIndexed { i, c ->
                        Box(
                            Modifier.size(34.dp).toque(descripcion = listOf("Rojo", "Amarillo", "Azul", "Blanco", "Oscuro")[i]) { color = c }
                                .clip(CircleShape).border(2.dp, if (c == color) Paleta.Claro else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Box(Modifier.size(23.dp).clip(CircleShape).background(c).border(1.dp, Paleta.Gris, CircleShape)) }
                    }
                    Box(Modifier.width(1.dp).height(24.dp).background(Paleta.Relieve))
                    listOf("Delgado", "Medio", "Grueso").forEachIndexed { i, n ->
                        Box(
                            Modifier.size(38.dp).toque(descripcion = n) { grosor = i }.clip(RoundedCornerShape(12.dp))
                                .background(if (i == grosor) Paleta.Relieve else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) { Box(Modifier.width(20.dp).height(listOf(1.5.dp, 3.dp, 6.dp)[i]).clip(CircleShape).background(Paleta.Claro)) }
                    }
                } else {
                    Texto(if (recortando) "Ajuste las esquinas" else "Arrastre las esquinas", tam = 13.sp, color = Paleta.Suave)
                    Pildora("Aplicar", glifo = Ico.Listo, activo = recortando) { dar(Paso.Recortar(recorte)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pildora("Sustituir", Modifier.weight(1f), Ico.Sustituir, activo = hayCambios) { guardar(true) }
            Pildora("Guardar copia", Modifier.weight(1.25f), Ico.Copia, fuerte = true, activo = hayCambios) { guardar(false) }
        }
    }
    if (salir) {
        Confirmar("¿Salir sin guardar?", "Se perderán los cambios que hizo en esta imagen.", "Salir", { salir = false }) { modelo.atras() }
    }
}

/** Los marcos en su sitio final, sin tocar la imagen. */
private fun marcosDe(pasos: List<Paso>): List<MarcoDibujado> {
    var l = emptyList<MarcoDibujado>()
    pasos.forEach { p ->
        l = when (p) {
            is Paso.Marco -> l + p.m
            Paso.GirarDerecha -> l.map { it.copy(c = Caja(1 - it.c.y1, it.c.x0, 1 - it.c.y0, it.c.x1)) }
            Paso.GirarIzquierda -> l.map { it.copy(c = Caja(it.c.y0, 1 - it.c.x1, it.c.y1, 1 - it.c.x0)) }
            is Paso.Recortar -> l.map {
                Caja((it.c.x0 - p.c.x0) / p.c.ancho, (it.c.y0 - p.c.y0) / p.c.alto, (it.c.x1 - p.c.x0) / p.c.ancho, (it.c.y1 - p.c.y0) / p.c.alto)
                    .let { c -> it.copy(c = c) }
            }
        }
    }
    return l
}

@Composable
private fun Util(glifo: String, nombre: String, marcado: Boolean, descripcion: String = nombre, onToque: () -> Unit) {
    Column(
        Modifier.width(72.dp).toque(descripcion = descripcion, onToque = onToque), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (marcado) Paleta.Claro else Paleta.Relieve), contentAlignment = Alignment.Center) {
            Icono(glifo, 21.dp, if (marcado) Paleta.Fondo else Paleta.Claro)
        }
        Texto(nombre, tam = 11.sp, color = if (marcado) Paleta.Claro else Paleta.Suave, lineas = 1)
    }
}

@Composable
private fun Lienzo(
    b: Bitmap,
    marcos: List<MarcoDibujado>,
    herramienta: Herramienta,
    color: Color,
    grosor: Int,
    recorte: Caja,
    trazo: Caja?,
    onTrazo: (Caja?) -> Unit,
    onRecorte: (Caja) -> Unit,
    onMarco: (Caja) -> Unit,
) {
    val imagen = remember(b) { b.asImageBitmap() }
    val recorteVivo by rememberUpdatedState(recorte)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val d = LocalDensity.current
        val margen = 14.dp
        val (mw, mh) = with(d) { (maxWidth - margen * 2).toPx() to (maxHeight - margen * 2).toPx() }
        val e = minOf(mw / b.width, mh / b.height)
        val (w, h) = with(d) { (b.width * e).toDp() to (b.height * e).toDp() }
        Canvas(
            Modifier.size(w + margen * 2, h + margen * 2).semantics { contentDescription = "Imagen que se edita" }
                .pointerInput(herramienta, b) {
                    val mg = margen.toPx()
                    if (herramienta == Herramienta.Marco) trazarMarco(mg, onTrazo, onMarco) else moverRecorte(mg, { recorteVivo }, onRecorte)
                },
        ) {
            val mg = margen.toPx()
            val t = Size(size.width - mg * 2, size.height - mg * 2)
            drawImage(imagen, dstOffset = IntOffset(mg.roundToInt(), mg.roundToInt()), dstSize = IntSize(t.width.roundToInt(), t.height.roundToInt()))
            marcos.forEach { marco(it, mg, t) }
            trazo?.let { marco(MarcoDibujado(it, color, grosor), mg, t) }
            if (herramienta == Herramienta.Recortar) recorte(recorte, mg, t)
        }
    }
}

private fun DrawScope.marco(m: MarcoDibujado, mg: Float, t: Size) {
    val g = EdicionImagen.grosorPx(m.grosor, t.width, t.height)
    val s = Size(m.c.ancho * t.width, m.c.alto * t.height)
    val r = EdicionImagen.radio(g, s.width, s.height)
    drawRoundRect(m.color, Offset(mg + m.c.x0 * t.width, mg + m.c.y0 * t.height), s, CornerRadius(r), Stroke(g))
}

private fun DrawScope.recorte(c: Caja, mg: Float, t: Size) {
    val (x0, y0) = mg + c.x0 * t.width to mg + c.y0 * t.height
    val (x1, y1) = mg + c.x1 * t.width to mg + c.y1 * t.height
    val velo = Paleta.Fondo.copy(alpha = .68f)
    drawRect(velo, Offset(mg, mg), Size(t.width, y0 - mg))
    drawRect(velo, Offset(mg, y1), Size(t.width, mg + t.height - y1))
    drawRect(velo, Offset(mg, y0), Size(x0 - mg, y1 - y0))
    drawRect(velo, Offset(x1, y0), Size(mg + t.width - x1, y1 - y0))
    val fina = Paleta.Claro.copy(alpha = .3f)
    for (i in 1..2) {
        val x = x0 + (x1 - x0) * i / 3
        val y = y0 + (y1 - y0) * i / 3
        drawLine(fina, Offset(x, y0), Offset(x, y1), 1.dp.toPx())
        drawLine(fina, Offset(x0, y), Offset(x1, y), 1.dp.toPx())
    }
    drawRect(Paleta.Claro, Offset(x0, y0), Size(x1 - x0, y1 - y0), style = Stroke(1.5.dp.toPx()))
    val l = 20.dp.toPx()
    val g = 4.dp.toPx()
    for ((x, sx) in listOf(x0 to 1, x1 to -1)) for ((y, sy) in listOf(y0 to 1, y1 to -1)) {
        drawLine(Paleta.Claro, Offset(x - sx * g / 2, y), Offset(x + sx * l, y), g)
        drawLine(Paleta.Claro, Offset(x, y - sy * g / 2), Offset(x, y + sy * l), g)
    }
}

private suspend fun PointerInputScope.trazarMarco(mg: Float, onTrazo: (Caja?) -> Unit, onMarco: (Caja) -> Unit) {
    val (w, h) = size.width - mg * 2 to size.height - mg * 2
    fun p(o: Offset) = Offset(((o.x - mg) / w).coerceIn(0f, 1f), ((o.y - mg) / h).coerceIn(0f, 1f))
    awaitEachGesture {
        val abajo = awaitFirstDown()
        abajo.consume()
        val a = p(abajo.position)
        var c: Caja? = null
        val completo = drag(abajo.id) {
            it.consume()
            val z = p(it.position)
            c = Caja(minOf(a.x, z.x), minOf(a.y, z.y), maxOf(a.x, z.x), maxOf(a.y, z.y))
            onTrazo(c)
        }
        val f = c
        if (completo && f != null && f.ancho * w > 8.dp.toPx() && f.alto * h > 8.dp.toPx()) onMarco(f) else onTrazo(null)
    }
}

private suspend fun PointerInputScope.moverRecorte(mg: Float, actual: () -> Caja, onRecorte: (Caja) -> Unit) {
    val (w, h) = size.width - mg * 2 to size.height - mg * 2
    awaitEachGesture {
        val abajo = awaitFirstDown()
        abajo.consume()
        val c = actual()
        val (px, py) = (abajo.position.x - mg) / w to (abajo.position.y - mg) / h
        val (tx, ty) = 30.dp.toPx() / w to 30.dp.toPx() / h
        // Cada dedo agarra los bordes que tiene cerca; en el centro mueve todo el recorte.
        var izq = abs(px - c.x0) < tx && abs(px - c.x0) <= abs(px - c.x1)
        var der = !izq && abs(px - c.x1) < tx
        var arr = abs(py - c.y0) < ty && abs(py - c.y0) <= abs(py - c.y1)
        var aba = !arr && abs(py - c.y1) < ty
        if (py < c.y0 - ty || py > c.y1 + ty) { izq = false; der = false }
        if (px < c.x0 - tx || px > c.x1 + tx) { arr = false; aba = false }
        val todo = !izq && !der && !arr && !aba && px in c.x0..c.x1 && py in c.y0..c.y1
        val min = .06f
        drag(abajo.id) {
            val d = it.positionChange()
            it.consume()
            val (dx, dy) = d.x / w to d.y / h
            val r = actual()
            onRecorte(
                if (todo) {
                    val mx = dx.coerceIn(-r.x0, 1 - r.x1)
                    val my = dy.coerceIn(-r.y0, 1 - r.y1)
                    Caja(r.x0 + mx, r.y0 + my, r.x1 + mx, r.y1 + my)
                } else {
                    Caja(
                        if (izq) (r.x0 + dx).coerceIn(0f, r.x1 - min) else r.x0,
                        if (arr) (r.y0 + dy).coerceIn(0f, r.y1 - min) else r.y0,
                        if (der) (r.x1 + dx).coerceIn(r.x0 + min, 1f) else r.x1,
                        if (aba) (r.y1 + dy).coerceIn(r.y0 + min, 1f) else r.y1,
                    )
                },
            )
        }
    }
}
