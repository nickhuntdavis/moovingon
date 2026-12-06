package app.remindershome

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

private const val F_BG = 0xFF0D0E11.toInt()
private const val F_TILE = 0xFF22252C.toInt()
private const val F_SURFACE = 0xFF17191E.toInt()
private const val F_TEXT = 0xFFF3F4F6.toInt()
private const val F_LABEL = 0xFFA9AFBA.toInt()
private const val F_FAINT = 0xFF5B616D.toInt()
private const val F_AMBER = 0xFFF6C445.toInt()
private const val PICK_REQUEST = 21

/**
 * The Favourites page, one swipe left from the home screen: up to 6 rows of 6 apps that Dad chooses
 * himself. "+" picks one from All apps; hold and drag moves one; hold and let go offers to remove it.
 */
class FavouritesActivity : Activity() {
    private class PageApp(val key: String, val label: String, val icon: Drawable?, val intent: Intent)

    private lateinit var store: Store
    private lateinit var grid: GridLayout
    private lateinit var root: SwipeLayout
    private lateinit var mostUsed: LinearLayout
    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        window.statusBarColor = F_BG
        window.navigationBarColor = F_BG

        root = SwipeLayout(this, upward = false).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(F_BG)
            fitsSystemWindows = true
            canSwipe = { _, _ -> false }
            // Swipe right (finger moving to the right) goes back to the home screen.
            onSwipeSideways = { toRight -> if (toRight) finish() }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(4), 0, dp(4), dp(24))
        }
        top.addView(TextView(this).apply {
            text = "Favourites"
            textSize = 30f
            typeface = medium
            setTextColor(F_TEXT)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(this).apply {
            text = "Swipe right to go back"
            textSize = 12f
            setTextColor(F_FAINT)
        })
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(20))
        }
        page.addView(top)

        grid = GridLayout(this).apply { columnCount = PAGE_COLUMNS }
        page.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Pushes Most used to the bottom of the screen.
        page.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        mostUsed = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(mostUsed)

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(page)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, R.anim.slide_out_right)
    }

    /** The page's apps, skipping any that are no longer installed. */
    private fun pageApps(): List<PageApp> {
        val pm = packageManager
        return store.pageApps.mapNotNull { key ->
            val component = ComponentName.unflattenFromString(key) ?: return@mapNotNull null
            try {
                val info = pm.getActivityInfo(component, 0)
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                PageApp(key, info.loadLabel(pm).toString(), try { info.loadIcon(pm) } catch (e: Exception) { null }, intent)
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun build() {
        grid.removeAllViews()
        val apps = pageApps()
        apps.forEachIndexed { index, app -> grid.addView(appCell(app), cellParams(index)) }
        if (apps.size < PAGE_SIZE) grid.addView(addCell(), cellParams(apps.size))
        buildMostUsed(apps.map { it.key }.toSet())
    }

    /** One row of the 6 apps he uses most and lately, leaving out ones already on this page and hidden ones. */
    private fun buildMostUsed(onPage: Set<String>) {
        mostUsed.removeAllViews()
        val pm = packageManager
        val hidden = store.hiddenApps
        val packagesOnPage = onPage.map { it.substringBefore('/') }.toSet()
        val top = store.usage().entries.sortedByDescending { it.value }
            .filter { it.value > 0.05 && it.key !in hidden && it.key.substringBefore('/') !in packagesOnPage }
            .mapNotNull { (key, _) ->
                val component = ComponentName.unflattenFromString(key) ?: return@mapNotNull null
                if (component.packageName == packageName) return@mapNotNull null
                try {
                    val info = pm.getActivityInfo(component, 0)
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    PageApp(key, info.loadLabel(pm).toString(), try { info.loadIcon(pm) } catch (e: Exception) { null }, intent)
                } catch (e: Exception) {
                    null
                }
            }
            .distinctBy { it.key.substringBefore('/') }
            .take(PAGE_COLUMNS)
        if (top.isEmpty()) return
        mostUsed.addView(View(this).apply { setBackgroundColor(0xFF262930.toInt()) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        mostUsed.addView(TextView(this).apply {
            text = "MOST USED"
            textSize = 12f
            typeface = medium
            letterSpacing = 0.14f
            setTextColor(0xFF8C93A0.toInt())
            setPadding(dp(4), dp(16), dp(4), dp(12))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (app in top) {
            val icon = ImageView(this).apply {
                if (app.icon != null) setImageDrawable(app.icon) else setImageResource(android.R.drawable.sym_def_app_icon)
            }
            val cell = cell(app.label, icon)
            cell.setOnClickListener { launchApp(app) }
            cell.setOnLongClickListener {
                AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(app.label)
                    .setItems(arrayOf("Add to this page")) { _, _ ->
                        if (store.pageApps.size >= PAGE_SIZE) {
                            Toast.makeText(this, "This page is full ($PAGE_SIZE). Remove one first.", Toast.LENGTH_LONG).show()
                        } else {
                            store.pageApps = store.pageApps + app.key
                            build()
                        }
                    }
                    .setNegativeButton("Close", null)
                    .show()
                true
            }
            row.addView(cell, LinearLayout.LayoutParams(0, dp(78), 1f))
        }
        repeat(PAGE_COLUMNS - top.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f)) }
        mostUsed.addView(row)
    }

    private fun launchApp(app: PageApp) {
        store.recordLaunch(app.key)
        try {
            startActivity(app.intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "That could not be opened", Toast.LENGTH_LONG).show()
        }
    }

    private fun cellParams(index: Int) = GridLayout.LayoutParams(
        GridLayout.spec(index / PAGE_COLUMNS), GridLayout.spec(index % PAGE_COLUMNS, 1f)
    ).apply {
        width = 0
        height = dp(78)
        setMargins(dp(1), 0, dp(1), dp(6))
    }

    private fun cell(label: String, icon: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, dp(6), 0, 0)
        isClickable = true
        addView(icon, LinearLayout.LayoutParams(dp(46), dp(46)))
        addView(TextView(context).apply {
            text = label
            textSize = 10f
            typeface = medium
            setTextColor(F_LABEL)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(1), dp(5), dp(1), 0)
        })
    }

    private fun appCell(app: PageApp): View {
        val icon = ImageView(this).apply {
            if (app.icon != null) setImageDrawable(app.icon) else setImageResource(android.R.drawable.sym_def_app_icon)
        }
        val cell = cell(app.label, icon)
        cell.setOnClickListener { launchApp(app) }
        // Hold to pick it up and drag it onto another place. Let go without moving: the menu.
        cell.setOnLongClickListener {
            root.cancelGesture()
            cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            cell.startDragAndDrop(ClipData.newPlainText("app", app.key), View.DragShadowBuilder(icon), app.key, 0)
            cell.alpha = 0.25f
            true
        }
        cell.setOnDragListener { _, event -> onDrag(cell, event, app.key, app.label) }
        return cell
    }

    private fun addCell(): View {
        val plus = ImageView(this).apply {
            setImageResource(R.drawable.ic_plus)
            imageTintList = ColorStateList.valueOf(F_AMBER)
            background = GradientDrawable().apply {
                setColor(F_SURFACE)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(2), F_AMBER, dp(4).toFloat(), dp(3).toFloat())
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val cell = cell("Add", plus)
        cell.setOnClickListener {
            startActivityForResult(Intent(this, DrawerActivity::class.java).putExtra(DrawerActivity.PICK, true), PICK_REQUEST)
            overridePendingTransition(R.anim.slide_up, 0)
        }
        // Dropping an app on "+" moves it to the end.
        cell.setOnDragListener { _, event -> onDrag(cell, event, null, null) }
        return cell
    }

    /** [targetKey]: the app under the finger, or null for the "+" place at the end. */
    private fun onDrag(cell: View, event: DragEvent, targetKey: String?, targetLabel: String?): Boolean {
        val dragged = event.localState as? String ?: return false
        when (event.action) {
            DragEvent.ACTION_DRAG_ENTERED -> if (dragged != targetKey) {
                cell.background = GradientDrawable().apply {
                    setColor(0x33F6C445); cornerRadius = dp(16).toFloat(); setStroke(dp(1), F_AMBER)
                }
            }
            DragEvent.ACTION_DRAG_EXITED -> cell.background = null
            DragEvent.ACTION_DROP -> {
                cell.background = null
                if (dragged == targetKey) cell.post { appMenu(dragged, targetLabel ?: "") }
                else cell.post { move(dragged, targetKey) }
            }
            DragEvent.ACTION_DRAG_ENDED -> { cell.background = null; cell.alpha = 1f }
        }
        return true
    }

    private fun move(key: String, toKey: String?) {
        val keys = store.pageApps.toMutableList()
        if (!keys.remove(key)) return
        val to = if (toKey == null) keys.size else store.pageApps.indexOf(toKey)
        keys.add(to.coerceIn(0, keys.size), key)
        store.pageApps = keys
        build()
    }

    private fun appMenu(key: String, label: String) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(label)
            .setItems(arrayOf("Remove from this page")) { _, _ ->
                store.pageApps = store.pageApps - key
                build()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_REQUEST || resultCode != RESULT_OK) return
        val key = data?.getStringExtra(DrawerActivity.PICKED) ?: return
        if (key in store.pageApps) {
            Toast.makeText(this, "That app is already here", Toast.LENGTH_SHORT).show()
        } else {
            store.pageApps = store.pageApps + key
        }
        build()
    }
}
