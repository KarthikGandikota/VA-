package com.example.va.perception

import com.example.va.device.DeviceController
import com.example.va.device.ScreenCapture
import java.io.File

class ScreenshotManager(
    private val device: DeviceController,
    private val historyLimit: Int = 12,
) {
    private val history = ArrayDeque<ScreenCapture>()

    suspend fun capture(): Result<ScreenCapture> {
        val result = device.captureScreen()
        result.getOrNull()?.let { capture ->
            history.addLast(capture)
            while (history.size > historyLimit) {
                val removed = history.removeFirst()
                runCatching { File(removed.path).delete() }
            }
        }
        return result
    }

    fun recent(): List<ScreenCapture> = history.toList()
}
