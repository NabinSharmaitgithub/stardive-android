package com.nabin.stardive.shared

import java.security.MessageDigest

/** Pure security helpers (unit-tested): redaction, rate limiting,
 *  constant-time token compare, external-command validation. */
object SecretRedactor {
    private val patterns = listOf(
        Regex("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]{8,}") to "Bearer [redacted]",
        Regex("\\bsk-[A-Za-z0-9_-]{8,}") to "[redacted-key]",
        Regex("\\bnvapi-[A-Za-z0-9_-]{8,}") to "[redacted-key]",
        Regex("\\bAIza[A-Za-z0-9_-]{10,}") to "[redacted-key]",
        Regex("(?i)(api[_-]?key|password|passcode|otp|secret|token)\\s*[:=]\\s*\\S+") to "$1=[redacted]"
    )
    fun redact(text: String): String =
        patterns.fold(text) { acc, (re, rep) -> re.replace(acc, rep) }
}

object SecurityChecks {
    const val MAX_COMMAND_CHARS = 500
    fun validExternalCommand(text: String?): String? =
        text?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_COMMAND_CHARS }
    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}

/** Sliding-window limiter: at most [max] events per [windowMs]. */
class RateLimiter(private val max: Int, private val windowMs: Long) {
    private val hits = ArrayDeque<Long>()
    @Synchronized fun allow(nowMs: Long): Boolean {
        while (hits.isNotEmpty() && nowMs - hits.first() >= windowMs) hits.removeFirst()
        if (hits.size >= max) return false
        hits.addLast(nowMs); return true
    }
}
