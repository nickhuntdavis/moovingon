package app.remindershome

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.view.View

/**
 * Which app this is. The same code builds Dad's launcher (app.remindershome) and Mum's (app.remindershome.mum,
 * the `android/mum` module). Mum's is all local: no internet permission, her reminders never leave the phone.
 */
object Edition {
    fun isMum(context: Context) = context.packageName.endsWith(".mum")
}

/**
 * The colours of the home screen, the reminder panels, All apps and the Favourites page. Dad's is always dark
 * (graphite). Mum's can also be light ("morning paper"): her choice in Settings, or the same as the phone.
 */
object Palette {
    var light = false
        private set

    const val DARK = "dark"
    const val LIGHT = "light"
    const val SYSTEM = "system"

    /** Call at the start of each screen's onCreate. */
    fun load(context: Context) {
        light = Edition.isMum(context) && when (Store(context).theme) {
            LIGHT -> true
            DARK -> false
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun pick(dark: Long, light: Long) = (if (this.light) light else dark).toInt()

    val bg get() = pick(0xFF0D0E11, 0xFFF6F3EC)
    val surface get() = pick(0xFF17191E, 0xFFFFFFFF)
    val tile get() = pick(0xFF22252C, 0xFFECE7DC)
    val line get() = pick(0xFF262930, 0xFFDDD7CA)
    val handle get() = pick(0xFF3A3E48, 0xFFC9C2B3)
    val text get() = pick(0xFFF3F4F6, 0xFF1C1B19)
    val body get() = pick(0xFFC9CDD4, 0xFF3F3C36)
    val date get() = pick(0xFFE4E7EB, 0xFF2A2824)
    val muted get() = pick(0xFF8C93A0, 0xFF6B675E)
    val quiet get() = pick(0xFFA9AFBA, 0xFF4A4740)
    val chevron get() = pick(0xFF5B616D, 0xFFA39E92)
    val amber get() = pick(0xFFF6C445, 0xFFE0A800)
    /** Mum's accent (her "+" and links): violet, deeper on the light background. */
    val accent get() = pick(0xFFA78BFA, 0xFF6D4BD8)
    /** Mum's numbers beside reminders 3 to 7. */
    val number get() = pick(0xFF5B616D, 0xFF9A958A)

    /** A soft wash of [colour] over the screen's card colour: Mum's reminders 1 and 2 ("morning paper"). */
    fun tint(colour: Int): Int {
        val base = if (light) 0xFFFFFFFF.toInt() else 0xFF17191E.toInt()
        val amount = if (light) 0.24f else 0.2f
        fun mix(shift: Int) = ((colour shr shift and 0xFF) * amount + (base shr shift and 0xFF) * (1 - amount)).toInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** The shade over a background photo, top to bottom, so the words stay readable. */
    val shade get() = if (light) intArrayOf(0x99F6F3EC.toInt(), 0x66F6F3EC, 0x99F6F3EC.toInt(), 0xEBF6F3EC.toInt())
        else intArrayOf(0x8C0D0E11.toInt(), 0x590D0E11, 0x8C0D0E11.toInt(), 0xEB0D0E11.toInt())
    val dialogTheme get() = if (light) android.R.style.Theme_Material_Light_Dialog_Alert
        else android.R.style.Theme_Material_Dialog_Alert

    /** The day's colour as text: deeper on the light background, so yellow Wednesday still reads. */
    fun dayText(colour: Int): Int {
        if (!light) return colour
        val r = (colour shr 16 and 0xFF) * 6 / 10
        val g = (colour shr 8 and 0xFF) * 6 / 10
        val b = (colour and 0xFF) * 6 / 10
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Status and navigation bars in the screen's colour, with dark icons on the light one. */
    fun paintWindow(activity: Activity) {
        val window = activity.window
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bg))
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (light)
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
    }
}
