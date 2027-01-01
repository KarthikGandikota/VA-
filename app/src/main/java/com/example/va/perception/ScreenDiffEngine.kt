package com.example.va.perception

import com.example.va.device.UiTreeSnapshot

data class ScreenDiff(
    val packageChanged: Boolean,
    val nodeCountDelta: Int,
    val addedLabels: List<String>,
    val removedLabels: List<String>,
    val changed: Boolean,
)

object ScreenDiffEngine {
    fun diff(before: UiTreeSnapshot?, after: UiTreeSnapshot?): ScreenDiff {
        if (before == null || after == null) {
            return ScreenDiff(
                packageChanged = before?.packageName != after?.packageName,
                nodeCountDelta = (after?.nodes?.size ?: 0) - (before?.nodes?.size ?: 0),
                addedLabels = after?.nodes?.map { it.label }?.filter { it.isNotBlank() }.orEmpty(),
                removedLabels = emptyList(),
                changed = before != after,
            )
        }
        val beforeLabels = before.nodes.map { signature(it.label, it.viewId, it.bounds.left, it.bounds.top) }.toSet()
        val afterLabels = after.nodes.map { signature(it.label, it.viewId, it.bounds.left, it.bounds.top) }.toSet()
        val added = (afterLabels - beforeLabels).map { it.substringBefore('|') }.filter { it.isNotBlank() }.distinct()
        val removed = (beforeLabels - afterLabels).map { it.substringBefore('|') }.filter { it.isNotBlank() }.distinct()
        val packageChanged = before.packageName != after.packageName
        return ScreenDiff(
            packageChanged = packageChanged,
            nodeCountDelta = after.nodes.size - before.nodes.size,
            addedLabels = added.take(12),
            removedLabels = removed.take(12),
            changed = packageChanged || added.isNotEmpty() || removed.isNotEmpty() ||
                before.nodes.size != after.nodes.size,
        )
    }

    private fun signature(label: String, viewId: String, left: Int, top: Int): String {
        return "${label}|${viewId}|$left|$top"
    }
}
