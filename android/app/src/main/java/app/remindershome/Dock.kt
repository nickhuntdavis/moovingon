package app.remindershome

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.provider.AlarmClock
import android.provider.MediaStore

/** One app in the dock at the bottom of the home screen. */
class DockApp(val label: String, val intent: Intent, val icon: Drawable?, val key: String?)

const val DOCK_SIZE = 10

/**
 * The apps shown in the dock: the family's choice if they made one, otherwise a default set.
 * Apps that are not installed are left out, so the dock may hold fewer than 10.
 */
fun dockApps(context: Context, store: Store): List<DockApp> {
    val pm = context.packageManager

    fun make(label: String, intent: Intent?): DockApp? {
        if (intent == null) return null
        val info = pm.resolveActivity(intent, 0) ?: return null
        val icon = try { info.loadIcon(pm) } catch (e: Exception) { null }
        // The key is the app's own launcher entry, so it matches the all-apps list.
        val key = pm.getLaunchIntentForPackage(info.activityInfo.packageName)?.component?.flattenToString()
        return DockApp(label, intent, icon, key)
    }

    val chosen = store.dockApps
    if (chosen.isNotEmpty()) {
        return chosen.mapNotNull { flat ->
            val component = ComponentName.unflattenFromString(flat) ?: return@mapNotNull null
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
            val label = try {
                pm.getActivityInfo(component, 0).loadLabel(pm).toString()
            } catch (e: Exception) {
                return@mapNotNull null
            }
            make(label, intent)?.let { DockApp(it.label, it.intent, it.icon, flat) }
        }.take(DOCK_SIZE)
    }

    fun launch(vararg packages: String): Intent? =
        packages.firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }

    fun category(category: String): Intent =
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)

    return listOfNotNull(
        make("Phone", Intent(Intent.ACTION_DIAL)),
        make("WhatsApp", launch("com.whatsapp", "com.whatsapp.w4b")),
        make("Messages", launch("com.google.android.apps.messaging", "com.samsung.android.messaging")
            ?: category(Intent.CATEGORY_APP_MESSAGING)),
        make("Camera", Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
        make("Photos", launch(
            "com.google.android.apps.photos", "com.sec.android.gallery3d",
            "com.miui.gallery", "com.oneplus.gallery", "com.motorola.gallery",
        ) ?: category(Intent.CATEGORY_APP_GALLERY)),
        make("Contacts", launch("com.google.android.contacts", "com.samsung.android.app.contacts")
            ?: category(Intent.CATEGORY_APP_CONTACTS)),
        make("Clock", launch("com.google.android.deskclock", "com.sec.android.app.clockpackage")
            ?: Intent(AlarmClock.ACTION_SHOW_ALARMS)),
        make("Maps", launch("com.google.android.apps.maps") ?: category(Intent.CATEGORY_APP_MAPS)),
        make("Weather", launch("com.google.android.apps.weather", "com.sec.android.daemonapp")),
        make("Music", launch("com.google.android.apps.youtube.music", "com.spotify.music")
            ?: category(Intent.CATEGORY_APP_MUSIC)),
    ).take(DOCK_SIZE)
}

// ---------- Favourites (the dock) ----------

/** The dock's apps as "package/activity" keys, turning the default set into a stored list if needed. */
private fun currentKeys(context: Context, store: Store): MutableList<String> {
    if (store.dockApps.isNotEmpty()) return store.dockApps.filter { it != NO_FAVOURITES }.toMutableList()
    return dockApps(context, store).mapNotNull { it.key }.distinct().toMutableList()
}

fun isFavourite(context: Context, store: Store, key: String): Boolean =
    key in currentKeys(context, store)

/** Adds an app to the end of the dock. Returns false when the dock is already full. */
fun addFavourite(context: Context, store: Store, key: String): Boolean {
    val keys = currentKeys(context, store)
    if (key in keys) return true
    if (keys.size >= DOCK_SIZE) return false
    keys.add(key)
    store.dockApps = keys
    return true
}

fun removeFavourite(context: Context, store: Store, key: String) {
    val keys = currentKeys(context, store)
    keys.remove(key)
    // An empty stored list means "use the default set", so store a marker instead of nothing.
    store.dockApps = keys.ifEmpty { listOf(NO_FAVOURITES) }
}

/** Stored when the family removes every favourite, so the default set does not come back. */
const val NO_FAVOURITES = "none/none"
