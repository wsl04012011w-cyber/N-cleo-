package com.example.engine

/**
 * Parser e serializador JSON puro em Kotlin (sem dependência de org.json do Android),
 * garantindo funcionamento idêntico em runtime Android e em testes unitários JVM.
 */
object TermuxAgentJson {

    fun encodeMap(map: Map<String, Any?>): String = encodeObject(map)

    fun encodeValue(value: Any?): String = when (value) {
        null -> "null"
        is Boolean -> if (value) "true" else "false"
        is Number -> value.toString()
        is String -> quoteString(value)
        is Map<*, *> -> {
            val entries = value.entries.mapNotNull { (k, v) ->
                val key = k?.toString() ?: return@mapNotNull null
                key to v
            }
            encodeObject(entries.toMap())
        }
        is Iterable<*> -> value.joinToString(prefix = "[", postfix = "]", separator = ",") {
            encodeValue(it)
        }
        is Array<*> -> value.joinToString(prefix = "[", postfix = "]", separator = ",") {
            encodeValue(it)
        }
        else -> quoteString(value.toString())
    }

    private fun encodeObject(map: Map<String, Any?>): String {
        return map.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
            "${quoteString(k)}:${encodeValue(v)}"
        }
    }

    private fun quoteString(text: String): String {
        val sb = StringBuilder(text.length + 2)
        sb.append('"')
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun encodeAgentActions(actions: List<AgentActionLog>): String {
        if (actions.isEmpty()) return ""
        val serialized = actions.map { action ->
            mapOf(
                "id" to action.id,
                "toolName" to action.toolName,
                "title" to action.title,
                "detail" to action.detail,
                "status" to action.status.name,
                "durationMs" to action.durationMs,
                "timestampMs" to action.timestampMs
            )
        }
        return encodeValue(serialized)
    }

    fun decodeAgentActions(json: String): List<AgentActionLog> {
        val trimmed = json.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("[")) return emptyList()
        val parsed = parseAny(trimmed) as? List<*> ?: return emptyList()
        return parsed.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val toolName = obj["toolName"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj["title"]?.toString()?.takeIf { it.isNotBlank() } ?: toolName
            val detail = obj["detail"]?.toString().orEmpty()
            val statusStr = obj["status"]?.toString() ?: AgentActionStatus.SUCCESS.name
            val status = runCatching { AgentActionStatus.valueOf(statusStr) }
                .getOrDefault(AgentActionStatus.SUCCESS)
            val durationMs = (obj["durationMs"] as? Number)?.toLong() ?: 0L
            val timestampMs = (obj["timestampMs"] as? Number)?.toLong() ?: 0L
            val id = obj["id"]?.toString()?.takeIf { it.isNotBlank() } ?: "$toolName-$timestampMs"
            AgentActionLog(
                id = id,
                toolName = toolName,
                title = title,
                detail = detail,
                status = status,
                durationMs = durationMs,
                timestampMs = timestampMs
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObject(json: String): Map<String, Any?>? {
        return parseAny(json) as? Map<String, Any?>
    }

    fun parseAny(json: String): Any? {
        val parser = JsonReader(json)
        val value = runCatching {
            parser.skipWhitespace()
            if (parser.isAtEnd()) return null
            val result = parser.readValue()
            parser.skipWhitespace()
            result
        }.getOrNull()
        return value
    }

    private class JsonReader(private val input: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }

        fun readValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) throw IllegalStateException("Unexpected end of JSON")
            return when (val ch = input[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't', 'f' -> readBoolean()
                'n' -> readNull()
                '-', in '0'..'9' -> readNumber()
                else -> throw IllegalStateException("Unexpected char '$ch' at $pos")
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // skip '{'
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == '}') {
                pos++
                return map
            }
            while (pos < input.length) {
                skipWhitespace()
                if (pos >= input.length || input[pos] != '"') {
                    throw IllegalStateException("Expected string key at $pos")
                }
                val key = readString()
                skipWhitespace()
                if (pos >= input.length || input[pos] != ':') {
                    throw IllegalStateException("Expected ':' at $pos")
                }
                pos++ // skip ':'
                val value = readValue()
                map[key] = value
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else if (pos < input.length && input[pos] == '}') {
                    pos++
                    return map
                } else {
                    throw IllegalStateException("Expected ',' or '}' at $pos")
                }
            }
            throw IllegalStateException("Unterminated object")
        }

        private fun readArray(): List<Any?> {
            pos++ // skip '['
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == ']') {
                pos++
                return list
            }
            while (pos < input.length) {
                list += readValue()
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else if (pos < input.length && input[pos] == ']') {
                    pos++
                    return list
                } else {
                    throw IllegalStateException("Expected ',' or ']' at $pos")
                }
            }
            throw IllegalStateException("Unterminated array")
        }

        private fun readString(): String {
            pos++ // skip '"'
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) throw IllegalStateException("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > input.length) throw IllegalStateException("Invalid unicode escape")
                                val hex = input.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalStateException("Unterminated string")
        }

        private fun readBoolean(): Boolean {
            return if (input.startsWith("true", pos)) {
                pos += 4
                true
            } else if (input.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalStateException("Invalid boolean at $pos")
            }
        }

        private fun readNull(): Any? {
            if (input.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw IllegalStateException("Invalid null at $pos")
        }

        private fun readNumber(): Number {
            val start = pos
            if (input[pos] == '-') pos++
            while (pos < input.length && input[pos].isDigit()) pos++
            var isFloat = false
            if (pos < input.length && input[pos] == '.') {
                isFloat = true
                pos++
                while (pos < input.length && input[pos].isDigit()) pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos].isDigit()) pos++
            }
            val token = input.substring(start, pos)
            return if (isFloat) {
                token.toDouble()
            } else {
                token.toLongOrNull() ?: token.toDouble()
            }
        }
    }
}
