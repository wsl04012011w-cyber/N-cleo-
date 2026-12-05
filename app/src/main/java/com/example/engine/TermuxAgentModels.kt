package com.example.engine

import java.util.UUID

enum class AgentActionStatus {
    RUNNING,
    SUCCESS,
    ERROR
}

data class AgentActionLog(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val title: String,
    val detail: String = "",
    val status: AgentActionStatus = AgentActionStatus.RUNNING,
    val durationMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ParsedToolCall(
    val toolName: String,
    val arguments: Map<String, Any?>,
    val rawBlock: String,
    val startIndex: Int,
    val endIndex: Int
)

data class TermuxHealthResult(
    val ok: Boolean,
    val service: String = "",
    val platform: String = "",
    val arch: String = "",
    val homedir: String = "",
    val allowedRoots: List<String> = emptyList(),
    val toolsCount: Int = 0,
    val errorMessage: String? = null
)

data class TermuxToolCallResult(
    val ok: Boolean,
    val rawJsonResult: String,
    val resultMap: Map<String, Any?> = emptyMap(),
    val errorMessage: String? = null,
    val durationMs: Long = 0L
)

fun normalizeTermuxTunnelUrl(raw: String): String {
    var clean = raw.trim()
    if (clean.isEmpty()) return ""

    if (!clean.startsWith("https://", ignoreCase = true) &&
        !clean.startsWith("http://", ignoreCase = true)
    ) {
        val isLocal = clean.startsWith("127.0.0.1") || clean.startsWith("localhost")
        clean = if (isLocal) "http://$clean" else "https://$clean"
    }

    clean = clean.trimEnd('/')
    val knownSuffixes = listOf("/health", "/tools", "/call", "/mcp")
    for (suffix in knownSuffixes) {
        if (clean.endsWith(suffix, ignoreCase = true)) {
            clean = clean.dropLast(suffix.length).trimEnd('/')
        }
    }
    return clean
}

fun isValidTermuxTunnelUrl(raw: String): Boolean {
    val normalized = normalizeTermuxTunnelUrl(raw)
    if (normalized.isBlank()) return false
    val schemeEnd = normalized.indexOf("://")
    if (schemeEnd <= 0) return false
    val scheme = normalized.substring(0, schemeEnd).lowercase()
    if (scheme != "https" && scheme != "http") return false
    val rest = normalized.substring(schemeEnd + 3)
    if (rest.isBlank() || rest.contains(' ')) return false
    val host = rest.substringBefore('/')
    return host.contains('.') || host.startsWith("localhost")
}
