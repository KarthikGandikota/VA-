package com.example.va.agent

import com.example.va.llm.LocalLlm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AgentPlannerParseTest {
    private val registry = ToolRegistry(DeviceTools.all(FakeDeviceController()))
    private val planner = AgentPlanner(LocalLlm(), registry, HeuristicPlanner(FakeDeviceController()))

    @Test
    fun parsesPlanAndDropsInventedElementIds() {
        val raw = """
            {"task":"Tap search","steps":[
              {"id":1,"tool":"get_ui_tree","args":{}},
              {"id":2,"tool":"tap_element","args":{"element_id":"search_button"}}
            ]}
        """.trimIndent()
        val plan = planner.parsePlan("Tap search", raw)
        assertNotNull(plan)
        assertEquals("get_ui_tree", plan!!.steps[0].tool)
        assertNull(plan.steps[1].args["element_id"])
    }

    @Test
    fun parsesDoneAndToolDecisions() {
        val done = planner.parseDecision("""{"action":"done","summary":"Opened Settings"}""")
        assertEquals(PlannerDecision.Done("Opened Settings"), done)

        val act = planner.parseDecision(
            """{"action":"tool","tool":"press_home","args":{}}""",
        ) as PlannerDecision.Act
        assertEquals("press_home", act.call.tool)
    }
}
