package org.ftckb.audit

// A short key prefix inside an ordinary word (e.g. "task-appropriate") is not a token.
// Keep recognizing the longer vendor prefixes even when pasted directly after a label.
private val credentials = Regex(
    """(?i)(bearer\s+)\S+|(?:sk-(?:proj|ant)-|(?<![A-Za-z0-9])sk-)[A-Za-z0-9_-]{8,}|""" +
        """((?:api[_-]?key|access[_-]?token|refresh[_-]?token|password|authorization|token)\s*[:=]\s*(?:bearer\s+)?)[^\s,;]+"""
)

internal fun redactAuditText(value: String): String = credentials.replace(value) {
    when {
        it.groups[1] != null -> "Bearer [REDACTED]"
        it.groups[2] != null -> it.groupValues[2] + "[REDACTED]"
        else -> "[REDACTED]"
    }
}
