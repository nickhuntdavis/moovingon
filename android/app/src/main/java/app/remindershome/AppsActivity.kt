package app.remindershome

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/**
 * Every installed app, for the family (reached from the hidden menu).
 * With [PICK_DOCK] it becomes a picker for the dock's favourite apps instead.
 */
class AppsActivity : Activity() {
    companion object {
        const val PICK_DOCK = "pickDock"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(query, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() to it.activityInfo }
            .sortedBy { it.first.lowercase() }
        val flat = apps.map { ComponentName(it.second.packageName, it.second.name).flattenToString() }

        if (intent.getBooleanExtra(PICK_DOCK, false)) {
            showPicker(apps.map { it.first }, flat)
            return
        }

        val listView = ListView(this)
        listView.fitsSystemWindows = true
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, apps.map { it.first })
        listView.setOnItemClickListener { _, _, position, _ ->
            val info = apps[position].second
            try {
                startActivity(
                    Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(info.packageName, info.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                Toast.makeText(this, "That could not be opened", Toast.LENGTH_LONG).show()
            }
        }
        setContentView(listView)
    }

    private fun showPicker(labels: List<String>, flat: List<String>) {
        val store = Store(this)
        // Kept in the order they were ticked, which is the order in the dock.
        val picked = store.dockApps.filter { it in flat }.toMutableList()
        val pad = (16 * resources.displayMetrics.density).toInt()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
        }
        val title = TextView(this).apply {
            textSize = 16f
            setPadding(pad, pad, pad, pad / 2)
        }
        fun updateTitle() {
            title.text = "Tick up to $DOCK_SIZE apps, in the order they should appear. " +
                "${picked.size} of $DOCK_SIZE chosen."
        }
        updateTitle()
        column.addView(title)

        val listView = ListView(this).apply {
            choiceMode = AbsListView.CHOICE_MODE_MULTIPLE
            adapter = ArrayAdapter(this@AppsActivity, android.R.layout.simple_list_item_multiple_choice, labels)
        }
        flat.forEachIndexed { i, f -> if (f in picked) listView.setItemChecked(i, true) }
        listView.setOnItemClickListener { _, _, position, _ ->
            val item = flat[position]
            if (item in picked) {
                picked.remove(item)
            } else if (picked.size >= DOCK_SIZE) {
                listView.setItemChecked(position, false)
                Toast.makeText(this, "The dock holds $DOCK_SIZE apps. Untick one first.", Toast.LENGTH_LONG).show()
            } else {
                picked.add(item)
            }
            updateTitle()
        }
        column.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(pad, pad / 2, pad, pad)
        }
        buttons.addView(Button(this).apply {
            text = "Use the default set"
            setOnClickListener {
                store.dockApps = emptyList()
                finish()
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(Button(this).apply {
            text = "Save"
            setOnClickListener {
                store.dockApps = picked
                finish()
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        column.addView(buttons)

        setContentView(column)
    }
}
