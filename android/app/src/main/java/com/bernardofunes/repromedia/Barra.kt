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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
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
                moveTo(-4f, t)
                lineTo(cx - w, t)
                cubicTo(cx - w * 0.55f, t, cx - w * 0.60f, 0f, cx, 0f)
                cubicTo(cx + w * 0.60f, 0f, cx + w * 0.55f, t, cx + w, t)
                lineTo(size.width + 4f, t)
                lineTo(size.width + 4f, size.height + 4f)
                lineTo(-4f, size.height + 4f)
                close()
            }
            drawPath(p, Paleta.Panel)
            drawPath(p, Paleta.Relieve, style = Stroke(1.dp.toPx()))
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
