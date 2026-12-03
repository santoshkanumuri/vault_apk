package com.privatevault.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.FileOutputStream
import java.io.IOException

/*
 * Printing a Recovery Kit (SPEC 7.3): PrintManager with a one-page PrintedPdfDocument drawn here, so no WebView and no
 * file in shared storage. The screen first warns that Save as PDF makes a file that opens the vault. The key's text is
 * held by the adapter only until the print screen closes; nothing is logged, and a failure reports no content.
 */

/** The printed page: the title, device name, date, kit ID, the key in 7 numbered groups, the warning and how to use it. */
internal class RecoveryKitPrintPage(
    val title: String,
    val device: String,
    val made: String,
    val kitId: String,
    val keyHeading: String,
    val groups: List<String>,
    val warning: String,
    val howToHeading: String,
    val howTo: String,
    val phishing: String,
)

/**
 * Opens the system print screen for [page]. Returns false when printing can't start here. The time in the print
 * screen counts as time in Nuvori, as for a file picker; the vault still locks after the usual limit.
 */
internal fun printRecoveryKit(context: Context, page: RecoveryKitPrintPage, viewModel: VaultViewModel): Boolean {
    val activity = context.findActivity() ?: return false
    val manager = activity.getSystemService(PrintManager::class.java) ?: return false
    viewModel.externalFlowActive = true
    return try {
        manager.print(page.title, RecoveryKitPrintAdapter(activity, page) { viewModel.externalFlowActive = false }, null)
        true
    } catch (_: RuntimeException) {
        viewModel.externalFlowActive = false
        false
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current !is Activity) current = (current as? ContextWrapper)?.baseContext ?: return null
    return current
}

private class RecoveryKitPrintAdapter(
    private val context: Context,
    page: RecoveryKitPrintPage,
    private val finished: () -> Unit,
) : PrintDocumentAdapter() {
    private var page: RecoveryKitPrintPage? = page
    private var attributes: PrintAttributes? = null

    override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback, extras: Bundle?) {
        if (cancellationSignal?.isCanceled == true) { callback.onLayoutCancelled(); return }
        attributes = newAttributes
        val info = PrintDocumentInfo.Builder(DOCUMENT_NAME)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(1)
            .build()
        callback.onLayoutFinished(info, newAttributes != oldAttributes)
    }

    override fun onWrite(pageRanges: Array<out PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback) {
        val content = page
        val printAttributes = attributes
        if (content == null || printAttributes == null) { callback.onWriteFailed(null); return }
        val document = PrintedPdfDocument(context, printAttributes)
        try {
            val pdfPage = document.startPage(0)
            drawRecoveryKitPage(pdfPage.canvas, pdfPage.info.pageWidth, pdfPage.info.pageHeight, content)
            document.finishPage(pdfPage)
            if (cancellationSignal?.isCanceled == true) { callback.onWriteCancelled(); return }
            // Wraps the print system's descriptor without owning it, so closing the stream leaves the descriptor open.
            FileOutputStream(destination.fileDescriptor).use { document.writeTo(it) }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (_: IOException) {
            callback.onWriteFailed(null)
        } catch (_: RuntimeException) {
            callback.onWriteFailed(null)
        } finally {
            document.close()
        }
    }

    override fun onFinish() {
        page = null
        attributes = null
        finished()
    }

    private companion object {
        const val DOCUMENT_NAME = "recovery-kit.pdf"
    }
}

/** Draws [content] on a page of [pageWidth] by [pageHeight] points (1/72 inch), black on white, with 54-point margins. */
private fun drawRecoveryKitPage(canvas: Canvas, pageWidth: Int, pageHeight: Int, content: RecoveryKitPrintPage) {
    val margin = 54f
    val textWidth = (pageWidth - 2 * margin).toInt().coerceAtLeast(100)
    var top = margin
    val drawText: (String, Float, Typeface, Float) -> Unit = { text, size, face, gap ->
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.BLACK
        paint.textSize = size
        paint.typeface = face
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.2f)
            .build()
        canvas.save()
        canvas.translate(margin, top)
        layout.draw(canvas)
        canvas.restore()
        top += layout.height + gap
    }
    drawText(content.title, 22f, Typeface.DEFAULT_BOLD, 14f)
    drawText(content.device, 11f, Typeface.DEFAULT, 2f)
    drawText(content.made, 11f, Typeface.DEFAULT, 2f)
    drawText(content.kitId, 11f, Typeface.DEFAULT, 20f)
    drawText(content.keyHeading, 13f, Typeface.DEFAULT_BOLD, 10f)

    // The key: 7 numbered groups, 4 to a row, in a box.
    val numberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    numberPaint.color = Color.DKGRAY
    numberPaint.textSize = 10f
    val groupPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    groupPaint.color = Color.BLACK
    groupPaint.textSize = 22f
    groupPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    groupPaint.letterSpacing = 0.15f
    val perRow = 4
    val cellWidth = textWidth / perRow.toFloat()
    val rowHeight = 40f
    val rows = (content.groups.size + perRow - 1) / perRow
    val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    boxPaint.style = Paint.Style.STROKE
    boxPaint.strokeWidth = 1f
    boxPaint.color = Color.BLACK
    canvas.drawRect(margin, top, margin + textWidth, top + rows * rowHeight + 16f, boxPaint)
    content.groups.forEachIndexed { index, group ->
        val x = margin + 12f + (index % perRow) * cellWidth
        val baseline = top + 8f + (index / perRow) * rowHeight + 28f
        canvas.drawText((index + 1).toString(), x, baseline - 12f, numberPaint)
        canvas.drawText(group, x + 14f, baseline, groupPaint)
    }
    top += rows * rowHeight + 16f + 24f

    drawText(content.warning, 11f, Typeface.DEFAULT_BOLD, 16f)
    drawText(content.howToHeading, 13f, Typeface.DEFAULT_BOLD, 6f)
    drawText(content.howTo, 11f, Typeface.DEFAULT, 12f)
    if (top < pageHeight - margin) drawText(content.phishing, 10f, Typeface.DEFAULT, 0f)
}
