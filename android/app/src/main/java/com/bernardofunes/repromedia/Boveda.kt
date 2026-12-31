package com.bernardofunes.repromedia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Size
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.StandardOpenOption
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Un archivo guardado en la bóveda. Estos datos también se guardan cifrados. */
data class Elemento(
    val id: String,
    val nombre: String,
    val mime: String,
    val esVideo: Boolean,
    val ancho: Int,
    val alto: Int,
    val duracion: Long,
    val tam: Long,
    val tomado: Long,
    val guardado: Long,
    val ruta: String,
)

/**
 * Carpeta segura. Cómo protege los archivos:
 *
 * - Cada archivo se cifra por bloques con AES-256-GCM (Tink, AesGcmHkdfStreaming), en el espacio privado de la aplicación.
 * - La llave maestra es aleatoria y nunca se guarda en claro: queda envuelta con una llave que sale del PIN y de otra
 *   llave que vive en el chip de seguridad del teléfono. Copiar los archivos a otro equipo no permite probar PIN.
 * - Con huella, la misma llave maestra queda envuelta con una llave que solo se usa tras reconocer la huella.
 * - Tras cinco intentos fallidos hay que esperar, y la espera se duplica con cada fallo.
 */
class Boveda(private val ctx: Context) {
    enum class Estado { SinCrear, Cerrada, Abierta }

    sealed interface Apertura {
        data object Bien : Apertura
        data class Mal(val quedan: Int) : Apertura
        data class Espera(val segundos: Long) : Apertura
        data object Fallo : Apertura
    }

    private val dir = File(ctx.filesDir, "boveda").apply { mkdirs() }
    private val archivoLlave = File(dir, "llave.json")
    private val archivoIndice = File(dir, "indice.dat")
    private val azar = SecureRandom()
    private val turno = Mutex()

    private var maestra: ByteArray? = null
    private val _estado = MutableStateFlow(if (archivoLlave.exists()) Estado.Cerrada else Estado.SinCrear)
    private val _elementos = MutableStateFlow<List<Elemento>>(emptyList())
    val estado: StateFlow<Estado> = _estado
    val elementos: StateFlow<List<Elemento>> = _elementos

