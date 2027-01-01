package com.example.va.device

data class UiBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)

    fun overlaps(other: UiBounds): Boolean {
        return left < other.right && right > other.left && top < other.bottom && bottom > other.top
    }
}

data class UiNode(
    val id: String,
    val text: String,
    val contentDescription: String,
    val viewId: String,
    val className: String,
    val packageName: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val focused: Boolean,
    val enabled: Boolean,
    val bounds: UiBounds,
    val selected: Boolean = false,
    val visible: Boolean = true,
    val parentId: String? = null,
) {
    val label: String
        get() = text.ifBlank { contentDescription }.ifBlank { viewId.substringAfterLast('/') }

    fun matches(
        textQuery: String? = null,
        descriptionQuery: String? = null,
        viewIdQuery: String? = null,
        clickableOnly: Boolean = false,
        editableOnly: Boolean = false,
    ): Boolean {
        if (clickableOnly && !clickable) return false
        if (editableOnly && !editable) return false
        if (!textQuery.isNullOrBlank()) {
            val needle = textQuery.trim()
            val haystacks = listOf(text, contentDescription, viewId.substringAfterLast('/'))
            if (haystacks.none { it.contains(needle, ignoreCase = true) }) return false
        }
        if (!descriptionQuery.isNullOrBlank() &&
            !contentDescription.contains(descriptionQuery.trim(), ignoreCase = true)
        ) {
            return false
        }
        if (!viewIdQuery.isNullOrBlank() &&
            !viewId.contains(viewIdQuery.trim(), ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    fun compactLine(): String {
        val flags = buildList {
            if (clickable) add("clickable")
            if (editable) add("editable")
            if (scrollable) add("scrollable")
            if (focused) add("focused")
            if (selected) add("selected")
            if (!enabled) add("disabled")
        }.joinToString(",")
        val kind = className.substringAfterLast('.').ifBlank { "View" }
        val shown = label.ifBlank { "-" }.take(80)
        return "$id [$kind] \"$shown\" $flags bounds=${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"
    }
}

data class UiTreeSnapshot(
    val packageName: String,
    val nodes: List<UiNode>,
    val capturedAtMs: Long = System.currentTimeMillis(),
    val activityName: String? = null,
) {
    fun compactText(limit: Int = 40): String {
        if (nodes.isEmpty()) return "(empty UI tree for $packageName)"
        return buildString {
            append("package=").append(packageName)
            activityName?.let { append(" activity=").append(it) }
            append('\n')
            nodes.take(limit).forEach { append(it.compactLine()).append('\n') }
            if (nodes.size > limit) append("… ${nodes.size - limit} more nodes")
        }.trim()
    }

    fun findById(id: String): UiNode? = nodes.firstOrNull { it.id == id }

    fun find(
        text: String? = null,
        contentDescription: String? = null,
        viewId: String? = null,
        clickable: Boolean? = null,
        editable: Boolean? = null,
    ): List<UiNode> {
        return nodes.filter { node ->
            node.matches(
                textQuery = text,
                descriptionQuery = contentDescription,
                viewIdQuery = viewId,
                clickableOnly = clickable == true,
                editableOnly = editable == true,
            )
        }
    }
}
