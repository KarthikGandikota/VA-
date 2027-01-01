package com.example.va.device

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class AndroidDeviceController(
    private val context: Context,
) : DeviceController {

    @Volatile
    private var snapshot: UiTreeSnapshot? = null

    override val accessibilityEnabled: Boolean
        get() = VaAccessibilityService.isEnabled

    override fun listLaunchableApps(): List<InstalledApp> = InstalledApps.listLaunchable(context)

    override fun resolveApp(packageName: String?, appName: String?): InstalledApp? {
        return InstalledApps.resolve(listLaunchableApps(), packageName, appName)
    }

    override suspend fun openApplication(app: InstalledApp): Result<Unit> = withContext(Dispatchers.Main) {
        val launch = context.packageManager.getLaunchIntentForPackage(app.packageName)
            ?: return@withContext Result.failure(IllegalStateException("No launch intent for ${app.packageName}."))
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return@withContext runCatching {
            context.startActivity(launch)
            delay(700)
        }
    }

    override suspend fun closeApplication(): Result<Unit> = pressHome()

    override suspend fun pressBack(): Result<Unit> = accessibilityAction("back") { service ->
        if (!service.globalBack()) error("Back action was rejected.")
    }

    override suspend fun pressHome(): Result<Unit> {
        val viaService = accessibilityAction("home") { service ->
            if (!service.globalHome()) error("Home action was rejected.")
        }
        if (viaService.isSuccess) return viaService
        return withContext(Dispatchers.Main) {
            runCatching {
                val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(home)
            }
        }
    }

    override suspend fun getUiTree(): Result<UiTreeSnapshot> = withContext(Dispatchers.Main) {
        val service = VaAccessibilityService.instance
            ?: return@withContext Result.failure(accessibilityMissing())
        runCatching {
            service.dumpTree().also { snapshot = it }
        }
    }

    override suspend fun tapElement(elementId: String): Result<UiNode> = withContext(Dispatchers.Main) {
        val service = VaAccessibilityService.instance
            ?: return@withContext Result.failure(accessibilityMissing())
        val current = snapshot ?: service.dumpTree().also { snapshot = it }
        val node = current.findById(elementId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown element_id '$elementId'. Observe the UI tree first."))
        if (!node.enabled) {
            return@withContext Result.failure(IllegalStateException("Element $elementId is disabled."))
        }
        if (!service.clickElement(node)) {
            return@withContext Result.failure(IllegalStateException("Could not tap ${node.label.ifBlank { elementId }}."))
        }
        delay(350)
        snapshot = service.dumpTree()
        Result.success(node)
    }

    override suspend fun tapCoordinates(x: Int, y: Int): Result<Unit> = gesture("tap") { service ->
        if (!insideScreen(x, y)) error("Coordinates ($x, $y) are outside the current screen.")
        if (!service.tap(x, y)) error("Tap gesture was rejected.")
    }

    override suspend fun longPress(x: Int, y: Int, durationMs: Long): Result<Unit> = gesture("long_press") { service ->
        if (!insideScreen(x, y)) error("Coordinates ($x, $y) are outside the current screen.")
        if (!service.longPress(x, y, durationMs)) error("Long press was rejected.")
    }

    override suspend fun doubleTap(x: Int, y: Int): Result<Unit> = gesture("double_tap") { service ->
        if (!insideScreen(x, y)) error("Coordinates ($x, $y) are outside the current screen.")
        if (!service.doubleTap(x, y)) error("Double tap was rejected.")
    }

    override suspend fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long,
    ): Result<Unit> = gesture("swipe") { service ->
        if (!insideScreen(startX, startY) || !insideScreen(endX, endY)) {
            error("Swipe coordinates are outside the current screen.")
        }
        if (!service.swipe(startX, startY, endX, endY, durationMs)) {
            error("Swipe gesture was rejected.")
        }
    }

    override suspend fun scroll(direction: String): Result<Unit> = gesture("scroll") { service ->
        if (!service.scrollForward(direction)) error("Scroll was rejected.")
    }

    override suspend fun typeText(text: String, elementId: String?): Result<Unit> = withContext(Dispatchers.Main) {
        val service = VaAccessibilityService.instance
            ?: return@withContext Result.failure(accessibilityMissing())
        val target = elementId?.let { id ->
            val current = snapshot ?: service.dumpTree().also { snapshot = it }
            current.findById(id)
                ?: return@withContext Result.failure(IllegalArgumentException("Unknown element_id '$id'."))
        }
        if (!service.setText(target, text)) {
            return@withContext Result.failure(IllegalStateException("Could not type into the target field."))
        }
        delay(250)
        snapshot = service.dumpTree()
        Result.success(Unit)
    }

    override suspend fun clearText(elementId: String?): Result<Unit> = withContext(Dispatchers.Main) {
        val service = VaAccessibilityService.instance
            ?: return@withContext Result.failure(accessibilityMissing())
        val target = elementId?.let { id ->
            val current = snapshot ?: service.dumpTree().also { snapshot = it }
            current.findById(id)
                ?: return@withContext Result.failure(IllegalArgumentException("Unknown element_id '$id'."))
        }
        if (!service.clearText(target)) {
            return@withContext Result.failure(IllegalStateException("Could not clear the target field."))
        }
        delay(200)
        snapshot = service.dumpTree()
        Result.success(Unit)
    }

    override suspend fun pressEnter(): Result<Unit> = withContext(Dispatchers.Main) {
        val service = VaAccessibilityService.instance
            ?: return@withContext Result.failure(accessibilityMissing())
        if (service.pressImeEnter()) {
            delay(300)
            snapshot = service.dumpTree()
            return@withContext Result.success(Unit)
        }
        val tree = snapshot ?: service.dumpTree().also { snapshot = it }
        val search = tree.nodes.firstOrNull {
            it.clickable && (
                it.label.equals("Search", true) ||
                    it.label.equals("Go", true) ||
                    it.contentDescription.contains("search", true)
                )
        }
        if (search != null && service.clickElement(search)) {
            delay(400)
            snapshot = service.dumpTree()
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("Could not submit the current field. No IME enter action or Search control was available."))
        }
    }

    override suspend fun captureScreen(): Result<ScreenCapture> {
        val service = VaAccessibilityService.instance
            ?: return Result.failure(accessibilityMissing())
        val file = File(context.cacheDir, "agent/screen-${System.currentTimeMillis()}.png")
        return runCatching { service.capturePng(file) }
    }

    override fun deviceInfo(): DeviceInfo {
        val metrics = context.resources.displayMetrics
        val orientation = when (context.resources.configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> "landscape"
            Configuration.ORIENTATION_PORTRAIT -> "portrait"
            else -> "unknown"
        }
        return DeviceInfo(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            sdk = Build.VERSION.SDK_INT,
            widthPx = metrics.widthPixels,
            heightPx = metrics.heightPixels,
            accessibilityEnabled = accessibilityEnabled,
            foregroundPackage = snapshot?.packageName ?: VaAccessibilityService.lastPackageName,
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            densityDpi = metrics.densityDpi,
            orientation = orientation,
            activityName = snapshot?.activityName ?: VaAccessibilityService.lastClassName,
        )
    }

    override fun lastSnapshot(): UiTreeSnapshot? = snapshot

    override fun currentActivity(): String? =
        snapshot?.activityName ?: VaAccessibilityService.lastClassName

    private suspend fun gesture(
        label: String,
        block: (VaAccessibilityService) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.Main) {
        val service = VaAccessibilityService.instance
            ?: return@withContext Result.failure(accessibilityMissing())
        runCatching {
            block(service)
            delay(300)
            snapshot = service.dumpTree()
        }.recoverCatching { error ->
            throw IllegalStateException("$label failed: ${error.message}", error)
        }
    }

    private suspend fun accessibilityAction(
        label: String,
        block: (VaAccessibilityService) -> Unit,
    ): Result<Unit> = gesture(label, block)

    private fun insideScreen(x: Int, y: Int): Boolean {
        val metrics = context.resources.displayMetrics
        return x in 0 until metrics.widthPixels && y in 0 until metrics.heightPixels
    }

    private fun accessibilityMissing(): IllegalStateException {
        return IllegalStateException(
            "Enable VA in Android Accessibility settings to read the screen and perform taps.",
        )
    }
}
