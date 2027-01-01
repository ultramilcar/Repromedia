package com.bernardofunes.repromedia

import android.content.Intent
import android.graphics.Point
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** Usa la aplicación como lo haría una persona y toma capturas de cada pantalla. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class Recorrido {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val d = UiDevice.getInstance(ins)
    private val salida = File(ctx.getExternalFilesDir(null), "capturas").apply { mkdirs() }

    private fun foto(n: String) {
        SystemClock.sleep(700)
        d.takeScreenshot(File(salida, "$n.png"))
    }

    private fun ver(s: BySelector, ms: Long = 12_000): UiObject2 {
        val fin = SystemClock.uptimeMillis() + ms
        var o = d.wait(Until.findObject(s), 2_000)
        while (o == null && SystemClock.uptimeMillis() < fin) {
            ins.uiAutomation.clearCache() // el emulador a veces se queda con datos viejos de la pantalla
            o = d.wait(Until.findObject(s), 1_500)
        }
        if (o == null) {
            val n = "error-${Throwable().stackTrace.firstOrNull { it.methodName.getOrNull(1) == '_' }?.methodName}"
            foto(n)
            d.dumpWindowHierarchy(File(salida, "$n.xml"))
        }
        return o ?: throw AssertionError("No aparece $s")
    }

    /** Si la pantalla se redibuja justo antes del toque, se vuelve a buscar. */
    private fun tocar(s: BySelector) {
        repeat(4) {
            try {
                return ver(s).click()
            } catch (_: StaleObjectException) {
                SystemClock.sleep(250)
            }
        }
        ver(s).click()
    }

    private fun tocar(desc: String) = tocar(By.desc(desc))
    private fun tocarTexto(t: String) = tocar(By.text(t))

    /** Pausa el video; si los controles ya se ocultaron, los vuelve a mostrar. */
    private fun pausar() {
        repeat(5) {
            val b = d.wait(Until.findObject(By.desc("Pausar")), 2_500)
            if (b != null) {
                runCatching { b.click() }
                if (d.wait(Until.hasObject(By.desc("Reproducir")), 1_500)) return
            } else {
                d.click(d.displayWidth / 2, d.displayHeight / 5)
            }
        }
        ver(By.desc("Reproducir"))
    }

    private fun todos(s: BySelector): List<UiObject2> {
        ver(s)
        SystemClock.sleep(350)
        return d.findObjects(s)
    }

    private fun pin(p: String) {
        p.forEach { tocar(it.toString()) }
        tocar("Aceptar")
    }

    private fun permitir() {
        val t = SystemClock.uptimeMillis()
        ver(By.text(java.util.regex.Pattern.compile("Allow|Permitir", java.util.regex.Pattern.CASE_INSENSITIVE)).clickable(true), 45_000).click()
        android.util.Log.i("Prueba", "confirmación de Android tras ${SystemClock.uptimeMillis() - t} ms")
    }

    @Before
    fun empezar() {
        Configurator.getInstance().waitForIdleTimeout = 400
        File(ctx.filesDir, "boveda").deleteRecursively()
        d.setOrientationNatural()
        d.pressHome()
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Test
    fun a_galeriaYEditorDeImagen() {
        ver(By.text("Recientes"))
        SystemClock.sleep(1500)
        foto("01-videos")
        tocarTexto("Carpetas")
        foto("02-videos-carpetas")
        tocar("Imágenes")
        ver(By.textContains("imágenes"))
        SystemClock.sleep(900)
        foto("03-imagenes")
        d.swipe(d.displayWidth / 2, d.displayHeight * 7 / 10, d.displayWidth / 2, d.displayHeight * 3 / 10, 30)
        foto("04-imagenes-bajando")
        d.swipe(d.displayWidth / 2, d.displayHeight * 3 / 10, d.displayWidth / 2, d.displayHeight * 9 / 10, 30)

        // ── Visor y editor de imagen ──
        SystemClock.sleep(500)
        todos(By.descStartsWith("Imagen de ")).first { it.visibleBounds.top > d.displayHeight / 3 }.click()
        ver(By.desc("Editar"))
        SystemClock.sleep(800)
        foto("05-visor")
        tocar("Editar")
        ver(By.desc("Rotar a la derecha"))
        val l = ver(By.desc("Imagen que se edita")).visibleBounds
        SystemClock.sleep(500)
        d.swipe(l.left + l.width() / 4, l.top + l.height() / 4, l.left + l.width() * 3 / 5, l.top + l.height() * 3 / 5, 25)
        foto("06-editor-marco")
        tocar("Rotar a la derecha")
        SystemClock.sleep(600)
        tocar("Recortar")
        val r = ver(By.desc("Imagen que se edita")).visibleBounds
        d.swipe(r.left + 45, r.top + 45, r.left + r.width() / 5, r.top + r.height() / 6, 25)
        foto("07-editor-recorte")
        tocarTexto("Guardar copia")
        ver(By.text("Guardado como copia"))
        foto("08-guardado")
        d.pressBack()
        ver(By.text("Recientes"))
    }

    @Test
    fun b_reproductor() {
        SystemClock.sleep(800)
        todos(By.descStartsWith("Video de ")).first().click()
        SystemClock.sleep(1500)
        pausar()
        foto("09-reproductor")
        val c = Point(d.displayWidth * 4 / 5, d.displayHeight / 3)
        fun doble(x: Int) {
            d.click(x, c.y); SystemClock.sleep(70); d.click(x, c.y)
        }
        doble(c.x)
        SystemClock.sleep(120)
        d.takeScreenshot(File(salida, "10-doble-toque.png"))
        SystemClock.sleep(900)
        // El emulador cargado puede entregar los dos toques muy separados; entonces no es un doble toque y se repite.
        fun insistir(x: Int, tiempo: String) {
            repeat(5) {
                SystemClock.sleep(900)
                ins.uiAutomation.clearCache()
                if (d.wait(Until.hasObject(By.text(java.util.regex.Pattern.compile(tiempo))), 2_000)) return
                doble(x)
            }
        }
        val adelante = "0:(1[5-9]|[23]\\d) / .*"
        insistir(c.x, adelante)
        ver(By.text(java.util.regex.Pattern.compile(adelante))) // avanzó 15 segundos o más
        doble(d.displayWidth / 5)
        insistir(d.displayWidth / 5, "0:0\\d / .*")
        ver(By.text(java.util.regex.Pattern.compile("0:0\\d / .*"))) // y los retrocedió
        tocar("Volumen")
        tocar("Silenciar")
        ver(By.desc("Activar sonido"))
        foto("11-silencio")
        tocar("Pantalla completa")
        SystemClock.sleep(1800)
        foto("12-acostado")

        // Deslizar pasa al siguiente y al anterior, sin perder el giro ni el silencio.
        val v = Galeria.leer(ctx, true)
        fun deslizar(desde: Int, hasta: Int) {
            d.swipe(d.displayWidth * desde / 100, d.displayHeight * 3 / 10, d.displayWidth * hasta / 100, d.displayHeight * 3 / 10, 12)
            SystemClock.sleep(1500)
            pausar()
        }
        deslizar(75, 20)
        ver(By.text(v[1].nombre.substringBeforeLast('.')))
        tocar("Volumen")
        ver(By.desc("Activar sonido"))
        assertTrue("se perdió el giro", d.displayWidth > d.displayHeight)
        foto("28-siguiente-acostado")
        tocar("Salir de pantalla completa")
        SystemClock.sleep(1800)
        deslizar(75, 20)
        ver(By.text(v[2].nombre.substringBeforeLast('.')))
        foto("29-siguiente")
        deslizar(25, 80)
        ver(By.text(v[1].nombre.substringBeforeLast('.')))

        // Al volver del editor sigue en el mismo video.
        tocar("Editar: guardar un tramo")
        ver(By.descStartsWith("Inicio 0:"))
        d.pressBack()
        SystemClock.sleep(1200)
        pausar()
        ver(By.text(v[1].nombre.substringBeforeLast('.')))
        tocar("Atrás")
        ver(By.text("Recientes"))
    }

    @Test
    fun c_editorDeVideo() {
        todos(By.descStartsWith("Video de ")).first().click()
        SystemClock.sleep(1000)
        pausar()
        tocar("Editar: guardar un tramo")
        SystemClock.sleep(2500)
        foto("13-tramo")
        ver(By.descStartsWith("Inicio 0:")).click()
        ver(By.desc("Segundos"))
        foto("14-escribir-tiempo")
        ver(By.desc("Segundos")).text = "05"
        tocarTexto("Listo")
        SystemClock.sleep(600)
        tocarTexto("Guardar copia")
        ver(By.text("Guardado como copia"), 40_000)
        foto("15-tramo-guardado")
        d.pressBack()
        ver(By.text("Recientes"))
    }

    @Test
    fun d_boveda() {
        tocar("Bóveda")
        ver(By.text("Cree el PIN de su bóveda"))
        foto("16-crear-pin")
        pin("2580")
        ver(By.text("Repita el PIN"))
        pin("2580")
        ver(By.text("0 archivos protegidos"))
        foto("17-boveda-vacia")
        tocar("Agregar a la bóveda")
        ver(By.text("Se quitarán de la galería"))
        SystemClock.sleep(900)
        todos(By.descStartsWith("Imagen de ")).take(2).forEach { it.click() }
        foto("18-elegir")
        tocarTexto("Guardar 2 archivos")
        permitir()
        ver(By.text("2 archivos protegidos"), 30_000)
        SystemClock.sleep(900)
        foto("19-boveda")

        // Un video desde el reproductor, con la bóveda ya cerrada.
        tocar("Videos")
        SystemClock.sleep(900)
        todos(By.descStartsWith("Video de "))[1].click()
        SystemClock.sleep(1000)
        pausar()
        tocar("Más opciones")
        ver(By.desc("Mover a la bóveda"))
        foto("33-menu")
        tocar("Mover a la bóveda")
        ver(By.text("Escriba su PIN"))
        pin("1111")
        ver(By.textContains("PIN incorrecto"))
        foto("20-pin-incorrecto")
        pin("2580")
        permitir()
        ver(By.textContains("en la bóveda"), 40_000)
        SystemClock.sleep(600)
        tocar("Bóveda")
        ver(By.text("Escriba su PIN"))
        pin("2580")
        ver(By.text("3 archivos protegidos"))
        ver(By.desc("Video protegido")).click()
        SystemClock.sleep(2500)
        pausar()
        foto("21-video-boveda")
        assertTrue("el video cifrado no avanza", d.hasObject(By.text(java.util.regex.Pattern.compile("0:0[1-9] / .*"))))
        tocar("Atrás")
        SystemClock.sleep(500)
        todos(By.desc("Imagen protegida")).first().click()
        SystemClock.sleep(1200)
        foto("22-imagen-boveda")
        tocar("Sacar")
        ver(By.textContains("devuelto a la galería"), 20_000)
        ver(By.desc("Atrás")).click()
        ver(By.text("2 archivos protegidos"))

        // Al salir de la aplicación queda cerrada.
        d.pressHome()
        SystemClock.sleep(1200)
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ver(By.text("Escriba su PIN"))

        // Cambiar el PIN
        tocar("Ajustes")
        tocarTexto("Cambiar el PIN")
        ver(By.text("Escriba su PIN actual"))
        pin("2580")
        ver(By.text("Escriba el PIN nuevo"))
        pin("14703")
        ver(By.text("Repita el PIN nuevo"))
        pin("14703")
        ver(By.text("PIN cambiado"))
        foto("26-pin-cambiado")
        tocar("Atrás")
        ver(By.text("2 archivos protegidos")) // ya demostró que sabe el PIN
        tocar("Cerrar la bóveda")
        ver(By.text("Escriba su PIN"))
        pin("2580")
        ver(By.textContains("PIN incorrecto"))
        pin("14703")
        ver(By.text("2 archivos protegidos"))
    }

    @Test
    fun e_ajustesYPapelera() {
        tocar("Ajustes")
        ver(By.text("Buscar actualizaciones"))
        foto("23-ajustes")
        tocarTexto("Buscar actualizaciones")
        d.wait(Until.findObject(By.text("Cerrar")), 20_000)
        foto("24-actualizaciones")
        tocarTexto("Cerrar")
        tocar("Atrás")
        tocar("Imágenes")
        tocarTexto("Recientes")
        SystemClock.sleep(900)
        todos(By.descStartsWith("Imagen de ")).first().click()
        tocar("Más opciones")
        ver(By.desc("Eliminar"))
        foto("34-menu-imagen")
        tocar("Eliminar")
        permitir()
        ver(By.textContains("a la papelera"))
        SystemClock.sleep(600)
        if (d.hasObject(By.desc("Atrás"))) d.pressBack()
        tocar("Ajustes")
        tocarTexto("Papelera")
        ver(By.text("Papelera"))
        ver(By.descStartsWith("Imagen de "), 20_000)
        foto("25-papelera")
        assertTrue("la papelera no muestra lo eliminado", d.hasObject(By.descStartsWith("Imagen de ")))
    }

    @Test
    fun f_sustituirImagen() {
        tocar("Imágenes")
        SystemClock.sleep(900)
        val antes = Galeria.leer(ctx, false)
        todos(By.descStartsWith("Imagen de ")).first().click()
        tocar("Editar")
        tocar("Rotar a la izquierda")
        SystemClock.sleep(500)
        tocarTexto("Sustituir")
        permitir()
        ver(By.textContains("Original sustituido"), 20_000)
        foto("27-sustituido")
        val despues = Galeria.leer(ctx, false)
        assertEquals(antes.size, despues.size)
        // Mismo nombre, medidas giradas y el original en la papelera.
        val nuevo = despues.first { n -> antes.none { it.id == n.id } }
        val viejo = antes.first { v -> despues.none { it.id == v.id } }
        assertEquals(viejo.nombre, nuevo.nombre)
        assertEquals(viejo.ancho to viejo.alto, nuevo.alto to nuevo.ancho)
    }
}
