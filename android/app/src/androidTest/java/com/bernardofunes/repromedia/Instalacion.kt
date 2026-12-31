package com.bernardofunes.repromedia

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/** El último paso del botón «Actualizar»: instala un APK sobre la propia aplicación. prueba.sh revisa que haya ocurrido. */
@RunWith(AndroidJUnit4::class)
class Instalacion {
    @Test
    fun seInstalaEncima() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val ctx = ins.targetContext
        val d = UiDevice.getInstance(ins)
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        d.wait(Until.hasObject(By.text("Recientes")), 15_000)
        val f = File(ctx.cacheDir, "nueva.apk")
        File(ctx.applicationInfo.sourceDir).copyTo(f, true)
        Actualizador.instalar(ctx, f)
        val b = d.wait(Until.findObject(By.text(Pattern.compile("Update|Actualizar", Pattern.CASE_INSENSITIVE)).clickable(true)), 30_000)
        assertNotNull("Android no pidió confirmar la instalación", b)
        b.click()
        SystemClock.sleep(20_000) // la instalación cierra este proceso antes
    }
}
