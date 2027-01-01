package com.example.va.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeuristicPlannerTest {
    private val planner = HeuristicPlanner(FakeDeviceController())

    @Test
    fun plansOpenHomeAndSearch() {
        val open = planner.plan("Open YouTube")
        assertNotNull(open)
        assertEquals("launch_app", open!!.steps.single().tool)
        assertEquals("com.google.android.youtube", open.steps.single().args["package_name"])

        val home = planner.plan("go home")
        assertEquals("press_home", home!!.steps.single().tool)

        val search = planner.plan("Open YouTube and search for ESP32 tutorials")
        assertNotNull(search)
        assertTrue(search!!.source.startsWith("heuristic-search:"))
        assertEquals("launch_app", search.steps.first().tool)
        assertTrue(search.steps.any { it.tool == "wait_for_element" })
    }

    @Test
    fun plansCompoundPromptsWithCleanAppNames() {
        val wifi = planner.plan("Open Wi-Fi settings")
        assertNotNull(wifi)
        assertEquals("com.android.settings", wifi!!.steps.first().args["package_name"])
        assertTrue(wifi.steps.none { it.args["app_name"]?.toString()?.contains("wifi", ignoreCase = true) == true })

        val bluetooth = planner.plan("Open settings and find bluetooth")
        assertEquals("Settings", bluetooth!!.steps.first().args["app_name"])
        assertTrue(bluetooth.steps.any { it.tool == "find_element" || it.tool == "wait_for_element" })

        val calculator = planner.plan("Open calculator and calculate 245 cross 58")
        assertEquals("com.google.android.calculator", calculator!!.steps.first().args["package_name"])
        assertEquals("Calculator", calculator.steps.first().args["app_name"])

        val sequence = planner.plan("Open YouTube and then close YouTube and then open settings")
        assertEquals(
            listOf("launch_app", "close_application", "launch_app"),
            sequence!!.steps.map { it.tool },
        )
        assertEquals("com.google.android.youtube", sequence.steps[0].args["package_name"])
        assertEquals("com.android.settings", sequence.steps[2].args["package_name"])
    }

    @Test
    fun doesNotTreatLaunchAloneAsCompleteForCompoundPrompts() {
        val launched = listOf(
            ExecutedStep(
                index = 1,
                call = ToolCall("launch_app", mapOf("app_name" to "Settings")),
                result = ActionResult.success(
                    "launch_app",
                    "Opened Settings",
                    mapOf("package_name" to "com.android.settings", "app_name" to "Settings"),
                ),
            ),
        )
        assertTrue(!planner.looksComplete("Open settings and find bluetooth", launched))
        assertTrue(planner.looksComplete("Open Settings", launched))
    }

    @Test
    fun routesActionRequestsToAgent() {
        assertTrue(IntentRouter.shouldUseAgent("Open Settings", agentMode = false))
        assertTrue(IntentRouter.shouldUseAgent("hello", agentMode = true))
        assertTrue(!IntentRouter.shouldUseAgent("What is ESP32?", agentMode = false))
    }
}
