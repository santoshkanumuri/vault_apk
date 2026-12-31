package com.privatevault.app.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.privatevault.app.MainActivity
import com.privatevault.app.R
import com.privatevault.app.VaultCodesActivity

/*
 * The home screen widget: up to five buttons the owner picks (WidgetSettingsUi.kt). Anyone who holds the phone sees it,
 * so it shows fixed names and icons only: no item, count, code or lock state. It never reads the vault. Every tap goes
 * through a component of Nuvori that other apps can't start.
 */

/** Which buttons each widget on this phone has. Button ids only; not synced and not in backups. */
internal object WidgetStore {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun has(context: Context, widgetId: Int): Boolean = prefs(context).contains(widgetId.toString())
    fun buttons(context: Context, widgetId: Int): List<WidgetButton> =
        WidgetRules.decode(prefs(context).getString(widgetId.toString(), null))
    fun save(context: Context, widgetId: Int, buttons: Collection<WidgetButton>) =
        prefs(context).edit().putString(widgetId.toString(), WidgetRules.encode(buttons)).apply()
    fun forget(context: Context, widgetIds: IntArray) =
        prefs(context).edit().apply { widgetIds.forEach { remove(it.toString()) } }.apply()
}

/** Draws the widget and answers its Lock button. Not exported: only Android and Nuvori's own pending intents reach it. */
class ShortcutsWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_LOCK -> {
                WidgetRequest.clear()
                VaultLocker.lockNow(context)
                Toast.makeText(context.applicationContext, R.string.widget_locked, Toast.LENGTH_SHORT).show()
            }
            // Added from Settings: the widget's id is known only now, and its buttons were chosen before.
            ACTION_PINNED -> {
                val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (!owns(context, widgetId)) return
                WidgetStore.save(context, widgetId, WidgetRules.decode(intent.getStringExtra(EXTRA_BUTTONS)))
                update(context, widgetId)
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) = widgetIds.forEach { update(context, it) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, widgetId: Int, options: Bundle?) =
        update(context, widgetId)

    override fun onDeleted(context: Context, widgetIds: IntArray) = WidgetStore.forget(context, widgetIds)

    companion object {
        private const val ACTION_LOCK = "com.privatevault.app.widget.LOCK"
        private const val ACTION_COPY = "com.privatevault.app.widget.COPY"
        private const val ACTION_PINNED = "com.privatevault.app.widget.PINNED"
        private const val EXTRA_BUTTONS = "widget_buttons"

        /** True for a widget id that Android gave to this widget, not to another app's. */
        fun owns(context: Context, widgetId: Int): Boolean = widgetId != AppWidgetManager.INVALID_APPWIDGET_ID &&
            AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId)?.provider == ComponentName(context, ShortcutsWidget::class.java)

        fun update(context: Context, widgetId: Int) {
            val manager = AppWidgetManager.getInstance(context)
            manager.updateAppWidget(widgetId, views(context, WidgetStore.buttons(context, widgetId), manager.getAppWidgetOptions(widgetId)))
        }

        /** Whether the launcher can add a widget when an app asks it to. */
        fun canPin(context: Context): Boolean = AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported

        /** Asks the launcher to add a widget with [buttons]. The launcher asks the owner first. False when it can't. */
        internal fun pin(context: Context, buttons: List<WidgetButton>): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            // Mutable: Android adds the new widget's id to it. The intent names this receiver, which isn't exported.
            val added = PendingIntent.getBroadcast(context, 0, Intent(context, ShortcutsWidget::class.java)
                .setAction(ACTION_PINNED).putExtra(EXTRA_BUTTONS, WidgetRules.encode(buttons)),
                PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val preview = Bundle().apply {
                putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, views(context, buttons, null))
            }
            return runCatching { manager.requestPinAppWidget(ComponentName(context, ShortcutsWidget::class.java), preview, added) }
                .getOrDefault(false)
        }

        /** The widget at every size [options] name: the launcher picks one, also when the phone turns or unfolds. */
        internal fun views(context: Context, buttons: List<WidgetButton>, options: Bundle?): RemoteViews {
            if (Build.VERSION.SDK_INT >= 31) {
                @Suppress("DEPRECATION")
                val sizes = options?.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().distinct().take(16)
                if (sizes.isNotEmpty()) return RemoteViews(sizes.associateWith { draw(context, buttons, it.width.toInt(), it.height.toInt()) })
            }
            fun size(key: String) = options?.getInt(key) ?: 0
            // Upright, a widget is as narrow and as high as it gets; on its side, as wide and as low.
            return RemoteViews(
                draw(context, buttons, size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), size(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
                draw(context, buttons, size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), size(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)))
        }

        internal fun draw(context: Context, buttons: List<WidgetButton>, widthDp: Int, heightDp: Int): RemoteViews {
            val grid = WidgetRules.grid(buttons.size, widthDp, heightDp, context.resources.configuration.fontScale)
            val widget = RemoteViews(context.packageName, R.layout.widget_shortcuts)
            widget.removeAllViews(android.R.id.background)
            buttons.take(grid.shown).chunked(grid.columns).forEach { line ->
                val row = RemoteViews(context.packageName, R.layout.widget_row)
                row.removeAllViews(R.id.widget_row)
                line.forEach { row.addView(R.id.widget_row, button(context, it, grid)) }
                widget.addView(android.R.id.background, row)
            }
            return widget
        }

        private fun button(context: Context, button: WidgetButton, grid: WidgetGrid): RemoteViews =
            RemoteViews(context.packageName, if (grid.wide) R.layout.widget_button_wide else R.layout.widget_button).apply {
                setImageViewResource(R.id.widget_button_icon, button.iconRes)
                setInt(R.id.widget_button_icon, "setBackgroundResource", button.tileRes)
                setTextViewText(R.id.widget_button_label, context.getString(button.labelRes))
                setViewVisibility(R.id.widget_button_label, if (grid.captions) View.VISIBLE else View.GONE)
                setContentDescription(R.id.widget_button, context.getString(button.spokenRes))
                setOnClickPendingIntent(R.id.widget_button, tap(context, button))
            }

        /** What a tap sends. Fixed and immutable: a launcher can send it but not change it. */
        private fun tap(context: Context, button: WidgetButton): PendingIntent {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return when (button) {
                WidgetButton.LOCK -> PendingIntent.getBroadcast(context, 0,
                    Intent(context, ShortcutsWidget::class.java).setAction(ACTION_LOCK), flags)
                // As the Quick Settings tile opens it: its own window, which asks for its own unlock each time.
                WidgetButton.QUICK_COPY -> PendingIntent.getActivity(context, 0, Intent(context, VaultCodesActivity::class.java)
                    .setAction(ACTION_COPY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), flags)
                WidgetButton.NOTE, WidgetButton.SEARCH, WidgetButton.ADD -> PendingIntent.getActivity(context, 0,
                    Intent(context, WidgetOpenActivity::class.java).setAction(WidgetOpenActivity.ACTION_PREFIX + button.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
            }
        }
    }
}

