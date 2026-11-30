/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.Toast
import org.epicormick.browser.engine.BrowserTab
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

private fun toast(context: Context, message: String) {
    Handler(Looper.getMainLooper()).post { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
}

/** The host of [url] without a leading "www.", or "page" when there is none. */
fun hostForFileName(url: String): String =
    runCatching { java.net.URI(url).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: "page"

/** Saves the page as `page-YYYYMMDD_HHmmss-domain.pdf` in the download folder. */
fun savePagePdf(context: Context, tab: BrowserTab, url: String, folder: String?) {
    val name = "page-" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) +
        "-" + hostForFileName(url) + ".pdf"
    toast(context, "Saving PDF\u2026")
    tab.saveAsPdf { stream ->
        if (stream == null) { toast(context, "Save as PDF failed"); return@saveAsPdf }
        Thread {
            try {
                val file = AndroidDownloadSink(context).create(name, "application/pdf", folder)
                try {
                    stream.use { it.copyTo(file.output) }
                    file.commit()
                    toast(context, "Saved ${file.name}")
                } catch (e: Exception) { file.abort(); throw e }
            } catch (e: Exception) { toast(context, "Save as PDF failed: ${e.message}") }
        }.start()
    }
}

/** Prints the page: renders it as a PDF, then hands that to Android's print dialog (printers, or "Save as PDF"). */
fun printPage(context: Context, tab: BrowserTab, url: String, title: String) {
    val manager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
    if (manager == null) { toast(context, "Printing is not available"); return }
    val jobName = title.ifBlank { hostForFileName(url) }
    tab.saveAsPdf { stream ->
        if (stream == null) { toast(context, "Print failed"); return@saveAsPdf }
        Thread {
            try {
                val temp = File.createTempFile("print-", ".pdf", context.cacheDir)
                stream.use { input -> FileOutputStream(temp).use { input.copyTo(it) } }
                Handler(Looper.getMainLooper()).post {
                    manager.print(jobName, PdfAdapter(temp, jobName), null)
                }
            } catch (e: Exception) { toast(context, "Print failed: ${e.message}") }
        }.start()
    }
}

private class PdfAdapter(private val file: File, private val name: String) : PrintDocumentAdapter() {
    override fun onLayout(
        old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?,
        callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (cancel?.isCanceled == true) { callback.onLayoutCancelled(); return }
        callback.onLayoutFinished(
            PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(),
            true,
        )
    }

    override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
        try {
            FileInputStream(file).use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            callback.onWriteFailed(e.message)
        }
    }

    override fun onFinish() { file.delete() }
}
