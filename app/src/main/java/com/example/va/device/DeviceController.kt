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
}
