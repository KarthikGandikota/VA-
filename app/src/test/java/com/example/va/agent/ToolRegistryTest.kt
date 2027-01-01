package com.example.va.agent

import com.example.va.device.DeviceController
import com.example.va.device.DeviceInfo
import com.example.va.device.InstalledApp
import com.example.va.device.InstalledApps
import com.example.va.device.ScreenCapture
import com.example.va.device.UiTreeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {
    private val registry = ToolRegistry(DeviceTools.all(FakeDeviceController()))

    @Test
    fun registersRoadmapTools() {
        val expected = setOf(
            "launch_app",
            "close_app",
            "open_application",
            "close_application",
            "open_app",
            "get_screen",
            "get_ui_tree",
            "observe_screen",
            "find_element",
            "tap_element",
            "tap_coordinates",
            "long_press",
            "double_tap",
            "swipe",
            "scroll",
            "type_text",
            "clear_text",
            "press_enter",
            "press_back",
            "press_home",
            "wait_for_element",
            "wait_for_screen",
            "get_device_info",
            "get_installed_apps",
            "get_connected_devices",
            "get_current_activity",
            "get_task_status",
            "cancel_task",
        )
        assertEquals(expected, registry.names)
    }

    @Test
    fun rejectsUnknownToolAndMissingArgs() {
        assertNotNull(registry.validate(ToolCall("run_shell", mapOf("command" to "ls"))))
        assertNotNull(registry.validate(ToolCall("tap_element")))
        assertNull(registry.validate(ToolCall("press_home")))
        assertNull(registry.validate(ToolCall("tap_coordinates", mapOf("x" to 10, "y" to 20))))
    }

    @Test
    fun rejectsOutOfRangeCoordinatesAndBadPackages() {
        val tap = registry.validate(ToolCall("tap_coordinates", mapOf("x" to -1, "y" to 4)))
        assertNotNull(tap)
        val open = registry.validate(ToolCall("open_application", mapOf("package_name" to "not a package")))
        assertNotNull(open)
        assertTrue(open!!.error!!.contains("package_name"))
    }
}

internal class FakeDeviceController : DeviceController {
    override val accessibilityEnabled: Boolean = true
    override fun listLaunchableApps(): List<InstalledApp> = listOf(
        InstalledApp("YouTube", "com.google.android.youtube"),
        InstalledApp("Settings", "com.android.settings"),
        InstalledApp("Calculator", "com.google.android.calculator"),
        InstalledApp("Chrome", "com.android.chrome"),
    )
    override fun resolveApp(packageName: String?, appName: String?): InstalledApp? {
        return InstalledApps.resolve(listLaunchableApps(), packageName, appName)
    }
    override suspend fun openApplication(app: InstalledApp) = Result.success(Unit)
    override suspend fun closeApplication() = Result.success(Unit)
    override suspend fun pressBack() = Result.success(Unit)
    override suspend fun pressHome() = Result.success(Unit)
    override suspend fun getUiTree() = Result.success(UiTreeSnapshot("com.example", emptyList()))
    override suspend fun tapElement(elementId: String) = Result.failure<com.example.va.device.UiNode>(
        IllegalStateException("unused"),
    )
    override suspend fun tapCoordinates(x: Int, y: Int) = Result.success(Unit)
    override suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long) =
        Result.success(Unit)
    override suspend fun scroll(direction: String) = Result.success(Unit)
    override suspend fun typeText(text: String, elementId: String?) = Result.success(Unit)
    override suspend fun captureScreen() = Result.success(ScreenCapture("/tmp/screen.png", 10, 10))
    override fun deviceInfo() = DeviceInfo("Test", "Phone", 34, 1080, 1920, true, "com.example")
    override fun lastSnapshot(): UiTreeSnapshot? = null
}