/**
 * New note, Search and Add on the widget. It shows nothing: it keeps which button was tapped in memory ([WidgetRequest])
 * and opens Nuvori as the launcher does. Not exported, so no other app or website can ask for these.
 */
class WidgetOpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val button = WidgetButton.of(intent?.action?.removePrefix(ACTION_PREFIX))
        if (savedInstanceState == null && button?.opensVault == true) {
            WidgetRequest.offer(button, SystemClock.elapsedRealtime())
            startActivity(Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }

    companion object {
        internal const val ACTION_PREFIX = "com.privatevault.app.widget.open."
    }
}

/** The short name under the icon. */
internal val WidgetButton.labelRes: Int get() = when (this) {
    WidgetButton.NOTE -> R.string.widget_note
    WidgetButton.SEARCH -> R.string.widget_search
    WidgetButton.QUICK_COPY -> R.string.widget_copy
    WidgetButton.ADD -> R.string.widget_add
    WidgetButton.LOCK -> R.string.widget_lock
}

/** What TalkBack says: on a home screen, "Search" alone could be anyone's. */
internal val WidgetButton.spokenRes: Int get() = when (this) {
    WidgetButton.NOTE -> R.string.widget_note_spoken
    WidgetButton.SEARCH -> R.string.widget_search_spoken
    WidgetButton.QUICK_COPY -> R.string.widget_copy_spoken
    WidgetButton.ADD -> R.string.widget_add_spoken
    WidgetButton.LOCK -> R.string.widget_lock_spoken
}

internal val WidgetButton.iconRes: Int get() = when (this) {
    WidgetButton.NOTE -> R.drawable.ic_widget_note
    WidgetButton.SEARCH -> R.drawable.ic_widget_search
    WidgetButton.QUICK_COPY -> R.drawable.ic_widget_copy
    WidgetButton.ADD -> R.drawable.ic_widget_add
    WidgetButton.LOCK -> R.drawable.ic_widget_lock
}

private val WidgetButton.tileRes: Int get() = when (this) {
    WidgetButton.NOTE -> R.drawable.widget_tile_note
    WidgetButton.SEARCH -> R.drawable.widget_tile_search
    WidgetButton.QUICK_COPY -> R.drawable.widget_tile_copy
    WidgetButton.ADD -> R.drawable.widget_tile_add
    WidgetButton.LOCK -> R.drawable.widget_tile_lock
}
