package com.example.va.device

/**
 * Platform-neutral device driver. Android Accessibility, host ADB, and a future
 * iOS driver implement this contract. The agent never talks to a backend
 * directly.
 */
interface DeviceDriver {
    val backendName: String
    val connected: Boolean

    suspend fun listDevices(): List<DeviceDescriptor>
    suspend fun selectDevice(deviceId: String): Result<Unit>
    suspend fun deviceInfo(): DeviceInfo
    suspend fun screenshot(): Result<ScreenCapture>
    suspend fun uiTree(): Result<UiTreeSnapshot>
    suspend fun launchApp(packageName: String?, appName: String?): Result<InstalledApp>
    suspend fun tap(x: Int, y: Int): Result<Unit>
    suspend fun longPress(x: Int, y: Int, durationMs: Long): Result<Unit>
    suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Result<Unit>
    suspend fun typeText(text: String): Result<Unit>
    suspend fun pressBack(): Result<Unit>
    suspend fun pressHome(): Result<Unit>
}

data class DeviceDescriptor(
    val id: String,
    val name: String,
    val connection: String,
    val state: String,
)

/**
 * Placeholder for a future Mac-hosted iOS driver using WebDriverAgent/XCUITest.
 * AccessibilityService does not exist on iOS; this type exists only so the
 * agent can depend on [DeviceDriver].
 */
class IosDriverUnavailable : DeviceDriver {
    override val backendName: String = "ios-webdriveragent"
    override val connected: Boolean = false

    private fun missing(): Result<Nothing> = Result.failure(
        UnsupportedOperationException(
            "iOS control requires a Mac host running WebDriverAgent/XCUITest. It is not implemented in this build.",
        ),
    )

    override suspend fun listDevices(): List<DeviceDescriptor> = emptyList()
    override suspend fun selectDevice(deviceId: String) = missing()
    override suspend fun deviceInfo(): DeviceInfo = DeviceInfo("Apple", "unavailable", 0, 0, 0, false, null)
    override suspend fun screenshot() = missing()
    override suspend fun uiTree() = missing()
    override suspend fun launchApp(packageName: String?, appName: String?) = missing()
    override suspend fun tap(x: Int, y: Int) = missing()
    override suspend fun longPress(x: Int, y: Int, durationMs: Long) = missing()
    override suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long) = missing()
    override suspend fun typeText(text: String) = missing()
    override suspend fun pressBack() = missing()
    override suspend fun pressHome() = missing()
}
