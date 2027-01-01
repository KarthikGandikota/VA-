package com.example.va.agent

import com.example.va.device.InstalledApp
import com.example.va.device.InstalledApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstructionParserTest {
    private val apps = listOf("YouTube", "Settings", "Calculator", "Chrome")

    @Test
    fun splitsOpenFromFollowUpWork() {
        val wifi = InstructionParser.parse("Open Wi-Fi settings", apps)
        assertEquals(
            listOf(CommandClause.OpenApp("Settings"), CommandClause.FindOnScreen("Wi-Fi")),
            wifi.clauses,
        )

        val bluetooth = InstructionParser.parse("Open settings and find bluetooth", apps)
        assertEquals(
            listOf(CommandClause.OpenApp("Settings"), CommandClause.FindOnScreen("Bluetooth")),
            bluetooth.clauses,
        )

        val calc = InstructionParser.parse("Open calculator and calculate 245 cross 58", apps)
        assertEquals(CommandClause.OpenApp("Calculator"), calc.clauses[0])
        assertEquals(CommandClause.Calculate("245*58"), calc.clauses[1])

        val heard = InstructionParser.parse("Open Cali-clator and calculate 245 into 58", apps)
        assertEquals(CommandClause.OpenApp("Calculator"), heard.clauses[0])
        assertEquals(CommandClause.Calculate("245*58"), heard.clauses[1])
    }

    @Test
    fun splitsMultiStepOpenCloseOpen() {
        val parsed = InstructionParser.parse(
            "Open YouTube and then close YouTube and then open settings",
            apps,
        )
        assertEquals(
            listOf(
                CommandClause.OpenApp("YouTube"),
                CommandClause.CloseApp("YouTube"),
                CommandClause.OpenApp("Settings"),
            ),
            parsed.clauses,
        )

        val searchThenSettings = InstructionParser.parse(
            "Open YouTube search for robotics tutorials, close YouTube and open settings",
            apps,
        )
        assertEquals(CommandClause.OpenApp("YouTube"), searchThenSettings.clauses[0])
        assertTrue(searchThenSettings.clauses[1] is CommandClause.Search)
        assertEquals("robotics tutorials", (searchThenSettings.clauses[1] as CommandClause.Search).query)
        assertEquals(CommandClause.CloseApp("YouTube"), searchThenSettings.clauses[2])
        assertEquals(CommandClause.OpenApp("Settings"), searchThenSettings.clauses[3])
    }

    @Test
    fun keepsSimpleOpenAndSearchWorking() {
        val open = InstructionParser.parse("Open YouTube", apps)
        assertEquals(listOf(CommandClause.OpenApp("YouTube")), open.clauses)

        val search = InstructionParser.parse("Open YouTube and search for ESP32 tutorials", apps)
        assertEquals(CommandClause.OpenApp("YouTube"), search.clauses[0])
        assertEquals("ESP32 tutorials", (search.clauses[1] as CommandClause.Search).query)
    }

    @Test
    fun resolvesMessyAppNames() {
        val installed = listOf(
            InstalledApp("YouTube", "com.google.android.youtube"),
            InstalledApp("Settings", "com.android.settings"),
            InstalledApp("Calculator", "com.google.android.calculator"),
        )
        assertEquals(
            "com.android.settings",
            InstalledApps.resolve(installed, null, "settings and find bluetooth")?.packageName,
        )
        assertEquals(
            "com.google.android.calculator",
            InstalledApps.resolve(installed, null, "Cali-clator")?.packageName,
        )
        assertEquals("Calculator", InstructionParser.cleanAppName("calculator and calculate 245 cross 58"))
    }
}
