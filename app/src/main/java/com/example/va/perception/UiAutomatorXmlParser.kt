package com.example.va.perception

import com.example.va.device.UiBounds
import com.example.va.device.UiNode
import com.example.va.device.UiTreeSnapshot

/**
 * Parses `uiautomator dump` XML into the same [UiTreeSnapshot] used by the
 * accessibility backend. Missing attributes stay empty; nothing is invented.
 */
object UiAutomatorXmlParser {
    private val NODE = Regex("<node\\b([^>]*)/?>")
    private val ATTR = Regex("([A-Za-z0-9_:-]+)=\"([^\"]*)\"")
    private val BOUNDS = Regex("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]")

    fun parse(xml: String, capturedAtMs: Long = System.currentTimeMillis()): UiTreeSnapshot {
        val nodes = mutableListOf<UiNode>()
        var packageName = ""
        NODE.findAll(xml).forEach { match ->
            val attrs = ATTR.findAll(match.groupValues[1]).associate { it.groupValues[1] to unescape(it.groupValues[2]) }
            val pkg = attrs["package"].orEmpty()
            if (packageName.isBlank() && pkg.isNotBlank()) packageName = pkg
            val text = attrs["text"].orEmpty()
            val desc = attrs["content-desc"].orEmpty()
            val viewId = attrs["resource-id"].orEmpty()
            val clickable = attrs["clickable"].toBooleanFlag()
            val editable = attrs["class"].orEmpty().contains("EditText") || attrs["password"].toBooleanFlag()
            val scrollable = attrs["scrollable"].toBooleanFlag()
            val visible = attrs["visible-to-user"]?.let { it.toBooleanFlag() } ?: true
            val interesting = visible && (clickable || editable || scrollable || text.isNotBlank() || desc.isNotBlank())
            if (!interesting) return@forEach
            val bounds = parseBounds(attrs["bounds"].orEmpty())
            nodes += UiNode(
                id = "n${nodes.size}",
                text = text,
                contentDescription = desc,
                viewId = viewId,
                className = attrs["class"].orEmpty(),
                packageName = pkg,
                clickable = clickable,
                editable = editable,
                scrollable = scrollable,
                focused = attrs["focused"].toBooleanFlag(),
                enabled = attrs["enabled"]?.let { it.toBooleanFlag() } ?: true,
                bounds = bounds,
                selected = attrs["selected"].toBooleanFlag(),
                visible = visible,
                parentId = null,
            )
        }
        return UiTreeSnapshot(packageName = packageName, nodes = nodes, capturedAtMs = capturedAtMs)
    }

    private fun parseBounds(raw: String): UiBounds {
        val match = BOUNDS.find(raw) ?: return UiBounds(0, 0, 0, 0)
        return UiBounds(
            left = match.groupValues[1].toInt(),
            top = match.groupValues[2].toInt(),
            right = match.groupValues[3].toInt(),
            bottom = match.groupValues[4].toInt(),
        )
    }

    private fun unescape(value: String): String {
        return value.replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&apos;", "'")
    }

    private fun String?.toBooleanFlag(): Boolean = this.equals("true", ignoreCase = true)
}
