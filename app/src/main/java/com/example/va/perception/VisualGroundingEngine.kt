package com.example.va.perception

import com.example.va.device.UiBounds
import com.example.va.device.UiTreeSnapshot

data class GroundedTarget(
    val label: String,
    val bounds: UiBounds,
    val source: String,
    val confidence: Float,
)

data class OcrHit(
    val text: String,
    val bounds: UiBounds,
)

/**
 * Grounds a target from the live UI tree first, then OCR hits. Coordinates are
 * accepted only when they fall inside the current screen. A VLM backend can be
 * plugged in later; basic automation does not require one.
 */
class VisualGroundingEngine(
    private val vlm: VisionLanguageGrounder? = null,
) {
    fun ground(
        query: String,
        tree: UiTreeSnapshot?,
        ocr: List<OcrHit>,
        screenWidth: Int,
        screenHeight: Int,
    ): GroundedTarget? {
        tree?.let { snapshot ->
            SelectorEngine.best(snapshot, Selector(text = query))?.let { match ->
                if (inside(match.node.bounds, screenWidth, screenHeight)) {
                    return GroundedTarget(match.node.label, match.node.bounds, "ui_tree", 0.9f)
                }
            }
        }
        ocr.firstOrNull { it.text.contains(query, ignoreCase = true) }?.let { hit ->
            if (inside(hit.bounds, screenWidth, screenHeight)) {
                return GroundedTarget(hit.text, hit.bounds, "ocr", 0.7f)
            }
        }
        return vlm?.ground(query, screenWidth, screenHeight)
    }

    private fun inside(bounds: UiBounds, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        return bounds.centerX in 0 until width && bounds.centerY in 0 until height &&
            bounds.width > 0 && bounds.height > 0
    }
}

fun interface VisionLanguageGrounder {
    fun ground(query: String, screenWidth: Int, screenHeight: Int): GroundedTarget?
}
