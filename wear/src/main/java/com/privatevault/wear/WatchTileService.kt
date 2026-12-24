package com.privatevault.wear

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.privatevault.app.watch.WatchAccount
import com.privatevault.app.watch.WatchHome
import com.privatevault.app.watch.WatchLink
import com.privatevault.app.watch.WatchMark
import com.privatevault.app.watch.WatchMarks
import java.io.ByteArrayOutputStream

/** What the Tile shows: the top two codes of the list, or [text] when there is nothing to pick. */
internal class WatchTile private constructor(val top: List<WatchAccount>, val marks: Map<String, WatchMark>, val text: Int?, val locked: Boolean) {
    /** Names this set of pictures: the watch asks for them again only when it changes. */
    val pictures: String get() = WatchLink.digest(top.joinToString("\n") { "${it.name}\t${marks[it.id]?.d}\t${marks[it.id]?.rgb}" }.toByteArray())

    companion object {
        fun load(context: Context): WatchTile {
            val store = WatchStore.get(context)
            val locked = (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
            if (store.isSecure() && locked) return WatchTile(emptyList(), emptyMap(), R.string.watch_tile_locked, true)
            val accounts = if (store.isSecure()) store.read()?.accounts.orEmpty() else emptyList()
            return WatchTile(WatchHome.top(accounts, store.recentIds()).ifEmpty { WatchHome.first(accounts) }.take(2),
                WatchMarks.resolve(accounts), if (accounts.isEmpty()) R.string.watch_tile_empty else null, false)
        }

        /** Draws the Tile again after the codes, their order or the colors changed. */
        fun update(context: Context) {
            runCatching { TileService.getUpdater(context).requestUpdate(WatchTileService::class.java) }
        }
    }
}

/**
 * The Tile, a swipe from the watch face: the top two codes by logo and name, and the way to all of them. Anyone who
 * sees the watch may see it, and the watch keeps its last picture, so it never shows a code, a setup key or an account.
 * A tap opens the app, which shows nothing until the watch is unlocked.
 */
class WatchTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> = done {
        val tile = WatchTile.load(this)
        TileBuilders.Tile.Builder()
            .setResourcesVersion(tile.pictures)
            // WatchTile.update draws changes at once. In view, the names also go within 15 minutes of a lock, and come
            // back within one of an unlock.
            .setFreshnessIntervalMillis(if (tile.locked) 60_000L else 15 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(tile, requestParams.deviceConfiguration.screenWidthDp)))
            .build()
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> = done {
        val tile = WatchTile.load(this)
        // The version asked for, or the watch would drop the pictures.
        val resources = ResourceBuilders.Resources.Builder().setVersion(requestParams.version)
        tile.top.forEachIndexed { index, account -> resources.addIdToImageMapping("logo$index", logo(account, tile.marks[account.id])) }
        resources.build()
    }

    private fun <T : Any> done(make: () -> T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { completer ->
        runCatching(make).fold(completer::set, completer::setException)
        "watch tile"
    }

    private fun layout(tile: WatchTile, screenWidth: Int): LayoutElement {
        val store = WatchStore.get(this)
        val colors = WatchColors(store.accent(), store.surface())
        val width = screenWidth * .82f
        val column = LayoutElementBuilders.Column.Builder().setWidth(dp(width))
            .addContent(text(getString(R.string.nuvori), 13f, colors.text.toArgb(), bold = true)).addContent(space(6f))
        tile.top.forEachIndexed { index, account ->
            column.addContent(LayoutElementBuilders.Row.Builder().setWidth(expand()).setHeight(dp(48f))
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .setModifiers(button(colors.row.toArgb(), 24f, getString(R.string.watch_tile_row, account.name), "code$index", account.id,
                    ModifiersBuilders.Padding.Builder().setStart(dp(9f)).setEnd(dp(14f)).build()))
                .addContent(LayoutElementBuilders.Image.Builder().setResourceId("logo$index").setWidth(dp(LOGO)).setHeight(dp(LOGO)).build())
                .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(9f)).build())
                .addContent(LayoutElementBuilders.Box.Builder().setWidth(expand())
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_START)
                    .addContent(text(account.name, 15f, colors.text.toArgb(), bold = true)).build())
                .build())
            column.addContent(space(4f))
        }
        tile.text?.let { column.addContent(text(getString(it), 13f, colors.muted.toArgb(), lines = 3)).addContent(space(8f)) }
        val all = getString(if (tile.top.isEmpty()) R.string.watch_tile_open else R.string.watch_tile_all)
        column.addContent(LayoutElementBuilders.Box.Builder().setWidth(dp(width * .66f)).setHeight(dp(48f))
            .setModifiers(button(colors.container.toArgb(), 24f, all, "all", null, null))
            .addContent(text(all, 13f, colors.onContainer.toArgb(), bold = true)).build())
        return LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand()).addContent(column.build()).build()
    }

    private fun space(height: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(height)).build()

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false, lines: Int = 1): LayoutElement =
        LayoutElementBuilders.Text.Builder().setText(value).setMaxLines(lines)
            .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
            .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(size)).setColor(argb(color))
                .setWeight(if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL).build())
            .build()

    /** A tap opens the app, on the code [codeId] when there is one. */
    private fun button(color: Int, corner: Float, label: String, id: String, codeId: String?,
        padding: ModifiersBuilders.Padding?): ModifiersBuilders.Modifiers {
        val activity = ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(WatchActivity::class.java.name)
        if (codeId != null) activity.addKeyToExtraMapping(WatchActivity.EXTRA_CODE_ID,
            ActionBuilders.AndroidStringExtra.Builder().setValue(codeId).build())
        val modifiers = ModifiersBuilders.Modifiers.Builder()
            .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(color))
                .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(corner)).build()).build())
            .setClickable(ModifiersBuilders.Clickable.Builder().setId(id)
                .setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(activity.build()).build()).build())
            .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(label).build())
        padding?.let(modifiers::setPadding)
        return modifiers.build()
    }

    /** The logo in a circle, as [WatchLogo] draws it in the app. */
    private fun logo(account: WatchAccount, mark: WatchMark?): ResourceBuilders.ImageResource {
        val size = (LOGO * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val half = size / 2f
        val glyph = mark?.d?.let { d -> runCatching { PathParser().parsePathString(d).toPath().asAndroidPath() }.getOrNull() }
        val rgb = mark?.rgb
        if (glyph != null && rgb != null) {
            paint.color = 0xFF000000.toInt() or rgb
            canvas.drawCircle(half, half, half, paint)
            paint.color = if (WatchMarks.glyphIsWhite(rgb)) 0xFFFFFFFF.toInt() else DarkGlyph.toArgb()
            // The glyph's path is drawn in a 24x24 box.
            val side = size * .54f
            canvas.translate(half - side / 2, half - side / 2)
            canvas.scale(side / 24f, side / 24f)
            canvas.drawPath(glyph, paint)
        } else {
            val (container, letter) = LetterTints[WatchMarks.tintIndex(account.name)]
            paint.color = container.toArgb()
            canvas.drawCircle(half, half, half, paint)
            paint.color = letter.toArgb()
            paint.textSize = size * .42f
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(WatchMarks.monogram(account.name), half, half - (paint.ascent() + paint.descent()) / 2, paint)
        }
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        return ResourceBuilders.ImageResource.Builder().setInlineResource(ResourceBuilders.InlineImageResource.Builder()
            .setData(png).setWidthPx(size).setHeightPx(size).setFormat(ResourceBuilders.IMAGE_FORMAT_UNDEFINED).build()).build()
    }

    private companion object { const val LOGO = 30f }
}
