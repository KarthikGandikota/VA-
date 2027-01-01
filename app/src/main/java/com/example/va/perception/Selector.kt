package com.example.va.perception

import com.example.va.device.UiNode
import com.example.va.device.UiTreeSnapshot

data class Selector(
    val text: String? = null,
    val contentDescription: String? = null,
    val viewId: String? = null,
    val className: String? = null,
    val clickable: Boolean? = null,
    val editable: Boolean? = null,
    val elementId: String? = null,
) {
    fun isEmpty(): Boolean {
        return text.isNullOrBlank() &&
            contentDescription.isNullOrBlank() &&
            viewId.isNullOrBlank() &&
            className.isNullOrBlank() &&
            elementId.isNullOrBlank() &&
            clickable == null &&
            editable == null
    }
}

data class RankedMatch(
    val node: UiNode,
    val score: Int,
    val reason: String,
)

object SelectorEngine {
    fun find(tree: UiTreeSnapshot, selector: Selector): List<RankedMatch> {
        if (!selector.elementId.isNullOrBlank()) {
            val node = tree.findById(selector.elementId) ?: return emptyList()
            return listOf(RankedMatch(node, 100, "element_id"))
        }
        return tree.nodes.mapNotNull { node -> score(node, selector) }
            .sortedWith(
                compareByDescending<RankedMatch> { it.score }
                    .thenBy { it.node.bounds.width * it.node.bounds.height }
                    .thenBy { it.node.bounds.top },
            )
    }

    fun best(tree: UiTreeSnapshot, selector: Selector): RankedMatch? = find(tree, selector).firstOrNull()

    private fun score(node: UiNode, selector: Selector): RankedMatch? {
        if (selector.clickable == true && !node.clickable) return null
        if (selector.editable == true && !node.editable) return null
        var score = 0
        val reasons = mutableListOf<String>()
        selector.viewId?.takeIf { it.isNotBlank() }?.let { query ->
            if (!node.viewId.contains(query, ignoreCase = true)) return null
            score += if (node.viewId.endsWith(query, ignoreCase = true)) 40 else 25
            reasons += "view_id"
        }
        selector.contentDescription?.takeIf { it.isNotBlank() }?.let { query ->
            if (!node.contentDescription.contains(query, ignoreCase = true)) return null
            score += if (node.contentDescription.equals(query, ignoreCase = true)) 35 else 20
            reasons += "content_description"
        }
        selector.text?.takeIf { it.isNotBlank() }?.let { query ->
            val haystacks = listOf(node.text, node.contentDescription, node.viewId.substringAfterLast('/'))
            val exact = haystacks.any { it.equals(query, ignoreCase = true) }
            val partial = haystacks.any { it.contains(query, ignoreCase = true) }
            if (!partial) return null
            score += if (exact) 30 else 15
            reasons += "text"
        }
        selector.className?.takeIf { it.isNotBlank() }?.let { query ->
            if (!node.className.contains(query, ignoreCase = true)) return null
            score += 10
            reasons += "class"
        }
        if (score == 0 && selector.clickable == null && selector.editable == null) return null
        if (node.clickable) score += 4
        if (node.editable) score += 3
        if (node.enabled) score += 2
        if (!node.visible) score -= 20
        return RankedMatch(node, score, reasons.joinToString("+").ifBlank { "flags" })
    }
}
