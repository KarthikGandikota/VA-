package com.example.va.device

data class InstalledApp(
    val label: String,
    val packageName: String,
)

data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val sdk: Int,
    val widthPx: Int,
    val heightPx: Int,
    val accessibilityEnabled: Boolean,
    val foregroundPackage: String?,
    val androidVersion: String = "",
    val densityDpi: Int = 0,
    val orientation: String = "unknown",
    val activityName: String? = null,
)

data class ScreenCapture(
    val path: String,
    val width: Int,
    val height: Int,
)

interface DeviceController {
    val accessibilityEnabled: Boolean

    fun listLaunchableApps(): List<InstalledApp>
    fun resolveApp(packageName: String?, appName: String?): InstalledApp?
    suspend fun openApplication(app: InstalledApp): Result<Unit>
    suspend fun closeApplication(): Result<Unit>
    suspend fun pressBack(): Result<Unit>
    suspend fun pressHome(): Result<Unit>
    suspend fun getUiTree(): Result<UiTreeSnapshot>
    suspend fun tapElement(elementId: String): Result<UiNode>
    suspend fun tapCoordinates(x: Int, y: Int): Result<Unit>
    suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Result<Unit>
    suspend fun scroll(direction: String): Result<Unit>
    suspend fun typeText(text: String, elementId: String?): Result<Unit>
    suspend fun captureScreen(): Result<ScreenCapture>
    fun deviceInfo(): DeviceInfo
    fun lastSnapshot(): UiTreeSnapshot?

    suspend fun longPress(x: Int, y: Int, durationMs: Long): Result<Unit> =
        Result.failure(UnsupportedOperationException("long_press is not supported by this controller."))

    suspend fun doubleTap(x: Int, y: Int): Result<Unit> =
        Result.failure(UnsupportedOperationException("double_tap is not supported by this controller."))

    suspend fun clearText(elementId: String?): Result<Unit> =
        Result.failure(UnsupportedOperationException("clear_text is not supported by this controller."))

    suspend fun pressEnter(): Result<Unit> =
        Result.failure(UnsupportedOperationException("press_enter is not supported by this controller."))

    fun currentActivity(): String? = lastSnapshot()?.activityName

    fun screenSize(): Pair<Int, Int> {
        val info = deviceInfo()
        return info.widthPx to info.heightPx
    }
}
