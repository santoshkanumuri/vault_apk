package com.privatevault.app.autofill

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Icon
import androidx.compose.ui.graphics.asAndroidPath
import com.privatevault.app.SiteIconLogic
import com.privatevault.app.SiteIconSettings
import com.privatevault.app.SiteIcons
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.loginIconSite
import com.privatevault.app.sync.SyncedSiteIconCache
import java.io.ByteArrayOutputStream

/**
 * Login avatars for the keyboard chips and the autofill dropdown (FILL-2), drawn as the app's own lists draw them
 * (NuvoriAvatar): the site's icon synced from Nuvori for Windows on a white tile, the built-in brand icon on its color,
 * or the tinted letter, as a 32dp square with size/4 corners. Each comes as PNG data, a few KB, so a strip of logins
 * keeps the fill answer small. Nothing is downloaded: the icons are the ones this phone already holds.
 *
 * Called only after unlock, for the logins the strip shows. [forLogins] draws each avatar once per strip.
 */
internal object LoginAvatarIcons {
    fun forLogins(context: Context, entries: List<VaultEntry>): Map<String, Icon> {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val side = LoginAvatarRules.sidePx(context.resources.displayMetrics.density)
        val websiteIcons = SiteIconSettings.enabled(context)
        val drawn = HashMap<String, Icon?>()
        val icons = HashMap<String, Icon>()
        // Bytes of the logos drawn so far: past LoginAvatarRules.MAX_STRIP_BYTES the rows show letters.
        var used = 0
        for (entry in entries) {
            val site = loginIconSite(entry)
            // Logins of one site share one drawing; letters differ by title.
            val key = if (websiteIcons && SiteIconLogic.hostOf(site) != null) "site:${SiteIconLogic.lookupKeys(site).firstOrNull()}|${entry.title}"
                else "letter:${entry.title}"
            val icon = drawn.getOrPut(key) {
                runCatching {
                    val logo = if (websiteIcons) logoPng(site, night, side) else null
                    if (logo != null && LoginAvatarRules.logoFits(logo.size, used)) {
                        used += logo.size
                        iconOf(logo)
                    } else png(letterTile(entry.title, side, night))?.let { iconOf(it) }
                }.getOrNull()
            }
            if (icon != null) icons[entry.id] = icon
        }
        return icons
    }

    /** The site's synced icon, else its built-in brand icon, as PNG bytes; null means the letter. */
    private fun logoPng(site: String, night: Boolean, side: Int): ByteArray? {
        val synced = SyncedSiteIconCache.png(site)
        val builtIn = if (synced == null) SiteIcons.loaded()?.lookup(site) else null
        val bitmap = when (LoginAvatarRules.source(websiteIcons = true, synced = synced != null, builtIn = builtIn != null)) {
            LoginAvatarRules.Source.SYNCED -> syncedTile(requireNotNull(synced), side, night)
            LoginAvatarRules.Source.BUILT_IN -> brandTile(requireNotNull(builtIn), side, night)
            LoginAvatarRules.Source.LETTER -> null
        } ?: return null
        return png(bitmap)
    }

    /** The bitmap as PNG bytes (it is recycled), or null when it won't compress. */
    private fun png(bitmap: Bitmap): ByteArray? {
        val out = ByteArrayOutputStream()
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
        } finally {
            bitmap.recycle()
        }
        return out.toByteArray()
    }

    private fun iconOf(bytes: ByteArray): Icon = Icon.createWithData(bytes, 0, bytes.size)

    private fun tile(side: Int, fill: Int, border: Int?): Pair<Bitmap, Canvas> {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val radius = side / 4f
        val bounds = RectF(0f, 0f, side.toFloat(), side.toFloat())
        canvas.drawRoundRect(bounds, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        if (border != null) {
            val stroke = (side / 32f).coerceAtLeast(1f)
            val inset = RectF(bounds).apply { inset(stroke / 2, stroke / 2) }
            canvas.drawRoundRect(inset, radius - stroke / 2, radius - stroke / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = border; style = Paint.Style.STROKE; strokeWidth = stroke
            })
        }
        return bitmap to canvas
    }

    /** A website's own icon on a white tile with a hairline, the icon at 62% (SyncedSiteIconTile). Null if it won't decode. */
    private fun syncedTile(png: ByteArray, side: Int, night: Boolean): Bitmap? {
        val icon = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return null
        try {
            if (icon.width <= 0 || icon.height <= 0) return null
            val (bitmap, canvas) = tile(side, 0xFFFFFFFF.toInt(), LoginAvatarRules.hairline(night))
            val box = side * .62f
            val scale = minOf(box / icon.width, box / icon.height)
            val width = icon.width * scale
            val height = icon.height * scale
            val target = RectF((side - width) / 2, (side - height) / 2, (side + width) / 2, (side + height) / 2)
            canvas.drawBitmap(icon, null, target, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            return bitmap
        } finally {
            icon.recycle()
        }
    }

    /** A built-in brand glyph at 56% on its brand color, with a hairline when the color is very light (SiteIconTile). */
    private fun brandTile(icon: com.privatevault.app.SiteIcon, side: Int, night: Boolean): Bitmap {
        val border = if (SiteIconLogic.needsBorder(icon.rgb)) LoginAvatarRules.hairline(night) else null
        val (bitmap, canvas) = tile(side, 0xFF000000.toInt() or icon.rgb, border)
        val glyph = side * .56f
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (SiteIconLogic.glyphIsWhite(icon.rgb)) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
        }
        canvas.save()
        canvas.translate((side - glyph) / 2, (side - glyph) / 2)
        canvas.scale(glyph / 24f, glyph / 24f)
        // The Compose parser: Simple Icons paths use compact arc flags that androidx.core's PathParser rejects.
        canvas.drawPath(SiteIcons.path(icon.pathData).asAndroidPath(), ink)
        canvas.restore()
        return bitmap
    }

    /** The letter avatar: the login's initial in its tint (NuvoriAvatar's letter, SemiBold at 42% of the tile). */
    private fun letterTile(title: String, side: Int, night: Boolean): Bitmap {
        val (container, content) = LoginAvatarRules.tint(LoginAvatarRules.tintIndex(title), night)
        val (bitmap, canvas) = tile(side, container, null)
        val letter = LoginAvatarRules.monogram(title)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = content
            textSize = side * .42f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val metrics = ink.fontMetrics
        canvas.drawText(letter, side / 2f, side / 2f - (metrics.ascent + metrics.descent) / 2f, ink)
        return bitmap
    }
}
