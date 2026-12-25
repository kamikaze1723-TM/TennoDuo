package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.tr
import android.accessibilityservice.AccessibilityService
import android.content.*
import android.graphics.Bitmap
import android.view.Display
import androidx.core.content.FileProvider
import io.github.xiaomibutton.remapper.backscreen.core.PhoneLock
import io.github.xiaomibutton.remapper.runtime.ButtonAccessibilityService
import java.io.File
import kotlinx.coroutines.*

internal object FrontCapture {
    fun request(): String {
        val service =
            ButtonAccessibilityService.connected
                ?: error(tr("Activez le service d’accessibilité facultatif de l’app"))
        check(!PhoneLock.isLocked(service)) { tr("Déverrouillez le téléphone avant la capture") }
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            service.mainExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onFailure(errorCode: Int) {
                    android.widget.Toast.makeText(
                            service,
                            tr("Capture d’écran indisponible ({0})", errorCode),
                            android.widget.Toast.LENGTH_SHORT,
                        )
                        .show()
                }

                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val bitmap =
                        try {
                            Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        } finally {
                            buffer.close()
                        } ?: return
                    CoroutineScope(Dispatchers.Main.immediate).launch {
                        runCatching {
                            val target =
                                withContext(Dispatchers.IO) {
                                    val folder =
                                        File(service.cacheDir, "rear_crop").apply { mkdirs() }
                                    folder
                                        .listFiles()
                                        ?.filter {
                                            it.lastModified() < System.currentTimeMillis() - 3600000
                                        }
                                        ?.forEach { it.delete() }
                                    File.createTempFile("capture-", ".png", folder).also { file ->
                                        file.outputStream().use {
                                            check(
                                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it),
                                            )
                                        }
                                    }
                                }
                            if (PhoneLock.isLocked(service)) {
                                target.delete()
                                return@runCatching
                            }
                            val uri =
                                FileProvider.getUriForFile(
                                    service,
                                    service.packageName + ".rear-pins",
                                    target,
                                )
                            service.startActivity(
                                Intent(service, PinActivity::class.java)
                                    .setAction(Intent.ACTION_SEND)
                                    .setType("image/png")
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .apply { clipData = ClipData.newRawUri(tr("Recadrage d’écran"), uri) }
                                    .addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                    ),
                            )
                        }
                            .onFailure {
                                android.widget.Toast.makeText(
                                        service,
                                        tr("Impossible d’ouvrir l’éditeur de recadrage"),
                                        android.widget.Toast.LENGTH_SHORT,
                                    )
                                    .show()
                            }
                        bitmap.recycle()
                    }
                }
            },
        )
        return tr("Choisissez la zone à épingler")
    }
}
