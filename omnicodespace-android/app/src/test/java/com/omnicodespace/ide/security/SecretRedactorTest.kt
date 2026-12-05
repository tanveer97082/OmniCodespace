package com.omnicodespace.ide.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {
    @Test
    fun redactsCommonTokenFormats() {
        val input = listOf(
            "ghp_${"a".repeat(36)}",
            "github_pat_${"b".repeat(40)}",
            "eyJ${"c".repeat(12)}.${"d".repeat(12)}.${"e".repeat(12)}",
            "AIza${"f".repeat(35)}",
            "KGAT_${"g".repeat(24)}"
        ).joinToString(" ")

        val redacted = SecretRedactor.redact(input)

        assertEquals(5, Regex("""\[REDACTED_SECRET]""").findAll(redacted).count())
        assertFalse(redacted.contains("ghp_"))
        assertFalse(redacted.contains("github_pat_"))
        assertFalse(redacted.contains("AIza"))
    }

    @Test
    fun redactsNamedSecretAssignmentsAndKeepsKeyName() {
        val value = "very-secret" + "-value"
        val redacted = SecretRedactor.redact("KAGGLE_KEY" + "=" + value)

        assertTrue(redacted.startsWith("KAGGLE_KEY="))
        assertTrue(redacted.endsWith("[REDACTED_SECRET]"))
        assertFalse(redacted.contains(value))
    }

    @Test
    fun leavesOrdinaryTextUnchanged() {
        assertEquals("Build completed successfully.", SecretRedactor.redact("Build completed successfully."))
    }
}
