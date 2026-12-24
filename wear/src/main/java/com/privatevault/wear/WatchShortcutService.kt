package com.privatevault.wear

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest

/**
 * A lock on the watch face that opens the codes. It is the same for everyone and never changes, so a glance at the
 * watch says nothing about the vault and it never runs in the background.
 */
class WatchShortcutService : ComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = shortcut(type, null)

    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val open = PendingIntent.getActivity(this, 0, Intent(this, WatchActivity::class.java).setAction(Intent.ACTION_MAIN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        listener.onComplicationData(shortcut(request.complicationType, open))
    }

    private fun shortcut(type: ComplicationType, tap: PendingIntent?): ComplicationData? {
        val icon = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_watch_codes)).build()
        val name = PlainComplicationText.Builder(getString(R.string.watch_shortcut_name)).build()
        return when (type) {
            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(icon, name).setTapAction(tap).build()
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(PlainComplicationText.Builder(getString(R.string.watch_shortcut_text)).build(), name)
                    .setMonochromaticImage(icon).setTapAction(tap).build()
            else -> null
        }
    }
}
