package com.example.va.device

/**
 * On-device driver. It can only control the phone VA is installed on, and only
 * after the user enables the VA accessibility service.
 */
class AccessibilityDeviceDriver(
    private val controller: DeviceController,
) : DeviceDriver {
    override val backendName: String = "accessibility"
    override val connected: Boolean
        get() = true

    override suspend fun listDevices(): List<DeviceDescriptor> {
        val info = controller.deviceInfo()
        return listOf(
            DeviceDescriptor(
                id = "local",
                name = "${info.manufacturer} ${info.model}".trim(),
                connection = "on-device",
                state = if (controller.accessibilityEnabled) "ready" else "accessibility-disabled",
            ),
        )
    }

    override suspend fun selectDevice(deviceId: String): Result<Unit> {
        return if (deviceId == "local" || deviceId.isBlank()) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalArgumentException("On-device VA can only control this phone."))
        }
    }

    override suspend fun deviceInfo(): DeviceInfo = controller.deviceInfo()
    override suspend fun screenshot(): Result<ScreenCapture> = controller.captureScreen()
    override suspend fun uiTree(): Result<UiTreeSnapshot> = controller.getUiTree()

    override suspend fun launchApp(packageName: String?, appName: String?): Result<InstalledApp> {
        val app = controller.resolveApp(packageName, appName)
            ?: return Result.failure(IllegalArgumentException("Could not resolve the requested app."))
        return controller.openApplication(app).map { app }
    }

    override suspend fun tap(x: Int, y: Int) = controller.tapCoordinates(x, y)
    override suspend fun longPress(x: Int, y: Int, durationMs: Long) = controller.longPress(x, y, durationMs)
    override suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long) =
        controller.swipe(startX, startY, endX, endY, durationMs)
    override suspend fun typeText(text: String) = controller.typeText(text, null)
    override suspend fun pressBack() = controller.pressBack()
    override suspend fun pressHome() = controller.pressHome()
}
