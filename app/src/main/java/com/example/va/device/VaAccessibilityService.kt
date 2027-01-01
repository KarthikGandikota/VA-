package com.example.va.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

class VaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastPackageName = event.packageName?.toString()
            lastClassName = event.className?.toString()
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun dumpTree(maxNodes: Int = 140): UiTreeSnapshot {
        val root = rootInActiveWindow ?: return UiTreeSnapshot(
            packageName = lastPackageName.orEmpty(),
            nodes = emptyList(),
            activityName = lastClassName,
        )
        return try {
            val nodes = mutableListOf<UiNode>()
            walk(root, nodes, maxNodes, parentId = null)
            UiTreeSnapshot(
                packageName = root.packageName?.toString().orEmpty().ifBlank { lastPackageName.orEmpty() },
                nodes = nodes,
                activityName = lastClassName,
            )
        } finally {
            recycleQuietly(root)
        }
    }

    fun clickElement(target: UiNode): Boolean {
        val node = findLiveNode(target) ?: return tap(target.bounds.centerX, target.bounds.centerY)
        return try {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                true
            } else {
                val parentClick = clickClickableParent(node)
                parentClick || tap(target.bounds.centerX, target.bounds.centerY)
            }
        } finally {
            recycleQuietly(node)
        }
    }

    fun setText(target: UiNode?, text: String): Boolean {
        val node = when {
            target != null -> findLiveNode(target)
            else -> findFocusedEditable()
        } ?: return false
        return try {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            recycleQuietly(node)
        }
    }

    fun clearText(target: UiNode?): Boolean = setText(target, "")

    fun pressImeEnter(): Boolean {
        val node = findFocusedEditable() ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= 30) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            } else {
                false
            }
        } finally {
            recycleQuietly(node)
        }
    }

    fun scrollForward(direction: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val scrollable = findScrollable(root)
            if (scrollable != null) {
                try {
                    val action = when (direction.lowercase()) {
                        "up", "left" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        else -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    }
                    if (scrollable.performAction(action)) return true
                } finally {
                    if (scrollable !== root) recycleQuietly(scrollable)
                }
            }
            swipeDirection(direction)
        } finally {
            recycleQuietly(root)
        }
    }

    fun tap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun longPress(x: Int, y: Int, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(400L, 2_000L))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun doubleTap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val first = GestureDescription.StrokeDescription(path, 0, 50)
        val second = GestureDescription.StrokeDescription(path, 120, 50)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(first).addStroke(second).build(),
            null,
            null,
        )
    }

    fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Boolean {
        val path = Path().apply {
            moveTo(startX.toFloat(), startY.toFloat())
            lineTo(endX.toFloat(), endY.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(80L, 1_500L))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun globalBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun globalHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    suspend fun capturePng(output: File): ScreenCapture {
        if (Build.VERSION.SDK_INT < 30) {
            error("Screenshots require Android 11 or newer.")
        }
        val bitmap = takeScreenshotBitmap()
        try {
            output.parentFile?.mkdirs()
            FileOutputStream(output).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, stream)
            }
            return ScreenCapture(path = output.absolutePath, width = bitmap.width, height = bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun takeScreenshotBitmap(): Bitmap = suspendCancellableCoroutine { continuation ->
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            screenshotExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hardware = Bitmap.wrapHardwareBuffer(
                            screenshot.hardwareBuffer,
                            screenshot.colorSpace,
                        )
                        screenshot.hardwareBuffer.close()
                        if (hardware == null) {
                            continuation.resumeWithException(IllegalStateException("Could not read the screenshot buffer."))
                            return
                        }
                        val software = hardware.copy(Bitmap.Config.ARGB_8888, false)
                        hardware.recycle()
                        if (software == null) {
                            continuation.resumeWithException(IllegalStateException("Could not copy the screenshot."))
                        } else {
                            continuation.resume(software)
                        }
                    } catch (error: Throwable) {
                        continuation.resumeWithException(error)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    continuation.resumeWithException(
                        IllegalStateException("Screenshot failed with code $errorCode."),
                    )
                }
            },
        )
    }

    private fun walk(node: AccessibilityNodeInfo, out: MutableList<UiNode>, maxNodes: Int, parentId: String?) {
        if (out.size >= maxNodes) return
        val interesting = node.isVisibleToUser && (
            node.isClickable ||
                node.isEditable ||
                node.isScrollable ||
                !node.text.isNullOrBlank() ||
                !node.contentDescription.isNullOrBlank()
            )
        var nextParent = parentId
        if (interesting) {
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            val id = "n${out.size}"
            out += UiNode(
                id = id,
                text = node.text?.toString().orEmpty(),
                contentDescription = node.contentDescription?.toString().orEmpty(),
                viewId = node.viewIdResourceName.orEmpty(),
                className = node.className?.toString().orEmpty(),
                packageName = node.packageName?.toString().orEmpty(),
                clickable = node.isClickable,
                editable = node.isEditable,
                scrollable = node.isScrollable,
                focused = node.isFocused,
                enabled = node.isEnabled,
                bounds = UiBounds(rect.left, rect.top, rect.right, rect.bottom),
                selected = node.isSelected,
                visible = node.isVisibleToUser,
                parentId = parentId,
            )
            nextParent = id
        }
        for (index in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            val child = node.getChild(index) ?: continue
            try {
                walk(child, out, maxNodes, nextParent)
            } finally {
                recycleQuietly(child)
            }
        }
    }

    private fun findLiveNode(target: UiNode): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val match = findMatch(root, target)
        if (match !== root) recycleQuietly(root)
        return match
    }

    private fun findMatch(node: AccessibilityNodeInfo, target: UiNode): AccessibilityNodeInfo? {
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        val sameViewId = target.viewId.isNotBlank() && node.viewIdResourceName == target.viewId
        val sameText = target.text.isNotBlank() && node.text?.toString() == target.text
        val sameDesc = target.contentDescription.isNotBlank() &&
            node.contentDescription?.toString() == target.contentDescription
        val sameBounds = rect.left == target.bounds.left &&
            rect.top == target.bounds.top &&
            rect.right == target.bounds.right &&
            rect.bottom == target.bounds.bottom
        if ((sameViewId || sameText || sameDesc) && sameBounds) {
            return AccessibilityNodeInfo.obtain(node)
        }
        if (sameBounds && (node.isClickable || node.isEditable)) {
            return AccessibilityNodeInfo.obtain(node)
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = findMatch(child, target)
            recycleQuietly(child)
            if (found != null) return found
        }
        return null
    }

    private fun findFocusedEditable(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        recycleQuietly(root)
        if (focused != null && focused.isEditable) return focused
        focused?.let { recycleQuietly(it) }
        val tree = dumpTree()
        val editable = tree.nodes.firstOrNull { it.editable && it.focused }
            ?: tree.nodes.firstOrNull { it.editable }
            ?: return null
        return findLiveNode(editable)
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return AccessibilityNodeInfo.obtain(node)
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = findScrollable(child)
            recycleQuietly(child)
            if (found != null) return found
        }
        return null
    }

    private fun clickClickableParent(node: AccessibilityNodeInfo): Boolean {
        var parent = node.parent
        while (parent != null) {
            val current = parent
            parent = current.parent
            val clicked = current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            recycleQuietly(current)
            if (clicked) {
                parent?.let { recycleQuietly(it) }
                return true
            }
        }
        return false
    }

    private fun swipeDirection(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val midX = metrics.widthPixels / 2
        val midY = metrics.heightPixels / 2
        val dx = (metrics.widthPixels * 0.35f).toInt()
        val dy = (metrics.heightPixels * 0.35f).toInt()
        return when (direction.lowercase()) {
            "up" -> swipe(midX, midY - dy, midX, midY + dy, 280)
            "left" -> swipe(midX - dx, midY, midX + dx, midY, 280)
            "right" -> swipe(midX + dx, midY, midX - dx, midY, 280)
            else -> swipe(midX, midY + dy, midX, midY - dy, 280)
        }
    }

    private fun recycleQuietly(node: AccessibilityNodeInfo) {
        runCatching { node.recycle() }
    }

    companion object {
        @Volatile
        var instance: VaAccessibilityService? = null
            private set

        @Volatile
        var lastPackageName: String? = null
            private set

        @Volatile
        var lastClassName: String? = null
            private set

        val isEnabled: Boolean
            get() = instance != null

        private val screenshotExecutor = Executors.newSingleThreadExecutor()
    }
}
