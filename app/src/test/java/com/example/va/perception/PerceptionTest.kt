package com.example.va.perception

import com.example.va.device.UiBounds
import com.example.va.device.UiNode
import com.example.va.device.UiTreeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptionTest {
    private val tree = UiTreeSnapshot(
        packageName = "com.android.settings",
        nodes = listOf(
            node("n0", "Network & internet", clickable = true, top = 100),
            node("n1", "Search settings", clickable = true, editable = true, top = 40),
            node("n2", "Wi-Fi", clickable = true, top = 180),
        ),
    )

    @Test
    fun ranksExactSearchFieldAbovePartialMatches() {
        val match = SelectorEngine.best(tree, Selector(text = "Search settings", editable = true))
        assertNotNull(match)
        assertEquals("n1", match!!.node.id)
    }

    @Test
    fun prefersSmallerExactMatchWhenLabelsRepeat() {
        val calculator = UiTreeSnapshot(
            packageName = "com.google.android.calculator",
            nodes = listOf(
                UiNode(
                    id = "history",
                    text = "8",
                    contentDescription = "Result: 8",
                    viewId = "history_result",
                    className = "android.widget.TextView",
                    packageName = "com.google.android.calculator",
                    clickable = true,
                    editable = false,
                    scrollable = false,
                    focused = false,
                    enabled = true,
                    bounds = UiBounds(0, 72, 1084, 216),
                ),
                UiNode(
                    id = "digit8",
                    text = "",
                    contentDescription = "8",
                    viewId = "digit_8",
                    className = "android.widget.Button",
                    packageName = "com.google.android.calculator",
                    clickable = true,
                    editable = false,
                    scrollable = false,
                    focused = false,
                    enabled = true,
                    bounds = UiBounds(280, 1320, 536, 1571),
                ),
            ),
        )
        val match = SelectorEngine.best(calculator, Selector(text = "8"))
        assertEquals("digit8", match!!.node.id)
    }

    @Test
    fun classifiesSearchAndDialogScreens() {
        val search = ScreenClassifier.classify(tree)
        assertEquals("search", search.kind)
        val dialog = ScreenClassifier.classify(
            tree.copy(nodes = tree.nodes + node("n3", "Allow", clickable = true, className = "android.app.Dialog")),
        )
        assertTrue(dialog.hasDialog)
    }

    @Test
    fun detectsScreenChanges() {
        val after = tree.copy(nodes = tree.nodes + node("n9", "Connected", top = 220))
        val diff = ScreenDiffEngine.diff(tree, after)
        assertTrue(diff.changed)
        assertTrue(diff.addedLabels.contains("Connected"))
        assertFalse(ScreenDiffEngine.diff(tree, tree).changed)
    }

    @Test
    fun parsesUiAutomatorDumpWithoutInventingFields() {
        val xml = """
            <hierarchy>
              <node text="Search" content-desc="Search" resource-id="com.google.android.youtube:id/search" class="android.widget.ImageView" package="com.google.android.youtube" clickable="true" enabled="true" focused="false" scrollable="false" bounds="[900,80][1040,200]" />
            </hierarchy>
        """.trimIndent()
        val parsed = UiAutomatorXmlParser.parse(xml)
        assertEquals("com.google.android.youtube", parsed.packageName)
        assertEquals("Search", parsed.nodes.single().text)
        assertEquals(900, parsed.nodes.single().bounds.left)
    }

    @Test
    fun groundsQueryToTreeBoundsInsideScreen() {
        val grounded = VisualGroundingEngine().ground("Wi-Fi", tree, emptyList(), 1080, 1920)
        assertNotNull(grounded)
        assertEquals("ui_tree", grounded!!.source)
        assertTrue(grounded.bounds.centerX in 0 until 1080)
    }

    private fun node(
        id: String,
        text: String,
        clickable: Boolean = false,
        editable: Boolean = false,
        top: Int = 0,
        className: String = "android.widget.TextView",
    ) = UiNode(
        id = id,
        text = text,
        contentDescription = "",
        viewId = "",
        className = className,
        packageName = "com.android.settings",
        clickable = clickable,
        editable = editable,
        scrollable = false,
        focused = false,
        enabled = true,
        bounds = UiBounds(20, top, 400, top + 60),
    )
}