    init {
        // Restos de una operación que se interrumpió: el original sigue en la galería.
        dir.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }
    }

    // ───────────── Llaves ─────────────

    private val almacen get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun llaveDelChip(crear: Boolean): SecretKey {
        (almacen.getKey(ALIAS_PIN, null) as? SecretKey)?.let { return it }
        if (!crear) throw IllegalStateException("Falta la llave del teléfono")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS_PIN, KeyProperties.PURPOSE_SIGN).build())
        }.generateKey()
    }

    private fun llaveDelPin(pin: String, sal: ByteArray, vueltas: Int, crear: Boolean): SecretKeySpec {
        val spec = PBEKeySpec(pin.toCharArray(), sal, vueltas, 256)
        val derivada = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val mac = Mac.getInstance("HmacSHA256").apply { init(llaveDelChip(crear)) }
        return SecretKeySpec(mac.doFinal(derivada), "AES")
    }

    /** Cuántas vueltas da este teléfono en un cuarto de segundo, para que abrir la bóveda no se sienta lento. */
    private fun medirVueltas(): Int {
        val prueba = 10_000
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val mejor = (1..3).minOf {
            val t = System.nanoTime()
            f.generateSecret(PBEKeySpec("0000".toCharArray(), ByteArray(16), prueba, 256))
            System.nanoTime() - t
        }
        return (prueba * 250_000_000L / mejor.coerceAtLeast(1)).coerceIn(VUELTAS_MIN, VUELTAS_MAX).toInt()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun deB64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)

    private fun leerLlave() = JSONObject(archivoLlave.readText())

    private fun escribir(f: File, datos: ByteArray) {
        dir.mkdirs()
        val t = File(f.path + ".tmp")
        FileOutputStream(t).use {
            it.write(datos)
            it.fd.sync()
        }
        if (!t.renameTo(f)) throw IOException("No se pudo guardar ${f.name}")
    }

    private fun envolver(pin: String, llave: ByteArray, previo: JSONObject = JSONObject()) {
        val sal = ByteArray(16).also(azar::nextBytes)
        val vueltas = medirVueltas()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llaveDelPin(pin, sal, vueltas, true)) }
        val envuelta = c.doFinal(llave)
        previo.put("v", 1).put("sal", b64(sal)).put("vueltas", vueltas).put("iv", b64(c.iv)).put("llave", b64(envuelta))
            .put("fallos", 0).put("hasta", 0L)
        escribir(archivoLlave, previo.toString().toByteArray())
    }

    suspend fun crear(pin: String) = withContext(Dispatchers.Default) {
        turno.withLock {
            check(!archivoLlave.exists())
            val m = ByteArray(32).also(azar::nextBytes)
            envolver(pin, m)
            maestra = m
            guardarIndice(emptyList())
            _estado.value = Estado.Abierta
        }
    }

    /** Segundos que faltan para poder probar otro PIN. */
    fun espera(): Long = runCatching {
        ((leerLlave().optLong("hasta") - System.currentTimeMillis()) / 1000).coerceIn(0, ESPERA_MAX)
    }.getOrDefault(0)

    private fun desenvolver(pin: String): Pair<Apertura, ByteArray?> {
        espera().let { if (it > 0) return Apertura.Espera(it) to null }
        val j = leerLlave()
        val fallos = j.optInt("fallos") + 1
        // El intento se anota antes de probarlo: cerrar la aplicación no lo borra.
        val pausa = if (fallos < LIBRES) 0 else (30L shl (fallos - LIBRES).coerceAtMost(7)).coerceAtMost(ESPERA_MAX)
        j.put("fallos", fallos).put("hasta", if (pausa > 0) System.currentTimeMillis() + pausa * 1000 else 0L)
        escribir(archivoLlave, j.toString().toByteArray())
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(
                Cipher.DECRYPT_MODE,
                llaveDelPin(pin, deB64(j.getString("sal")), j.getInt("vueltas"), false),
                GCMParameterSpec(128, deB64(j.getString("iv"))),
            )
            val m = c.doFinal(deB64(j.getString("llave")))
            j.put("fallos", 0).put("hasta", 0L)
            escribir(archivoLlave, j.toString().toByteArray())
            Apertura.Bien to m
        } catch (_: AEADBadTagException) {
            (if (pausa > 0) Apertura.Espera(pausa) else Apertura.Mal(LIBRES - fallos)) to null
        } catch (_: Exception) {
            Apertura.Fallo to null
        }
    }

    suspend fun abrir(pin: String): Apertura = withContext(Dispatchers.Default) {
        turno.withLock {
            val (r, m) = desenvolver(pin)
            if (m != null) abrirCon(m)
            r
        }
    }

    private fun abrirCon(m: ByteArray) {
        maestra = m
        _elementos.value = leerIndice()
        _estado.value = Estado.Abierta
    }

    fun cerrar() {
        if (maestra == null) return
        // La llave no se borra de golpe porque un guardado en curso puede estar usándola; se suelta la referencia.
        maestra = null
        _elementos.value = emptyList()
        _estado.value = Estado.Cerrada
    }

    suspend fun cambiarPin(actual: String, nuevo: String): Apertura = withContext(Dispatchers.Default) {
        turno.withLock {
            val (r, m) = desenvolver(actual)
            if (m != null) envolver(nuevo, m, leerLlave())
            r
        }
    }

    // ───────────── Huella ─────────────

    val conHuella: Boolean get() = runCatching { leerLlave().has("huella") }.getOrDefault(false)

    /** Cifrador que hay que autorizar con la huella para activarla. */
    fun cifradorParaActivarHuella(): Cipher {
        almacen.deleteEntry(ALIAS_HUELLA)
        val spec = KeyGenParameterSpec.Builder(ALIAS_HUELLA, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        val k = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
    }

    fun activarHuella(c: Cipher) {
        val m = maestra ?: return
        val datos = c.doFinal(m)
        val j = leerLlave().put("huella", JSONObject().put("iv", b64(c.iv)).put("llave", b64(datos)))
        escribir(archivoLlave, j.toString().toByteArray())
    }

    fun quitarHuella() {
        runCatching { almacen.deleteEntry(ALIAS_HUELLA) }
        escribir(archivoLlave, leerLlave().apply { remove("huella") }.toString().toByteArray())
    }

    /** `null` si la huella ya no sirve (por ejemplo, se registró una nueva en el teléfono). */
    fun cifradorParaAbrirConHuella(): Cipher? = try {
        val h = leerLlave().getJSONObject("huella")
        val k = almacen.getKey(ALIAS_HUELLA, null) as SecretKey
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, deB64(h.getString("iv")))) }
    } catch (_: KeyPermanentlyInvalidatedException) {
        quitarHuella()
        null
    } catch (_: Exception) {
        null
    }

    suspend fun abrirConHuella(c: Cipher): Boolean = withContext(Dispatchers.Default) {
        turno.withLock {
            runCatching {
                abrirCon(c.doFinal(deB64(leerLlave().getJSONObject("huella").getString("llave"))))
                escribir(archivoLlave, leerLlave().put("fallos", 0).put("hasta", 0L).toString().toByteArray())
            }.isSuccess
        }
    }

    /** Con la bóveda ya abierta (por huella), permite poner otro PIN si se olvidó el anterior. */
    suspend fun ponerPinNuevo(nuevo: String) = withContext(Dispatchers.Default) {
        turno.withLock { maestra?.let { envolver(nuevo, it, leerLlave()) } }
    }

    // ───────────── Cifrado ─────────────

    private fun cifra(m: ByteArray) = AesGcmHkdfStreaming(m, "HmacSha256", 32, BLOQUE, 0)
    private fun datos(id: String) = File(dir, "$id.dat")
    private fun mini(id: String) = File(dir, "$id.min")
    private fun llave() = maestra ?: throw IllegalStateException("La bóveda está cerrada")

    /** Permite terminar una tarea ya empezada aunque la bóveda se cierre entretanto. */
    fun sesion(): ByteArray = llave()

    private fun cifrar(m: ByteArray, id: String, f: File, escribirEn: (OutputStream) -> Unit) {
        FileOutputStream(f).use { salida ->
            val c = cifra(m).newEncryptingStream(salida, id.toByteArray())
            escribirEn(c)
            c.close() // cierra también el archivo, ya con su último bloque
        }
    }

    private fun descifrar(m: ByteArray, id: String, f: File): InputStream =
        cifra(m).newDecryptingStream(FileInputStream(f).buffered(BLOQUE), id.toByteArray())

    /** Canal descifrado en el que se puede saltar, para reproducir videos sin sacarlos de la bóveda. */
    fun canal(id: String): SeekableByteChannel =
        cifra(llave()).newSeekableDecryptingChannel(FileChannel.open(datos(id).toPath(), StandardOpenOption.READ), id.toByteArray())

    fun miniatura(id: String): Bitmap? = runCatching {
        descifrar(llave(), id + "m", mini(id)).use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    /** Imagen completa, en memoria y limitada a lo que la pantalla puede aprovechar. */
    suspend fun imagen(id: String, lado: Int = 4096): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val b = descifrar(llave(), id, datos(id)).use { it.readBytes() }
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(b))) { d, info, _ ->
                val mayor = maxOf(info.size.width, info.size.height)
                if (mayor > lado) d.setTargetSampleSize((mayor + lado - 1) / lado)
            }
        }.getOrNull()
    }

    private fun guardarIndice(l: List<Elemento>, m: ByteArray = llave()) {
        val a = JSONArray()
        l.forEach {
            a.put(
                JSONObject().put("id", it.id).put("nombre", it.nombre).put("mime", it.mime).put("video", it.esVideo)
                    .put("ancho", it.ancho).put("alto", it.alto).put("duracion", it.duracion).put("tam", it.tam)
                    .put("tomado", it.tomado).put("guardado", it.guardado).put("ruta", it.ruta),
            )
        }
        val b = ByteArrayOutputStream()
        val c = cifra(m).newEncryptingStream(b, INDICE)
        c.write(a.toString().toByteArray())
        c.close()
        escribir(archivoIndice, b.toByteArray())
        if (maestra != null) _elementos.value = l
    }

    private fun leerIndice(m: ByteArray = llave()): List<Elemento> {
        if (!archivoIndice.exists()) return emptyList()
        val t = cifra(m).newDecryptingStream(FileInputStream(archivoIndice), INDICE).use { it.readBytes().decodeToString() }
        val a = JSONArray(t)
        return (0 until a.length()).map { i ->
            val j = a.getJSONObject(i)
            Elemento(
                j.getString("id"), j.getString("nombre"), j.getString("mime"), j.getBoolean("video"), j.getInt("ancho"), j.getInt("alto"),
                j.getLong("duracion"), j.getLong("tam"), j.getLong("tomado"), j.getLong("guardado"), j.getString("ruta"),
            )
        }
    }

    // ───────────── Guardar y sacar ─────────────

    private fun copiar(de: InputStream, a: OutputStream?, huella: MessageDigest, avance: (Long) -> Unit): Long {
        val b = ByteArray(1 shl 18)
        var total = 0L
        while (true) {
            val n = de.read(b)
            if (n < 0) break
            huella.update(b, 0, n)
            a?.write(b, 0, n)
            total += n
            avance(total)
        }
        return total
    }

    /**
     * Cifra una copia, la vuelve a leer completa y la compara con el original.
     * No borra nada: de quitar el original de la galería se encarga quien llama, con permiso del usuario.
     */
    suspend fun guardar(m: Medio, k: ByteArray, avance: (Float) -> Unit): Elemento = withContext(Dispatchers.IO) {
        turno.withLock {
            if (dir.usableSpace < m.tam + (64 shl 20)) throw IOException("No hay espacio suficiente en el teléfono.")
            val id = UUID.randomUUID().toString()
            val tmp = File(dir, "$id.tmp")
            try {
                val total = (m.tam * 2).coerceAtLeast(1).toFloat()
                val h1 = MessageDigest.getInstance("SHA-256")
                var n = 0L
                cifrar(k, id, tmp) { salida -> abrirOriginal(m.uri).use { e -> n = copiar(e, salida, h1) { avance(it / total) } } }
                val h2 = MessageDigest.getInstance("SHA-256")
                descifrar(k, id, tmp).use { e -> copiar(e, null, h2) { avance((n + it) / total) } }
                if (n == 0L || !h1.digest().contentEquals(h2.digest())) throw IOException("La copia cifrada no coincide con el original.")
                runCatching {
                    val b = ctx.contentResolver.loadThumbnail(m.uri, Size(640, 640), null)
                    cifrar(k, id + "m", mini(id)) { b.compress(Bitmap.CompressFormat.JPEG, 86, it) }
                }
                if (!tmp.renameTo(datos(id))) throw IOException("No se pudo guardar en la bóveda.")
                val e = Elemento(id, m.nombre, m.mime, m.esVideo, m.ancho, m.alto, m.duracion, n, m.tomado, System.currentTimeMillis(), m.ruta)
                guardarIndice(listOf(e) + leerIndice(k), k)
                e
            } catch (x: Throwable) {
                tmp.delete()
                throw x
            }
        }
    }

    private fun abrirOriginal(uri: Uri): InputStream {
        // Con la ubicación incluida, si el usuario dio ese permiso; si no, la foto tal como Android la entrega.
        val r = ctx.contentResolver
        val completa = runCatching { r.openInputStream(MediaStore.setRequireOriginal(uri)) }.getOrNull()
        return completa ?: r.openInputStream(uri) ?: throw IOException("No se pudo leer el archivo.")
    }

    /** Descifra el archivo en `salida` y comprueba que esté completo. */
    suspend fun volcar(e: Elemento, k: ByteArray, salida: OutputStream) = withContext(Dispatchers.IO) {
        val n = descifrar(k, e.id, datos(e.id)).use { copiar(it, salida, MessageDigest.getInstance("SHA-256")) {} }
        if (n != e.tam) throw IOException("El archivo de la bóveda está incompleto.")
    }

    suspend fun quitar(ids: Collection<String>, k: ByteArray) = withContext(Dispatchers.IO) {
        turno.withLock {
            guardarIndice(leerIndice(k).filter { it.id !in ids }, k)
            ids.forEach {
                datos(it).delete()
                mini(it).delete()
            }
        }
    }

    /** Entrega a ExoPlayer el video descifrado por partes, sin escribirlo nunca en claro. */
    class Fuente(private val b: Boveda) : BaseDataSource(false) {
        private var canal: SeekableByteChannel? = null
        private var uri: Uri? = null
        private var quedan = 0L

        override fun open(spec: DataSpec): Long {
            transferInitializing(spec)
            uri = spec.uri
            val c = try {
                b.canal(spec.uri.lastPathSegment ?: throw IOException("Sin identificador"))
            } catch (e: IllegalStateException) {
                throw IOException(e)
            }
            canal = c
            c.position(spec.position)
            quedan = if (spec.length == C.LENGTH_UNSET.toLong()) c.size() - spec.position else spec.length
            transferStarted(spec)
            return quedan
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (quedan <= 0) return C.RESULT_END_OF_INPUT
            val b = ByteBuffer.wrap(buffer, offset, minOf(length.toLong(), quedan).toInt())
            val n = canal!!.read(b)
            if (n < 0) return C.RESULT_END_OF_INPUT
            quedan -= n
            bytesTransferred(n)
            return n
        }

        override fun getUri() = uri

        override fun close() {
            val c = canal ?: return
            canal = null
            c.close()
            transferEnded()
        }

        class Fabrica(private val b: Boveda) : DataSource.Factory {
            override fun createDataSource() = Fuente(b)
        }
    }

    companion object {
        private const val ALIAS_PIN = "repromedia_boveda_pin"
        private const val ALIAS_HUELLA = "repromedia_boveda_huella"
        private const val VUELTAS_MIN = 60_000L
        private const val VUELTAS_MAX = 600_000L
        private const val BLOQUE = 1 shl 18
        private const val LIBRES = 5
        private const val ESPERA_MAX = 3600L
        private val INDICE = "indice".toByteArray()

        fun uri(id: String): Uri = Uri.parse("boveda://archivo/$id")
    }
}
