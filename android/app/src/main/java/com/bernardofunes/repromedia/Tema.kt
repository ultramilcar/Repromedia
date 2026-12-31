package com.bernardofunes.repromedia

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Paleta oficial de Repromedia: negro, blanco y grises. Diseño plano, con bordes finos y sin sombras. */
object Paleta {
    val Fondo = Color(0xFF0A0A0A)
    val Panel = Color(0xFF171717)
    val Relieve = Color(0xFF2E2E2E)
    val Gris = Color(0xFF555555)
    val Suave = Color(0xFFB5B5B5)
    val Claro = Color(0xFFF5F5F3)
}

val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_bold, FontWeight.Bold),
)
private val Iconos = FontFamily(Font(R.font.iconos))
private val IconosLlenos = FontFamily(Font(R.font.iconos_lleno))

/** Borde fino que distingue tarjetas y botones sobre el fondo negro. */
fun Modifier.borde(forma: androidx.compose.ui.graphics.Shape = CircleShape, color: Color = Paleta.Relieve): Modifier = border(1.dp, color, forma)

@Composable
fun Texto(
    texto: String,
    modifier: Modifier = Modifier,
    tam: TextUnit = 14.sp,
    color: Color = Paleta.Claro,
    peso: FontWeight = FontWeight.Normal,
    alinear: TextAlign = TextAlign.Start,
    lineas: Int = Int.MAX_VALUE,
    alto: TextUnit = TextUnit.Unspecified,
) {
    BasicText(
        texto,
        modifier,
        style = TextStyle(
            color = color, fontSize = tam, fontFamily = Poppins, fontWeight = peso, textAlign = alinear, lineHeight = alto,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        ),
        maxLines = lineas,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Dibuja un icono de la fuente de la aplicación. Su tamaño no cambia con la letra del teléfono. */
@Composable
fun Icono(glifo: String, tam: Dp = 24.dp, color: Color = Paleta.Claro, lleno: Boolean = false, modifier: Modifier = Modifier) {
    val sp = with(LocalDensity.current) { tam.toSp() }
    Box(modifier.size(tam).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        BasicText(
            glifo,
            style = TextStyle(
                color = color, fontSize = sp, lineHeight = sp, fontFamily = if (lleno) IconosLlenos else Iconos,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        )
    }
}

/** Toque con una respuesta discreta: se encoge y se atenúa apenas, sin ondas ni sombras. */
fun Modifier.toque(activo: Boolean = true, descripcion: String? = null, onLargo: (() -> Unit)? = null, onToque: () -> Unit): Modifier =
    composed {
        val fuente = remember { MutableInteractionSource() }
        val presionado by fuente.collectIsPressedAsState()
        val e by animateFloatAsState(if (presionado) 1f else 0f, tween(110), label = "toque")
        this
            .graphicsLayer {
                scaleX = 1f - e * 0.05f
                scaleY = 1f - e * 0.05f
                alpha = (if (activo) 1f else 0.38f) * (1f - e * 0.2f)
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (descripcion != null) contentDescription = descripcion
            }
            .then(
                if (onLargo == null) {
                    Modifier.clickable(fuente, null, activo) { onToque() }
                } else {
                    Modifier.combinedClickable(fuente, null, activo, onLongClick = onLargo, onClick = onToque)
                },
            )
    }

@Composable
fun BotonIcono(
    glifo: String,
    descripcion: String,
    modifier: Modifier = Modifier,
    tam: Dp = 24.dp,
    caja: Dp = 46.dp,
    fondo: Color = Color.Transparent,
    color: Color = Paleta.Claro,
    lleno: Boolean = false,
    activo: Boolean = true,
    onToque: () -> Unit,
) {
    Box(
        modifier.size(caja).toque(activo, descripcion, onToque = onToque).clip(CircleShape).background(fondo),
        contentAlignment = Alignment.Center,
    ) { Icono(glifo, tam, color, lleno) }
}

/** Botón con texto. `fuerte` usa el tono claro de la paleta. */
@Composable
fun Pildora(
    texto: String,
    modifier: Modifier = Modifier,
    glifo: String? = null,
    fuerte: Boolean = false,
    activo: Boolean = true,
    onToque: () -> Unit,
) {
    val tinta = if (fuerte) Paleta.Fondo else Paleta.Claro
    Row(
        modifier
            .heightIn(min = 46.dp)
            .toque(activo, onToque = onToque)
            .clip(RoundedCornerShape(23.dp))
            .background(if (fuerte) Paleta.Claro else Color.Transparent)
            .borde(RoundedCornerShape(23.dp), if (fuerte) Paleta.Claro else Paleta.Gris)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glifo != null) Icono(glifo, 19.dp, tinta)
        Texto(texto, color = tinta, peso = FontWeight.Medium, tam = 13.5.sp, lineas = 1)
    }
}

@Composable
fun Girando(tam: Dp = 26.dp, color: Color = Paleta.Suave) {
    val giro by rememberInfiniteTransition(label = "giro")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "giro")
    Canvas(Modifier.size(tam)) {
        val g = size.minDimension * 0.11f
        drawArc(color, giro, 260f, false, androidx.compose.ui.geometry.Offset(g / 2, g / 2), Size(size.width - g, size.height - g), style = Stroke(g, cap = StrokeCap.Round))
    }
}

/** Selector de dos o tres opciones con fondo que se desliza. */
@Composable
fun Selector(opciones: List<String>, elegida: Int, modifier: Modifier = Modifier, onElegir: (Int) -> Unit) {
    val pos by animateFloatAsState(elegida.toFloat(), tween(220), label = "selector")
    BoxWithConstraints(modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(21.dp)).borde(RoundedCornerShape(21.dp))) {
        val w = maxWidth / opciones.size
        Box(
            Modifier.offset(x = w * pos).width(w).fillMaxHeight().padding(4.dp).clip(RoundedCornerShape(17.dp)).background(Paleta.Claro),
        )
        Row(Modifier.fillMaxSize()) {
            opciones.forEachIndexed { i, t ->
                Box(Modifier.weight(1f).fillMaxHeight().toque { onElegir(i) }, contentAlignment = Alignment.Center) {
                    Texto(t, tam = 13.sp, peso = FontWeight.Medium, color = if (i == elegida) Paleta.Fondo else Paleta.Suave, lineas = 1)
                }
            }
        }
    }
}

/** Panel centrado sobre un velo oscuro. */
@Composable
fun Dialogo(onCerrar: () -> Unit, contenido: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onCerrar) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Paleta.Panel).borde(RoundedCornerShape(26.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = contenido,
        )
    }
}

@Composable
fun Confirmar(titulo: String, texto: String, accion: String, onCerrar: () -> Unit, onSi: () -> Unit) {
    Dialogo(onCerrar) {
        Texto(titulo, tam = 18.sp, peso = FontWeight.Bold)
        Texto(texto, color = Paleta.Suave, tam = 13.5.sp, alto = 20.sp)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pildora("Cancelar", Modifier.weight(1f)) { onCerrar() }
            Pildora(accion, Modifier.weight(1f), fuerte = true) {
                onCerrar()
                onSi()
            }
        }
    }
}
