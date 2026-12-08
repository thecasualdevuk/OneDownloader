package io.github.thecasualdevuk.onedownloader.download

import android.content.Context

/** Thin wrapper so the ViewModel can start the service without holding an Activity context. */
class DownloadStarter(private val context: Context) {
    fun start(payload: DownloadPayload) = DownloadService.start(context, payload)
    fun cancel() = DownloadService.cancel(context)
}
