package com.bernardofunes.repromedia

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

private val ALTO = 73.dp
private val SALIENTE = 20.dp

/** Alto total de la barra sin contar la zona de los botones del teléfono. */
val ALTO_BARRA = ALTO + SALIENTE

/**
 * Barra inferior plana. El borde se levanta en una curva que abraza el icono activo y viaja con él.
 * Debajo queda libre la zona de los botones o gestos del teléfono.
 */
@Composable
fun BarraCurva(elegida: Seccion, modifier: Modifier = Modifier, onElegir: (Seccion) -> Unit) {
    val n = Seccion.entries.size
    val pos by animateFloatAsState(
        elegida.ordinal.toFloat(), spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), label = "barra",
    )
    val libre = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier.fillMaxWidth().height(ALTO_BARRA + libre)) {
        Canvas(Modifier.fillMaxSize()) {
            val t = SALIENTE.toPx()
            val paso = size.width / n
            val cx = paso * (pos + 0.5f)
            val w = 66.dp.toPx()
            val p = Path().apply {
                moveTo(0f, t)
                lineTo(cx - w, t)
                cubicTo(cx - w * 0.55f, t, cx - w * 0.60f, 0f, cx, 0f)
                cubicTo(cx + w * 0.60f, 0f, cx + w * 0.55f, t, cx + w, t)
                lineTo(size.width, t)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(p, Paleta.Relieve)
            drawCircle(Paleta.Claro, 23.dp.toPx(), Offset(cx, 30.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().height(ALTO_BARRA)) {
            Seccion.entries.forEach { s ->
                val cerca = (1f - abs(pos - s.ordinal)).coerceIn(0f, 1f)
                Column(
                    Modifier.weight(1f).fillMaxHeight().toque(descripcion = s.titulo) { onElegir(s) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(18.dp))
                    Icono(
                        s.glifo, 24.dp, lerp(Paleta.Suave, Paleta.Fondo, cerca),
                        modifier = Modifier.graphicsLayer { translationY = (1f - cerca) * 13.dp.toPx() },
                    )
                    Spacer(Modifier.height(18.dp))
                    Texto(
                        s.titulo, tam = 11.sp, alinear = TextAlign.Center, lineas = 1,
                        peso = if (s == elegida) FontWeight.Medium else FontWeight.Normal,
                        color = lerp(Paleta.Suave, Paleta.Claro, cerca),
                    )
                }
            }
        }
    }
}

// ───────────── Paisaje del encabezado ─────────────

private val LEJANAS = listOf(0f to .62f, .10f to .50f, .19f to .57f, .33f to .34f, .44f to .52f, .55f to .43f, .70f to .60f, .84f to .38f, .95f to .52f, 1.1f to .45f, 1.25f to .60f)
private val MEDIAS = listOf(0f to .74f, .13f to .60f, .26f to .76f, .41f to .56f, .57f to .78f, .72f to .62f, .88f to .80f, 1.02f to .64f, 1.25f to .80f)
private val CERCANAS = listOf(0f to .90f, .18f to .78f, .36f to .92f, .55f to .82f, .74f to .95f, .92f to .80f, 1.10f to .94f, 1.25f to .86f)
private val ESTRELLAS = listOf(.08f to .16f, .17f to .30f, .29f to .12f, .38f to .24f, .52f to .10f, .61f to .28f, .73f to .15f, .83f to .30f, .93f to .12f, .97f to .34f)

/**
 * Montañas de noche con los tonos de la paleta. El astro cruza el cielo al cambiar de sección;
 * en la Bóveda se vuelve el ojo de una cerradura.
 */
@Composable
fun Paisaje(seccion: Seccion, desplazado: () -> Float, modifier: Modifier = Modifier) {
    val pos by animateFloatAsState(seccion.ordinal.toFloat(), spring(stiffness = Spring.StiffnessVeryLow), label = "cielo")
    Canvas(modifier.graphicsLayer { translationY = -desplazado() * 0.45f }) {
        drawRect(Brush.verticalGradient(0f to Paleta.Relieve, .55f to Paleta.Panel, 1f to Paleta.Fondo))
        ESTRELLAS.forEachIndexed { i, (x, y) ->
            drawCircle(Paleta.Suave.copy(alpha = if (i % 3 == 0) .75f else .4f), (if (i % 3 == 0) 1.6f else 1.1f).dp.toPx(), Offset(x * size.width, y * size.height))
        }
        val c = Offset(size.width * (.24f + .27f * pos), size.height * (.36f - .10f * (1f - abs(pos - 1f)).coerceIn(0f, 1f)))
        val r = 25.dp.toPx()
        drawCircle(Paleta.Claro, r, c)
        val ojo = (pos - 1f).coerceIn(0f, 1f)
        if (ojo > 0f) {
            drawCircle(Paleta.Panel.copy(alpha = ojo), r * .30f, c - Offset(0f, r * .20f))
            drawRect(Paleta.Panel.copy(alpha = ojo), c + Offset(-r * .13f, -r * .05f), Size(r * .26f, r * .58f))
        }
        cordillera(LEJANAS, Paleta.Gris, pos * .035f)
        cordillera(MEDIAS, lerp(Paleta.Relieve, Paleta.Gris, .25f), pos * .06f)
        cordillera(CERCANAS, Paleta.Panel, pos * .09f)
        drawRect(Brush.verticalGradient(.62f to Paleta.Fondo.copy(alpha = 0f), 1f to Paleta.Fondo))
    }
}

private fun DrawScope.cordillera(puntos: List<Pair<Float, Float>>, color: androidx.compose.ui.graphics.Color, corrido: Float) {
    val p = Path()
    p.moveTo(-size.width * corrido, size.height)
    puntos.forEach { (x, y) -> p.lineTo((x - corrido) * size.width, y * size.height) }
    p.lineTo(size.width * 1.25f, size.height)
    p.close()
    drawPath(p, color)
}
