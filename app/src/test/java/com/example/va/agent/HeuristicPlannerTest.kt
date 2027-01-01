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
        assertEquals("open_application", open!!.steps.single().tool)
        assertEquals("com.google.android.youtube", open.steps.single().args["package_name"])

        val home = planner.plan("go home")
        assertEquals("press_home", home!!.steps.single().tool)

        val search = planner.plan("Open YouTube and search for ESP32 tutorials")
        assertNotNull(search)
        assertTrue(search!!.source.startsWith("heuristic-search:"))
        assertEquals("open_application", search.steps.first().tool)
        assertTrue(search.steps.any { it.tool == "wait_for_element" })
    }

    @Test
    fun routesActionRequestsToAgent() {
        assertTrue(IntentRouter.shouldUseAgent("Open Settings", agentMode = false))
        assertTrue(IntentRouter.shouldUseAgent("hello", agentMode = true))
        assertTrue(!IntentRouter.shouldUseAgent("What is ESP32?", agentMode = false))
    }
}
