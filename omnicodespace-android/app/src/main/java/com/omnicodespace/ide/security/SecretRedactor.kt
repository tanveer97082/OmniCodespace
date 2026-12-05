package com.omnicodespace.ide.security

object SecretRedactor {
    private val tokenPatterns = listOf(
        Regex("""\bgh[a-z]_[A-Za-z0-9]{20,}\b"""),
        Regex("""\bgithub_pat_[A-Za-z0-9_]{20,}\b"""),
        Regex("""\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b"""),
        Regex("""\bAIza[0-9A-Za-z_-]{20,}\b"""),
        Regex("""\bKGAT_[A-Za-z0-9_-]{10,}\b"""),
        Regex("""\bsk-[A-Za-z0-9_-]{20,}\b"""),
        Regex("""\bAKIA[0-9A-Z]{16}\b"""),
        Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/-]+=*"""),
        Regex("""(?s)-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----.*?-----END (?:RSA |EC |OPENSSH )?PRIVATE KEY-----""")
    )
    private val assignmentPattern = Regex(
        """(?i)\b((?:KAGGLE_KEY|[A-Z0-9_]*(?:API[_-]?KEY|ACCESS[_-]?TOKEN|AUTH[_-]?TOKEN|CLIENT[_-]?SECRET|PASSWORD))\s*[:=]\s*['"]?)[^\s,;'"]+"""
    )

    fun redact(value: String): String {
        var redacted = assignmentPattern.replace(value) { match ->
            "${match.groupValues[1]}[REDACTED_SECRET]"
        }
        tokenPatterns.forEach { pattern ->
            redacted = pattern.replace(redacted, "[REDACTED_SECRET]")
        }
        return redacted
    }
}
