package com.example.va.skills

data class SkillDefinition(
    val name: String,
    val description: String,
    val version: String,
    val requiredTools: List<String>,
    val preconditions: List<String>,
    val workflow: List<String>,
    val expectedOutcomes: List<String>,
    val recovery: List<String>,
    val permissions: List<String>,
    val testScenarios: List<String>,
    val sensitive: Boolean = false,
)

class SkillRegistry(
    skills: List<SkillDefinition> = BuiltInSkills.all(),
) {
    private val byName = skills.associateBy { it.name }.toMutableMap()

    fun all(): List<SkillDefinition> = byName.values.sortedBy { it.name }
    fun get(name: String): SkillDefinition? = byName[name]
    fun register(skill: SkillDefinition) {
        byName[skill.name] = skill
    }

    fun validate(skill: SkillDefinition, availableTools: Set<String>): List<String> {
        val errors = mutableListOf<String>()
        if (skill.name.isBlank()) errors += "Skill name is required."
        if (skill.version.isBlank()) errors += "Skill version is required."
        skill.requiredTools.filter { it !in availableTools }.forEach {
            errors += "Missing tool $it"
        }
        if (skill.workflow.isEmpty()) errors += "Workflow is empty."
        return errors
    }
}

object BuiltInSkills {
    fun all(): List<SkillDefinition> = listOf(
        skill("settings", "Open Settings and operate a named setting using live UI observation.", listOf("launch_app", "find_element", "tap_element", "get_ui_tree"), sensitive = true),
        skill("browser", "Open Chrome, search for a query, and read the result labels.", listOf("launch_app", "find_element", "tap_element", "type_text", "press_enter", "get_ui_tree")),
        skill("camera", "Open the camera app and confirm the viewfinder is visible.", listOf("launch_app", "wait_for_screen", "get_ui_tree")),
        skill("files", "Open Files and locate a named item by observing the list.", listOf("launch_app", "find_element", "scroll", "get_ui_tree")),
        skill("maps", "Open Maps and search for a place.", listOf("launch_app", "find_element", "type_text", "press_enter")),
        skill("calendar", "Open Calendar and read visible events.", listOf("launch_app", "get_ui_tree", "scroll")),
        skill("contacts", "Open Contacts and find a person by name.", listOf("launch_app", "find_element", "type_text")),
        skill("youtube", "Open YouTube and search for a topic.", listOf("launch_app", "find_element", "tap_element", "type_text", "press_enter")),
    )

    private fun skill(
        name: String,
        description: String,
        tools: List<String>,
        sensitive: Boolean = false,
    ) = SkillDefinition(
        name = name,
        description = description,
        version = "1.0.0",
        requiredTools = tools,
        preconditions = listOf("accessibility_enabled"),
        workflow = listOf(
            "launch the target app",
            "observe the live UI tree",
            "find the control by text or description",
            "act, then re-observe and verify",
        ),
        expectedOutcomes = listOf("foreground package matches the target app"),
        recovery = listOf("re-read the UI tree", "dismiss unexpected dialogs", "retry the selector once"),
        permissions = listOf("accessibility"),
        testScenarios = listOf("happy path", "missing element", "delayed screen"),
        sensitive = sensitive,
    )
}
