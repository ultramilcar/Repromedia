package com.bernardofunes.repromedia

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.exifinterface.media.ExifInterface
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class BovedaPrueba {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun limpiar() {
        File(ctx.filesDir, "boveda").deleteRecursively()
    }

    private fun crearFoto(w: Int = 1200, h: Int = 800, girada: Boolean = false): Medio {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h step 4) for (x in 0 until w step 4) {
            for (j in 0 until 4) for (i in 0 until 4) b.setPixel(x + i, y + j, if (x < w / 2) Color.RED else Color.BLUE)
        }
        val f = File(ctx.cacheDir, "x.jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(f).apply {
            if (girada) setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            setAttribute(ExifInterface.TAG_MAKE, "Prueba")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2025:03:04 05:06:07")
            saveAttributes()
        }
        val uri = runBlocking {
            Acciones.guardarNuevo(ctx, "prueba ñ.jpg", "image/jpeg", false, "Pictures/Pruebas/", 1_700_000_000_000) { s -> f.inputStream().use { it.copyTo(s) } }
        }
        return Galeria.buscar(ctx, uri)!!
    }

    private fun bytes(uri: Uri) = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    @Test
    fun guardaCifraYDevuelveIgual() = runBlocking {
        val m = crearFoto()
        val original = bytes(m.uri)
        val b = Boveda(ctx)
        assertEquals(Boveda.Estado.SinCrear, b.estado.value)
        b.crear("2580")
        val e = b.guardar(m, b.sesion()) {}
        assertEquals(1, b.elementos.value.size)

        // En el disco no queda nada legible.
        File(ctx.filesDir, "boveda").listFiles()!!.forEach { f ->
            val t = String(f.readBytes(), Charsets.ISO_8859_1)
            assertFalse(f.name, t.contains("prueba") || t.contains("JFIF") || t.contains("Exif") || t.contains("2580"))
        }

        b.cerrar()
        assertTrue(b.elementos.value.isEmpty())
        assertNull(b.miniatura(e.id))

        // Otra instancia, como al volver a abrir la aplicación.
        val c = Boveda(ctx)
        assertEquals(Boveda.Estado.Cerrada, c.estado.value)
        assertEquals(Boveda.Apertura.Mal(4), c.abrir("0000"))
        assertEquals(Boveda.Apertura.Bien, c.abrir("2580"))
        assertEquals("prueba ñ.jpg", c.elementos.value.single().nombre)
        val salida = ByteArrayOutputStream()
        c.volcar(e, c.sesion(), salida)
        assertArrayEquals(original, salida.toByteArray())
        assertTrue(c.miniatura(e.id) != null)
        assertEquals(1200, c.imagen(e.id)!!.width)

        // Lectura desde la mitad, como hace el reproductor de video.
        val f = Boveda.Fuente(c)
        val desde = original.size / 2
        assertEquals((original.size - desde).toLong(), f.open(DataSpec(Boveda.uri(e.id), desde.toLong(), -1)))
        val parte = ByteArray(100)
        var n = 0
        while (n < 100) n += f.read(parte, n, 100 - n)
        f.close()
        assertArrayEquals(original.copyOfRange(desde, desde + 100), parte)

        c.quitar(listOf(e.id), c.sesion())
        assertTrue(c.elementos.value.isEmpty())
        ctx.contentResolver.delete(m.uri, null, null)
        Unit
    }

    @Test
    fun cambiaElPinYFrenaLosIntentos() = runBlocking {
        val b = Boveda(ctx)
        val t = System.nanoTime()
        b.crear("1234")
        val vueltas = org.json.JSONObject(File(ctx.filesDir, "boveda/llave.json").readText()).getInt("vueltas")
        android.util.Log.i("Prueba", "crear la bóveda: ${(System.nanoTime() - t) / 1_000_000} ms, $vueltas vueltas")
        assertEquals(Boveda.Apertura.Bien, b.cambiarPin("1234", "987654"))
        b.cerrar()
        val c = Boveda(ctx)
        for (quedan in 4 downTo 1) assertEquals(Boveda.Apertura.Mal(quedan), c.abrir("1234"))
        val r = c.abrir("1234")
        assertTrue("$r", r is Boveda.Apertura.Espera && r.segundos in 25..30)
        // Ni siquiera el correcto entra mientras dura la espera, aunque se reinicie la aplicación.
        assertTrue(Boveda(ctx).abrir("987654") is Boveda.Apertura.Espera)
    }

    @Test
    fun editaConservandoLosDatosDeLaFoto() = runBlocking {
        val m = crearFoto(girada = true) // se ve de 800 x 1200, rojo arriba
        assertEquals(800 to 1200, m.ancho to m.alto)
        val pasos = listOf(
            Paso.Marco(MarcoDibujado(Caja(.2f, .1f, .6f, .3f), EdicionImagen.COLORES[1], 2)),
            Paso.GirarDerecha, // 1200 x 800, rojo a la derecha
            Paso.Recortar(Caja(.5f, 0f, 1f, 1f)),
        )
        val salida = ByteArrayOutputStream()
        EdicionImagen.guardar(ctx, m, pasos, salida)
        val f = File(ctx.cacheDir, "y.jpg").apply { writeBytes(salida.toByteArray()) }
        val b = android.graphics.BitmapFactory.decodeFile(f.path)
        assertEquals(600 to 800, b.width to b.height)
        val p = b.getPixel(300, 700)
        assertTrue(Color.red(p) > 200 && Color.blue(p) < 60)
        val x = ExifInterface(f)
        assertEquals("Prueba", x.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("2025:03:04 05:06:07", x.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, x.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        // El marco amarillo siguió al contenido: borde superior en y = 0,2 tras girar.
        val a = b.getPixel(((1 - .2f - .5f) * 2 * 600).toInt(), (.2f * 800).toInt())
        assertTrue("${Integer.toHexString(a)}", Color.red(a) > 200 && Color.green(a) > 170)
        ctx.contentResolver.delete(m.uri, null, null)
        Unit
    }

    @Test
    fun cortaElVideoEnElPuntoExacto() = runBlocking {
        val v = Galeria.leer(ctx, true).filter { it.nombre.startsWith("prueba") }
        assertTrue("faltan los videos de prueba", v.size >= 3)
        v.forEach { m ->
            val f = Tramo.cortar(ctx, m, 3_000, 7_000) {}
            val r = MediaMetadataRetriever().apply { setDataSource(f.path) }
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertEquals("yes", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            r.release()
            android.util.Log.i("Prueba", "${m.nombre}: $d ms, ${f.length()} bytes")
            assertTrue("${m.nombre} dura $d", abs(d - 4_000) < 2_300)
            // prueba.sh compara el primer y el último cuadro con los del original.
            f.copyTo(File(File(ctx.getExternalFilesDir(null), "cortes").apply { mkdirs() }, m.nombre), true)
            f.delete()
        }
    }

    @Test
    fun soloAceptaActualizacionesDeAndroid() {
        val sha = "a".repeat(64)
        fun p(t: String, u: String = "https://github.com/ultramilcar/Repromedia/releases/download/$t/Repromedia.apk") =
            """{"tag_name":"$t","body":"n","assets":[{"name":"Repromedia.apk","size":5,"digest":"sha256:$sha","browser_download_url":"$u"}]}"""
        assertNull(Actualizador.interpretar("[${p("v9.0.0")},${p("android-v1.0.0")}]", "1.0.0"))
        assertEquals("1.10.0", Actualizador.interpretar("[${p("android-v1.9.0")},${p("android-v1.10.0")}]", "1.0.0")!!.version)
        assertNull(Actualizador.interpretar("[${p("android-v2.0.0", "https://ejemplo.com/x.apk")}]", "1.0.0"))
    }
}
