package com.example.va.perception

import com.example.va.device.UiTreeSnapshot

data class ScreenClassification(
    val packageName: String,
    val kind: String,
    val hasDialog: Boolean,
    val hasKeyboard: Boolean,
    val isLoading: Boolean,
    val inputFields: Int,
    val buttons: Int,
    val scrollableRegions: Int,
)

object ScreenClassifier {
    fun classify(tree: UiTreeSnapshot): ScreenClassification {
        val labels = tree.nodes.joinToString(" ") { it.label.lowercase() }
        val classes = tree.nodes.joinToString(" ") { it.className.lowercase() }
        val hasDialog = tree.nodes.any {
            it.className.contains("Dialog", ignoreCase = true) ||
                it.label.equals("Allow", true) ||
                it.label.equals("Deny", true) ||
                it.label.contains("permission", true)
        } || labels.contains("while using the app")
        val hasKeyboard = classes.contains("keyboard") ||
            tree.nodes.any { it.viewId.contains("keyboard", true) } ||
            tree.packageName.contains("inputmethod", true)
        val isLoading = labels.contains("loading") ||
            labels.contains("please wait") ||
            classes.contains("progress")
        val kind = when {
            hasDialog -> "dialog"
            isLoading -> "loading"
            tree.nodes.any { it.editable } && labels.contains("search") -> "search"
            tree.nodes.count { it.editable } > 0 -> "form"
            tree.nodes.any { it.scrollable } -> "list"
            else -> "screen"
        }
        return ScreenClassification(
            packageName = tree.packageName,
            kind = kind,
            hasDialog = hasDialog,
            hasKeyboard = hasKeyboard,
            isLoading = isLoading,
            inputFields = tree.nodes.count { it.editable },
            buttons = tree.nodes.count { it.clickable },
            scrollableRegions = tree.nodes.count { it.scrollable },
        )
    }
}
