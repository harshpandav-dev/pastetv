package app.pastetv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/** The apps that the TV's own home screen shows. */
class TvApps(private val context: Context) {
    private val pm: PackageManager = context.packageManager
    private val pictures = ConcurrentHashMap<String, ByteArray>()

    fun list(): List<TvApp> {
        val hidden = packages(Intent.CATEGORY_HOME) + context.packageName
        return (packages(Intent.CATEGORY_LEANBACK_LAUNCHER) - hidden).mapNotNull { id ->
            try {
                TvApp(id, pm.getApplicationInfo(id, 0).loadLabel(pm).toString())
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }.sortedBy { it.name.lowercase() }
    }

    fun intent(app: String): Intent? = pm.getLeanbackLaunchIntentForPackage(app)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun picture(app: String): ByteArray? = pictures[app] ?: draw(app)?.also { pictures[app] = it }

    private fun packages(category: String): Set<String> =
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).mapTo(LinkedHashSet()) { it.activityInfo.packageName }

    private fun draw(app: String): ByteArray? {
        val main = pm.getLeanbackLaunchIntentForPackage(app)?.component ?: return null
        val picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val banner = pm.getActivityBanner(main) ?: pm.getApplicationBanner(app)
        if (banner != null) {
            banner.drawIn(canvas, 0, 0, WIDTH, HEIGHT)
        } else {
            canvas.drawColor(Color.rgb(0x2B, 0x2F, 0x38))
            pm.getActivityIcon(main).drawIn(canvas, (WIDTH - ICON) / 2, (HEIGHT - ICON) / 2, ICON, ICON)
        }
        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION") // The newer names need Android 11.
        picture.compress(Bitmap.CompressFormat.WEBP, 85, out)
        picture.recycle()
        return out.toByteArray()
    }

    private fun Drawable.drawIn(canvas: Canvas, x: Int, y: Int, width: Int, height: Int) {
        setBounds(x, y, x + width, y + height)
        draw(canvas)
    }

    private companion object {
        const val WIDTH = 320
        const val HEIGHT = 180
        const val ICON = 112
    }
}
