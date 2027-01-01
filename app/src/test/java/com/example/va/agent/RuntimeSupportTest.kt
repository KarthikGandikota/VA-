package com.example.va.agent

import com.example.va.security.CredentialRedactor
import com.example.va.security.PolicyDecision
import com.example.va.security.SafetyPolicy
import com.example.va.skills.SkillRegistry
import com.example.va.speech.VoiceActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeSupportTest {
    @Test
    fun detectsRepeatedActionLoops() {
        val detector = LoopDetector(repeatLimit = 3)
        val call = ToolCall("tap_element", mapOf("element_id" to "n1"))
        assertFalse(detector.record(call))
        assertFalse(detector.record(call))
        assertTrue(detector.record(call))
    }

    @Test
    fun classifiesMissingElementsAndTimeouts() {
        assertEquals(FailureClass.ELEMENT_NOT_FOUND, FailureClass.classify("No UI element matched the query."))
        assertEquals(FailureClass.TIMEOUT, FailureClass.classify("wait_for_element timed out after 8000 ms."))
        assertEquals(FailureClass.PERMISSION_DENIED, FailureClass.classify("Enable VA in Android Accessibility settings"))
        assertEquals(
            FailureClass.APP_NOT_FOUND,
            FailureClass.classify("Could not resolve an installed app from the given name or package."),
        )
    }

    @Test
    fun redactsSecretsAndRequiresConfirmation() {
        assertTrue(CredentialRedactor.redact("password=hunter2").contains("[REDACTED]"))
        val policy = SafetyPolicy()
        val decision = policy.evaluate("tap_element", mapOf("text" to "Buy now"), "purchase the item")
        assertTrue(decision is PolicyDecision.Confirm)
        val denied = policy.evaluate("run_shell", mapOf("command" to "id"))
        assertTrue(denied is PolicyDecision.Deny)
    }

    @Test
    fun validatesBuiltInSkillsAgainstTools() {
        val registry = SkillRegistry()
        val tools = ToolRegistry(DeviceTools.all(FakeDeviceController())).names
        registry.all().forEach { skill ->
            assertTrue(skill.name, registry.validate(skill, tools).isEmpty())
        }
        assertEquals(8, registry.all().size)
    }

    @Test
    fun voiceActivityAndWakeWord() {
        assertFalse(VoiceActivity.hasSpeech(FloatArray(100) { 0.001f }))
        assertTrue(VoiceActivity.hasSpeech(FloatArray(100) { 0.2f }))
        assertTrue(VoiceActivity.containsWakeWord("Hey VA open settings"))
    }
}
