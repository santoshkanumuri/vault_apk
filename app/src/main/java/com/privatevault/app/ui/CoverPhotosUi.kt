package com.privatevault.app

import android.content.Context
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.photos.CoverRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Covers in lists (LOOK-1, ESS-5): the photo the owner chose as a note's, contact details' or security question's cover
 * stands in for its letter tile in the lists, Search everything and the item's header. The picture is decoded from
 * the photo's encrypted thumbnail while the vault is open, held only in memory ([CoverThumbnails]) and dropped on
 * lock. Home, Quick copy, autofill, the watch and the extension never show covers. Screenshots stay blocked
 * (FLAG_SECURE), as for every photo.
 */

/**
 * "Cover photos in lists" (Settings > Appearance), on this phone only. On unless turned off. Also what lets an older
 * cover show ([CoverRules.listed]): when this phone first ran covers in lists, and the covers chosen here since.
 */
internal object CoverListSetting {
    private const val KEY = "cover_photos_in_lists"
    private const val SINCE = "cover_photos_since"
    private const val CHOSEN = "cover_photos_chosen"
    private var state by mutableStateOf<Boolean?>(null)
    private var chosenState by mutableStateOf<Set<String>?>(null)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = state ?: prefs(context).getBoolean(KEY, true).also { state = it }

    fun set(context: Context, on: Boolean) {
        if (prefs(context).edit().putBoolean(KEY, on).commit()) state = on
    }

    /** When this phone first ran covers in lists (read first, kept for good): covers on older photos wait to be chosen. */
    fun since(context: Context): Long {
        val prefs = prefs(context)
        val stored = prefs.getLong(SINCE, 0L)
        if (stored > 0L) return stored
        val now = System.currentTimeMillis()
        prefs.edit().putLong(SINCE, now).commit()
        return now
    }

    /** The photos chosen as covers on this phone since covers in lists came (ids only). */
    fun chosen(context: Context): Set<String> =
        chosenState ?: (prefs(context).getStringSet(CHOSEN, null)?.toSet() ?: emptySet()).also { chosenState = it }

    /** Set as cover or Show in lists on this phone: lists here may show [photoId] however old the photo. */
    fun markChosen(context: Context, photoId: String) {
        val next = chosen(context) + photoId
        if (prefs(context).edit().putStringSet(CHOSEN, next).commit()) chosenState = next
    }

    /** [photo] is its item's cover from before covers in lists, not chosen here since: Show in lists is offered. */
    fun waits(context: Context, photo: VaultPhoto): Boolean =
        photo.isCover && !CoverRules.listed(photo.addedAt, since(context), photo.id in chosen(context))
}

/**
 * The decoded list pictures, by thumbnail file (a rotated or cropped photo gets a new one). Memory only, about 6 MB at
 * most, and emptied when the vault locks ([VaultViewModel.lock]).
 */
internal object CoverThumbnails {
    private val cache = object : LruCache<String, ImageBitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    /** Changes when the pictures are dropped, so a list showing one reads it again. */
    var generation by mutableIntStateOf(0)
        private set

    fun key(photo: VaultPhoto): String = photo.id + "/" + photo.encryptedThumbnailFileName.ifBlank { photo.encryptedFileName }

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, picture: ImageBitmap) { cache.put(key, picture) }

    fun clear() {
        cache.evictAll()
        generation++
    }
}

/** What the lists need to draw covers: each item's chosen cover, and a way to read its encrypted thumbnail. */
internal class CoverSource(val covers: Map<String, VaultPhoto>, val load: (VaultPhoto) -> ByteArray?)

/** Provided by the vault's screens; elsewhere (Quick copy, Home's own rows) there is none, so letters show. */
internal val LocalCoverPhotos = compositionLocalOf<CoverSource?> { null }

/** The chosen cover of every item that may show one ([CoverRules]) and is [listed] on this phone, by item id. */
internal fun coverPhotos(entries: List<EntryWithDetails>, listed: (VaultPhoto) -> Boolean): Map<String, VaultPhoto> = buildMap {
    entries.forEach { item ->
        if (!CoverRules.showsCover(item.entry.type.name)) return@forEach
        CoverRules.cover(item.photos) { it.isCover }?.takeIf(listed)?.let { put(item.entry.id, it) }
    }
}

/** [entry]'s cover as a small picture, or null for its usual tile: no cover, covers off, or not decoded (yet). */
@Composable
internal fun rememberCoverPicture(entry: VaultEntry): ImageBitmap? {
    val source = LocalCoverPhotos.current ?: return null
    if (!CoverRules.showsCover(entry.type.name)) return null
    if (!CoverListSetting.enabled(LocalContext.current)) return null
    val photo = source.covers[entry.id] ?: return null
    val key = CoverThumbnails.key(photo)
    val generation = CoverThumbnails.generation
    val picture by produceState(CoverThumbnails.get(key), key, generation) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            val bytes = source.load(photo) ?: return@withContext null
            try {
                runCatching { decodeCover(bytes) }.getOrNull()?.also { CoverThumbnails.put(key, it) }
            } finally {
                bytes.fill(0)
            }
        }
    }
    return picture
}

private fun decodeCover(bytes: ByteArray): ImageBitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val (width, height) = CoverRules.decodeSize(info.size.width, info.size.height)
        if (width < info.size.width) decoder.setTargetSize(width, height)
    }.asImageBitmap()

/** A cover in the same 8dp-rounded square as a website's icon tile ([NuvoriAvatar]), cropped to fill it. */
@Composable
internal fun CoverTile(picture: ImageBitmap, size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size / 4)
    Image(picture, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(shape).border(1.dp, MaterialTheme.colorScheme.hairline, shape)
            .clearAndSetSemantics { })
}
