package com.example.engine

import java.util.Locale

object TermuxAgentPromptAndParser {

    val SUPPORTED_TOOLS = setOf(
        "list_files",
        "read_file",
        "write_file",
        "delete_path",
        "run_shell",
        "device_info"
    )

    private val TOOL_CALL_TAG_PAIRS = listOf(
        "<tool_call>" to "</tool_call>",
        "<|tool_call|>" to "<|/tool_call|>",
        "<|tool_call_start|>" to "<|tool_call_end|>",
        "<tool_call_start>" to "</tool_call_end>",
        "[TOOL_CALL]" to "[/TOOL_CALL]",
        "```tool_call" to "```"
    )

    private val COMPLETED_TOOL_BLOCK_REGEX = Regex(
        "<tool_call>[\\s\\S]*?</tool_call>|" +
            "<\\|tool_call\\|>[\\s\\S]*?<\\|/tool_call\\|>|" +
            "<\\|tool_call_start\\|>[\\s\\S]*?<\\|tool_call_end\\|>|" +
            "<tool_call_start>[\\s\\S]*?</tool_call_end>|" +
            "\\[TOOL_CALL\\][\\s\\S]*?\\[/TOOL_CALL\\]|" +
            "<\\|tool_call>call:[\\s\\S]*?<tool_call\\|>|" +
            "<tool_response[^>]*>[\\s\\S]*?</tool_response>|" +
            "```tool_call\\b[\\s\\S]*?```",
        RegexOption.IGNORE_CASE
    )

    private val FENCED_CODE_BLOCK_REGEX = Regex(
        "```(?:[a-zA-Z0-9_-]+)?[ \\t]*\\r?\\n?([\\s\\S]*?)```",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_PARTIAL_TOOL_PREFIX_REGEX = Regex(
        "(?:<\\|?(?:tool(?:_call(?:_start|_end)?)?|/tool_call|tool_response)?|\\[(?:T(?:O(?:O(?:L(?:_(?:C(?:A(?:L(?:L)?)?)?)?)?)?)?)?)?|```(?:tool_call|json)?)\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val RESERVED_WRAPPER_KEYS = setOf(
        "name", "tool", "function", "type", "id", "arguments", "args", "parameters", "input"
    )

    private val CANDIDATE_FIRST_JSON_KEYS = listOf(
        "name", "tool", "function", "type", "arguments", "args", "parameters"
    )

    fun buildAgenticSystemPrompt(baseSystemPrompt: String): String {
        val cleanBase = baseSystemPrompt.trim()
        val agentGuide = """
[MODO AGENTE TERMUX ATIVO]
Você está conectado diretamente ao Termux e ao armazenamento do dispositivo Android do usuário por meio de ferramentas reais.

FERRAMENTAS DISPONÍVEIS:
1. list_files: Lista arquivos e pastas (máx. 200 itens). Parâmetros: {"dirPath": "string opcional (padrão ~)"}
2. read_file: Lê o conteúdo UTF-8 de um arquivo. Parâmetros: {"filePath": "string obrigatória", "maxChars": number opcional}
3. write_file: Cria, sobrescreve ou anexa conteúdo em um arquivo. Parâmetros: {"filePath": "string obrigatória", "content": "string obrigatória", "append": boolean opcional}
4. delete_path: Remove um arquivo ou pasta vazia específica. Parâmetros: {"targetPath": "string obrigatória"}
5. run_shell: Executa um comando shell no Termux (timeout máx. 20s). Parâmetros: {"command": "string obrigatória", "cwd": "string opcional"}
6. device_info: Retorna informações do ambiente Termux e raízes permitidas. Parâmetros: {}

COMO CHAMAR UMA FERRAMENTA:
Quando precisar consultar arquivos, executar comandos ou alterar algo no aparelho, responda com UM bloco exatamente neste formato e PARE de escrever logo após </tool_call>:
<tool_call>
{"name": "nome_da_ferramenta", "arguments": {"param": "valor"}}
</tool_call>

REGRAS DO AGENTE:
- Emita apenas UMA chamada <tool_call> por turno e aguarde o <tool_response> antes de prosseguir.
- Nunca invente caminhos, conteúdos de arquivos ou saídas de comandos; sempre verifique com as ferramentas.
- Antes de sobrescrever um arquivo existente com write_file (append=false), leia-o primeiro com read_file para preservar o que for necessário.
- Raízes permitidas no aparelho: ~, ~/storage, ~/storage/shared, /sdcard, /storage/emulated/0.
- Quando todas as ações necessárias estiverem concluídas, responda ao usuário em português claro resumindo o que foi feito e verificado.
        """.trim()

        return if (cleanBase.isEmpty()) {
            agentGuide
        } else {
            "$cleanBase\n\n$agentGuide"
        }
    }

    private val COMPLETED_THINK_FOR_SCAN_REGEX = Regex(
        "<think>[\\s\\S]*?</think>|<thought>[\\s\\S]*?</thought>|<\\|think\\|>[\\s\\S]*?<\\|/think\\|>|<\\|channel\\|?>(?:thought|thinking|reasoning)[\\s\\S]*?(?:<channel\\|>|<\\|channel\\|>)|<\\|channel\\|>analysis<\\|message\\|>[\\s\\S]*?(?:<\\|end\\|>|<\\|channel\\|>final<\\|message\\|>)",
        RegexOption.IGNORE_CASE
    )

    private val OPEN_THINK_MARKERS = listOf(
        "<think>",
        "<thought>",
        "<|think|>",
        "<|channel>thought",
        "<|channel|>thought",
        "<|channel>thinking",
        "<|channel>reasoning",
        "<|channel|>analysis"
    )

    internal fun stripThinkingForToolScan(rawAssistantOutput: String): String {
        var stripped = COMPLETED_THINK_FOR_SCAN_REGEX.replace(rawAssistantOutput, "\n")
        for (marker in OPEN_THINK_MARKERS) {
            val idx = stripped.indexOf(marker, ignoreCase = true)
            if (idx >= 0) {
                stripped = stripped.substring(0, idx)
            }
        }
        return stripped
    }

    fun extractNextToolCall(
        rawAssistantOutput: String,
        allowUnclosedAtEnd: Boolean = false
    ): ParsedToolCall? {
        if (rawAssistantOutput.isBlank()) return null
        val scanTarget = stripThinkingForToolScan(rawAssistantOutput)
        if (scanTarget.isBlank()) return null

        // 1. Tags explícitas <tool_call>...</tool_call>, <|tool_call|>...<|/tool_call|>,
        //    <|tool_call_start|>...<|tool_call_end|>, [TOOL_CALL]...[/TOOL_CALL], ```tool_call...```
        var earliestMatch: ParsedToolCall? = null
        for ((openTag, closeTag) in TOOL_CALL_TAG_PAIRS) {
            val openIdx = scanTarget.indexOf(openTag, ignoreCase = true)
            if (openIdx < 0) continue
            val afterOpen = openIdx + openTag.length
            val closeIdx = scanTarget.indexOf(closeTag, startIndex = afterOpen, ignoreCase = true)
            if (closeIdx < 0) continue

            val inner = scanTarget.substring(afterOpen, closeIdx).trim()
            val parsed = parseToolPayloadFlexible(inner)
            if (parsed != null && parsed.first in SUPPORTED_TOOLS) {
                val endIdx = closeIdx + closeTag.length
                val candidate = ParsedToolCall(
                    toolName = parsed.first,
                    arguments = parsed.second,
                    rawBlock = scanTarget.substring(openIdx, endIdx),
                    startIndex = openIdx,
                    endIndex = endIdx
                )
                if (earliestMatch == null || candidate.startIndex < earliestMatch.startIndex) {
                    earliestMatch = candidate
                }
            }
        }
        if (earliestMatch != null) return earliestMatch

        // 2. Formato nativo Gemma 4 (<|tool_call>call:tool_name{...}<tool_call|> ou JSON dentro de <|tool_call>...<tool_call|>)
        val gemmaCall = findGemma4ToolCall(scanTarget, allowUnclosedAtEnd = allowUnclosedAtEnd)
        if (gemmaCall != null) return gemmaCall

        // 3. Blocos markdown com crases (```json { ... } ``` ou ``` { ... } ```)
        for (match in FENCED_CODE_BLOCK_REGEX.findAll(scanTarget)) {
            val parsed = parseToolPayloadFlexible(match.groupValues[1].trim())
            if (parsed != null && parsed.first in SUPPORTED_TOOLS) {
                return ParsedToolCall(
                    toolName = parsed.first,
                    arguments = parsed.second,
                    rawBlock = match.value,
                    startIndex = match.range.first,
                    endIndex = match.range.last + 1
                )
            }
        }

        // 4. Fallback em fim de geração (EOG) quando o modelo esqueceu a tag de fechamento
        if (allowUnclosedAtEnd) {
            val unclosedTags = listOf(
                "<tool_call>",
                "<|tool_call|>",
                "<|tool_call_start|>",
                "<tool_call_start>",
                "[TOOL_CALL]",
                "```tool_call",
                "```json"
            )
            for (openTag in unclosedTags) {
                val openIdx = scanTarget.indexOf(openTag, ignoreCase = true)
                if (openIdx < 0) continue
                val inner = scanTarget.substring(openIdx + openTag.length).trim()
                val parsed = parseToolPayloadFlexible(inner)
                if (parsed != null && parsed.first in SUPPORTED_TOOLS) {
                    return ParsedToolCall(
                        toolName = parsed.first,
                        arguments = parsed.second,
                        rawBlock = scanTarget.substring(openIdx),
                        startIndex = openIdx,
                        endIndex = scanTarget.length
                    )
                }
            }
        }

        // 5. Fallback para JSON puro solto no texto (ex.: LFM3 emitindo {"name":"list_files","arguments":{...}} sem tags)
        val bareScanTarget = if (!allowUnclosedAtEnd) {
            val cleanedForUnclosed = COMPLETED_TOOL_BLOCK_REGEX.replace(scanTarget, "")
            val unclosedTagIdx = findUnclosedToolTagStart(cleanedForUnclosed)
            val unclosedFenceIdx = findUnclosedTripleBacktickStart(cleanedForUnclosed)
            val cutIdx = listOf(unclosedTagIdx, unclosedFenceIdx).filter { it >= 0 }.minOrNull()
            if (cutIdx != null) cleanedForUnclosed.substring(0, cutIdx) else scanTarget
        } else {
            scanTarget
        }
        val bareJsonCall = findBareToolJsonCall(bareScanTarget)
        if (bareJsonCall != null) return bareJsonCall

        return null
    }

    private fun normalizeSupportedToolName(rawName: String?): String? {
        val clean = rawName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return SUPPORTED_TOOLS.firstOrNull { it.equals(clean, ignoreCase = true) }
    }

    private fun parseToolPayloadFlexible(rawInner: String): Pair<String, Map<String, Any?>>? {
        parseToolJsonPayload(rawInner)?.let { return it }
        parsePythonicToolCall(rawInner)?.let { return it }
        return null
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseToolJsonPayload(rawJson: String): Pair<String, Map<String, Any?>>? {
        val jsonStart = rawJson.indexOf('{')
        if (jsonStart < 0) return null
        val jsonEnd = findMatchingBraceEnd(rawJson, jsonStart)
            ?: rawJson.lastIndexOf('}').takeIf { it > jsonStart }
            ?: return null
        val jsonSlice = rawJson.substring(jsonStart, jsonEnd + 1)
        val obj = TermuxAgentJson.parseObject(jsonSlice) ?: return null

        val fnNested = obj["function"] as? Map<*, *>
        val rawName = if (fnNested != null) {
            fnNested["name"]?.toString()
        } else {
            (obj["name"] ?: obj["tool"] ?: obj["function"])?.toString()
        }
        val normalizedName = normalizeSupportedToolName(rawName) ?: return null

        val argsAny = if (fnNested != null) {
            fnNested["arguments"] ?: fnNested["args"] ?: fnNested["parameters"]
        } else {
            obj["arguments"] ?: obj["args"] ?: obj["parameters"] ?: obj["input"]
        }
        val argsMap = when (argsAny) {
            is Map<*, *> -> argsAny.entries
                .mapNotNull { (k, v) -> k?.toString()?.let { it to v } }
                .toMap()
            is String -> TermuxAgentJson.parseObject(argsAny) ?: emptyMap()
            else -> obj.entries
                .filter { (k, _) -> k !in RESERVED_WRAPPER_KEYS }
                .associate { (k, v) -> k to v }
        }
        return normalizedName to argsMap
    }

    private fun parsePythonicToolCall(rawInner: String): Pair<String, Map<String, Any?>>? {
        var trimmed = rawInner.trim()
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length >= 2) {
            trimmed = trimmed.substring(1, trimmed.length - 1).trim()
        }
        val callPrefixMatch = Regex("^call:([a-zA-Z0-9_]+)\\s*\\{([\\s\\S]*)\\}$").find(trimmed)
        if (callPrefixMatch != null) {
            val name = normalizeSupportedToolName(callPrefixMatch.groupValues[1]) ?: return null
            return name to parseGemma4CallBody(callPrefixMatch.groupValues[2])
        }
        val pyMatch = Regex("^([a-zA-Z0-9_]+)\\s*\\(([\\s\\S]*)\\)$").find(trimmed) ?: return null
        val toolName = normalizeSupportedToolName(pyMatch.groupValues[1]) ?: return null
        val argsBody = pyMatch.groupValues[2].trim()
        if (argsBody.isEmpty()) return toolName to emptyMap()

        val args = linkedMapOf<String, Any?>()
        val kvRegex = Regex(
            "([a-zA-Z0-9_]+)\\s*=\\s*(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|true|false|True|False|-?\\d+(?:\\.\\d+)?)"
        )
        for (m in kvRegex.findAll(argsBody)) {
            val key = m.groupValues[1]
            val rawVal = m.groupValues[2]
            val value: Any? = when {
                rawVal.startsWith("\"") && rawVal.endsWith("\"") ->
                    TermuxAgentJson.parseAny(rawVal) as? String ?: rawVal.removeSurrounding("\"")
                rawVal.startsWith("'") && rawVal.endsWith("'") ->
                    rawVal.substring(1, rawVal.length - 1).replace("\\'", "'").replace("\\n", "\n")
                rawVal.equals("true", ignoreCase = true) -> true
                rawVal.equals("false", ignoreCase = true) -> false
                else -> rawVal.toLongOrNull() ?: rawVal.toDoubleOrNull() ?: rawVal
            }
            args[key] = value
        }
        return toolName to args
    }

    private fun findGemma4ToolCall(text: String, allowUnclosedAtEnd: Boolean): ParsedToolCall? {
        val openRegex = Regex("<\\|tool_call\\|?>\\s*(?:call:([a-zA-Z0-9_]+)\\s*)?\\{", RegexOption.IGNORE_CASE)
        for (match in openRegex.findAll(text)) {
            val braceStart = match.range.last
            val braceEnd = findMatchingBraceEnd(text, braceStart, supportGemmaQuotes = true) ?: continue
            val closeRemainder = text.substring(braceEnd + 1)
            val closeMatch = Regex("^\\s*(?:<tool_call\\|>|<\\|tool_call\\|>|</tool_call>)", RegexOption.IGNORE_CASE)
                .find(closeRemainder)
            if (closeMatch == null && !allowUnclosedAtEnd) continue

            val endIdx = if (closeMatch != null) {
                braceEnd + 1 + closeMatch.range.last + 1
            } else {
                braceEnd + 1
            }
            val rawBlock = text.substring(match.range.first, endIdx)
            val explicitName = match.groupValues[1].trim()
            if (explicitName.isNotEmpty()) {
                val toolName = normalizeSupportedToolName(explicitName) ?: continue
                val body = text.substring(braceStart + 1, braceEnd)
                return ParsedToolCall(
                    toolName = toolName,
                    arguments = parseGemma4CallBody(body),
                    rawBlock = rawBlock,
                    startIndex = match.range.first,
                    endIndex = endIdx
                )
            } else {
                val jsonSlice = text.substring(braceStart, braceEnd + 1)
                val parsed = parseToolJsonPayload(jsonSlice)
                if (parsed != null && parsed.first in SUPPORTED_TOOLS) {
                    return ParsedToolCall(
                        toolName = parsed.first,
                        arguments = parsed.second,
                        rawBlock = rawBlock,
                        startIndex = match.range.first,
                        endIndex = endIdx
                    )
                }
            }
        }
        return null
    }

    private fun findBareToolJsonCall(text: String): ParsedToolCall? {
        var idx = 0
        while (idx < text.length) {
            val openIdx = text.indexOf('{', idx)
            if (openIdx < 0) break
            val closeIdx = findMatchingBraceEnd(text, openIdx)
            if (closeIdx == null) {
                idx = openIdx + 1
                continue
            }
            val candidateSlice = text.substring(openIdx, closeIdx + 1)
            val parsed = parseToolJsonPayload(candidateSlice)
            if (parsed != null && parsed.first in SUPPORTED_TOOLS) {
                return ParsedToolCall(
                    toolName = parsed.first,
                    arguments = parsed.second,
                    rawBlock = candidateSlice,
                    startIndex = openIdx,
                    endIndex = closeIdx + 1
                )
            }
            idx = openIdx + 1
        }
        return null
    }

    private fun findMatchingBraceEnd(
        text: String,
        openBraceIdx: Int,
        supportGemmaQuotes: Boolean = false
    ): Int? {
        if (openBraceIdx < 0 || openBraceIdx >= text.length || text[openBraceIdx] != '{') return null
        var depth = 0
        var inString = false
        var inGemmaString = false
        var escaped = false
        var i = openBraceIdx
        while (i < text.length) {
            if (supportGemmaQuotes && !inString && text.startsWith("<|\"|>", i)) {
                inGemmaString = !inGemmaString
                i += 5
                continue
            }
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else if (!inGemmaString) {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return null
    }

    private fun parseGemma4CallBody(body: String): Map<String, Any?> {
        val normalized = body.replace("<|\"|>", "\"")
        val result = linkedMapOf<String, Any?>()
        val kvRegex = Regex("([a-zA-Z0-9_]+)\\s*:\\s*(\"((?:\\\\.|[^\"\\\\])*)\"|true|false|-?\\d+(?:\\.\\d+)?)")
        for (m in kvRegex.findAll(normalized)) {
            val key = m.groupValues[1]
            val rawVal = m.groupValues[2]
            val value: Any? = when {
                rawVal.startsWith("\"") && rawVal.endsWith("\"") ->
                    TermuxAgentJson.parseAny(rawVal) as? String ?: rawVal.removeSurrounding("\"")
                rawVal == "true" -> true
                rawVal == "false" -> false
                else -> rawVal.toLongOrNull() ?: rawVal.toDoubleOrNull() ?: rawVal
            }
            result[key] = value
        }
        return result
    }

    fun stripToolCallArtifacts(text: String, isStreaming: Boolean): String {
        if (text.isEmpty()) return ""
        val sb = StringBuilder(text.length)
        var cursor = 0
        for (thinkMatch in COMPLETED_THINK_FOR_SCAN_REGEX.findAll(text)) {
            if (thinkMatch.range.first > cursor) {
                val nonThink = text.substring(cursor, thinkMatch.range.first)
                sb.append(stripToolArtifactsInNonThinkingSpan(nonThink, isStreaming = false))
            }
            sb.append(thinkMatch.value)
            cursor = thinkMatch.range.last + 1
        }
        val tail = text.substring(cursor)
        val openThinkIdx = findEarliestOpenThinkMarkerIndex(tail)
        if (openThinkIdx >= 0) {
            if (openThinkIdx > 0) {
                sb.append(stripToolArtifactsInNonThinkingSpan(tail.substring(0, openThinkIdx), isStreaming = false))
            }
            sb.append(tail.substring(openThinkIdx))
        } else {
            sb.append(stripToolArtifactsInNonThinkingSpan(tail, isStreaming = isStreaming))
        }
        return sb.toString()
    }

    private fun findEarliestOpenThinkMarkerIndex(text: String): Int {
        var earliest = -1
        for (marker in OPEN_THINK_MARKERS) {
            val idx = text.indexOf(marker, ignoreCase = true)
            if (idx >= 0 && (earliest < 0 || idx < earliest)) {
                earliest = idx
            }
        }
        return earliest
    }

    private fun stripToolArtifactsInNonThinkingSpan(span: String, isStreaming: Boolean): String {
        if (span.isEmpty()) return ""
        var cleaned = COMPLETED_TOOL_BLOCK_REGEX.replace(span, "")

        // Remove blocos markdown ```json / ``` que contenham chamada de tool válida
        cleaned = FENCED_CODE_BLOCK_REGEX.replace(cleaned) { match ->
            val parsed = parseToolPayloadFlexible(match.groupValues[1].trim())
            if (parsed != null && parsed.first in SUPPORTED_TOOLS) "" else match.value
        }

        // Remove blocos Gemma 4 mesmo sem regex fixa quando balanceados
        while (true) {
            val gemma = findGemma4ToolCall(cleaned, allowUnclosedAtEnd = false) ?: break
            cleaned = cleaned.removeRange(gemma.startIndex, gemma.endIndex)
        }

        // Remove JSONs puros soltos que correspondam a uma tool suportada
        while (true) {
            val bare = findBareToolJsonCall(cleaned) ?: break
            cleaned = cleaned.removeRange(bare.startIndex, bare.endIndex)
        }

        if (isStreaming) {
            val openTagIdx = findUnclosedToolTagStart(cleaned)
            val openFenceIdx = findUnclosedTripleBacktickStart(cleaned)
            val holdIdx = when {
                openTagIdx >= 0 && openFenceIdx >= 0 -> minOf(openTagIdx, openFenceIdx)
                openTagIdx >= 0 -> openTagIdx
                else -> openFenceIdx
            }
            if (holdIdx >= 0) {
                val shouldHold = if (holdIdx == openFenceIdx && (openTagIdx < 0 || openFenceIdx < openTagIdx)) {
                    looksLikeEmergingToolFence(cleaned.substring(openFenceIdx))
                } else {
                    true
                }
                if (shouldHold) {
                    cleaned = cleaned.substring(0, holdIdx)
                } else {
                    cleaned = TRAILING_PARTIAL_TOOL_PREFIX_REGEX.replace(cleaned, "")
                }
            } else {
                val emergingJsonIdx = findEmergingBareToolJsonStart(cleaned)
                if (emergingJsonIdx >= 0) {
                    cleaned = cleaned.substring(0, emergingJsonIdx)
                } else {
                    cleaned = TRAILING_PARTIAL_TOOL_PREFIX_REGEX.replace(cleaned, "")
                }
            }
        }
        return cleaned
    }

    private fun findUnclosedToolTagStart(text: String): Int {
        val openMarkers = listOf(
            "<tool_call>",
            "<|tool_call|>",
            "<|tool_call_start|>",
            "<tool_call_start>",
            "[TOOL_CALL]",
            "<|tool_call>",
            "<tool_response"
        )
        var earliest = -1
        for (marker in openMarkers) {
            val idx = text.lastIndexOf(marker, ignoreCase = true)
            if (idx >= 0 && (earliest < 0 || idx < earliest)) {
                earliest = idx
            }
        }
        return earliest
    }

    private fun findUnclosedTripleBacktickStart(text: String): Int {
        var idx = 0
        var lastOpen = -1
        while (idx < text.length) {
            val fencePos = text.indexOf("```", idx)
            if (fencePos < 0) break
            lastOpen = if (lastOpen < 0) fencePos else -1
            idx = fencePos + 3
        }
        return lastOpen
    }

    private fun looksLikeEmergingToolFence(afterFence: String): Boolean {
        val newlineIdx = afterFence.indexOf('\n')
        if (newlineIdx < 0) {
            val lang = afterFence.removePrefix("```").trim().lowercase(Locale.US)
            return lang.isEmpty() || "json".startsWith(lang) || "tool_call".startsWith(lang)
        }
        val lang = afterFence.substring(3, newlineIdx).trim().lowercase(Locale.US)
        if (lang.isNotEmpty() && lang != "json" && lang != "tool_call") {
            return false
        }
        val body = afterFence.substring(newlineIdx + 1).trimStart()
        if (body.isEmpty()) return true
        if (!body.startsWith("{")) return lang == "tool_call"
        return looksLikeEmergingToolJson(body)
    }

    private fun findEmergingBareToolJsonStart(text: String): Int {
        var idx = 0
        while (idx < text.length) {
            val openIdx = text.indexOf('{', idx)
            if (openIdx < 0) return -1
            val closeIdx = findMatchingBraceEnd(text, openIdx)
            if (closeIdx != null) {
                idx = closeIdx + 1
                continue
            }
            val tail = text.substring(openIdx)
            if (looksLikeEmergingToolJson(tail)) {
                return openIdx
            }
            return -1
        }
        return -1
    }

    private fun looksLikeEmergingToolJson(partialJson: String): Boolean {
        if (!partialJson.startsWith("{")) return false
        if (partialJson.length > 4096) return false

        var i = 1
        while (i < partialJson.length && partialJson[i].isWhitespace()) i++
        if (i >= partialJson.length) return true // apenas "{" ou "{\n  "

        if (partialJson[i] != '"') return false
        val keyStart = i + 1
        val keyEnd = partialJson.indexOf('"', keyStart)
        if (keyEnd < 0) {
            val partialKey = partialJson.substring(keyStart).lowercase(Locale.US)
            return CANDIDATE_FIRST_JSON_KEYS.any { it.startsWith(partialKey) }
        }
        val firstKey = partialJson.substring(keyStart, keyEnd).lowercase(Locale.US)
        if (firstKey !in CANDIDATE_FIRST_JSON_KEYS) return false

        if (firstKey == "name" || firstKey == "tool" || firstKey == "function") {
            val afterKey = partialJson.substring(keyEnd + 1).trimStart()
            if (afterKey.isEmpty() || afterKey == ":") return true
            if (!afterKey.startsWith(":")) return false
            val afterColon = afterKey.substring(1).trimStart()
            if (afterColon.isEmpty()) return true
            if (afterColon.startsWith("{")) {
                return true
            }
            if (!afterColon.startsWith("\"")) return false
            val valEnd = findJsonStringEnd(afterColon, 0)
            if (valEnd < 0) {
                val partialToolName = afterColon.substring(1).lowercase(Locale.US)
                return SUPPORTED_TOOLS.any { it.startsWith(partialToolName) }
            }
            val toolName = afterColon.substring(1, valEnd)
            return normalizeSupportedToolName(toolName) != null
        }

        // Caso "arguments" ou "type" venha antes de "name"
        val nameFieldMatch = Regex("\"(?:name|tool|function)\"\\s*:\\s*\"([^\"]*)\"").find(partialJson)
        if (nameFieldMatch != null) {
            return normalizeSupportedToolName(nameFieldMatch.groupValues[1]) != null
        }
        return true
    }

    private fun findJsonStringEnd(text: String, quoteStartIdx: Int): Int {
        if (quoteStartIdx < 0 || quoteStartIdx >= text.length || text[quoteStartIdx] != '"') return -1
        var escaped = false
        for (i in (quoteStartIdx + 1) until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                return i
            }
        }
        return -1
    }

    fun formatToolResponseForModel(toolName: String, result: TermuxToolCallResult): String {
        val maxBodyChars = 11_000
        val body = result.rawJsonResult.trim()
        val bounded = if (body.length > maxBodyChars) {
            body.take(maxBodyChars) + "\n...[saída truncada de ${body.length} chars]"
        } else {
            body
        }
        return "<tool_response name=\"$toolName\">\n$bounded\n</tool_response>"
    }

    fun createRunningAction(call: ParsedToolCall): AgentActionLog {
        val args = call.arguments
        val (title, detail) = when (call.toolName) {
            "list_files" -> {
                val dir = args["dirPath"]?.toString()?.takeIf { it.isNotBlank() } ?: "~"
                "Listando pasta ${shortPath(dir)}" to dir
            }
            "read_file" -> {
                val file = args["filePath"]?.toString()?.takeIf { it.isNotBlank() } ?: "arquivo"
                "Abrindo ${fileName(file)}" to shortPath(file)
            }
            "write_file" -> {
                val file = args["filePath"]?.toString()?.takeIf { it.isNotBlank() } ?: "arquivo"
                val append = args["append"] as? Boolean ?: false
                val prefix = if (append) "Anexando em" else "Editando"
                "$prefix ${fileName(file)}" to shortPath(file)
            }
            "delete_path" -> {
                val target = args["targetPath"]?.toString()?.takeIf { it.isNotBlank() } ?: "item"
                "Removendo ${fileName(target)}" to shortPath(target)
            }
            "run_shell" -> {
                val cmd = args["command"]?.toString()?.trim().orEmpty()
                "Executando comando" to cmd.take(80)
            }
            "device_info" -> {
                "Consultando ambiente Termux" to "Sistema e diretórios"
            }
            else -> {
                "Executando ${call.toolName}" to ""
            }
        }
        return AgentActionLog(
            toolName = call.toolName,
            title = title,
            detail = detail,
            status = AgentActionStatus.RUNNING
        )
    }

    fun createCompletedAction(
        running: AgentActionLog,
        call: ParsedToolCall,
        result: TermuxToolCallResult,
        readFileLineCounts: MutableMap<String, Int>
    ): AgentActionLog {
        if (!result.ok) {
            val errTitle = when (call.toolName) {
                "list_files" -> "Falha ao listar pasta"
                "read_file" -> "Falha ao abrir arquivo"
                "write_file" -> "Falha ao gravar arquivo"
                "delete_path" -> "Falha ao remover item"
                "run_shell" -> "Comando falhou"
                "device_info" -> "Falha ao consultar Termux"
                else -> "Falha em ${call.toolName}"
            }
            return running.copy(
                title = errTitle,
                detail = result.errorMessage?.take(120).orEmpty().ifBlank { "Erro desconhecido" },
                status = AgentActionStatus.ERROR,
                durationMs = result.durationMs
            )
        }

        val res = result.resultMap
        val args = call.arguments

        val (title, detail) = when (call.toolName) {
            "list_files" -> {
                val resolvedPath = res["path"]?.toString()
                    ?: args["dirPath"]?.toString()
                    ?: "~"
                val entries = res["entries"] as? List<*>
                val count = entries?.size ?: 0
                val dirs = entries?.count { (it as? Map<*, *>)?.get("type") == "directory" } ?: 0
                val files = (count - dirs).coerceAtLeast(0)
                val countLabel = if (count == 0) {
                    "Pasta vazia"
                } else {
                    buildString {
                        append("$count ")
                        append(if (count == 1) "item" else "itens")
                        if (dirs > 0 || files > 0) {
                            append(" ($dirs pastas, $files arq.)")
                        }
                    }
                }
                "Listou ${shortPath(resolvedPath)}" to countLabel
            }

            "read_file" -> {
                val resolvedPath = res["path"]?.toString()
                    ?: args["filePath"]?.toString()
                    ?: "arquivo"
                val content = res["content"]?.toString().orEmpty()
                val sizeBytes = (res["size"] as? Number)?.toLong() ?: content.toByteArray().size.toLong()
                val lines = countLines(content)
                val truncated = res["truncated"] as? Boolean ?: false
                readFileLineCounts[resolvedPath] = lines
                args["filePath"]?.toString()?.let { readFileLineCounts[it] = lines }

                val detailText = buildString {
                    append("$lines ${if (lines == 1) "linha" else "linhas"} • ${formatBytes(sizeBytes)}")
                    if (truncated) append(" • truncado")
                }
                "Abriu ${fileName(resolvedPath)}" to detailText
            }

            "write_file" -> {
                val resolvedPath = res["path"]?.toString()
                    ?: args["filePath"]?.toString()
                    ?: "arquivo"
                val content = args["content"]?.toString().orEmpty()
                val append = args["append"] as? Boolean ?: false
                val bytesWritten = (res["bytesWritten"] as? Number)?.toLong()
                    ?: content.toByteArray().size.toLong()
                val newLines = countLines(content)
                val prevLines = readFileLineCounts[resolvedPath]
                    ?: args["filePath"]?.toString()?.let { readFileLineCounts[it] }

                val actionVerb = when {
                    append -> "Anexou em"
                    prevLines != null -> "Modificou"
                    else -> "Gravou"
                }
                val lineInfo = when {
                    append -> "+$newLines ${if (newLines == 1) "linha" else "linhas"}"
                    prevLines != null -> {
                        val delta = newLines - prevLines
                        val deltaStr = when {
                            delta > 0 -> "+$delta"
                            delta < 0 -> "$delta"
                            else -> "±0"
                        }
                        "$newLines linhas ($deltaStr)"
                    }
                    else -> "$newLines ${if (newLines == 1) "linha" else "linhas"}"
                }
                if (!append) {
                    readFileLineCounts[resolvedPath] = newLines
                } else if (prevLines != null) {
                    readFileLineCounts[resolvedPath] = prevLines + newLines
                }

                "$actionVerb ${fileName(resolvedPath)}" to "$lineInfo • ${formatBytes(bytesWritten)}"
            }

            "delete_path" -> {
                val deleted = res["deleted"]?.toString()
                    ?: args["targetPath"]?.toString()
                    ?: "item"
                readFileLineCounts.remove(deleted)
                "Removeu ${fileName(deleted)}" to shortPath(deleted)
            }

            "run_shell" -> {
                val cmd = args["command"]?.toString()?.trim().orEmpty()
                val exitCode = (res["exitCode"] as? Number)?.toInt() ?: 0
                val stdout = res["stdout"]?.toString().orEmpty().trim()
                val stderr = res["stderr"]?.toString().orEmpty().trim()
                val outLines = if (stdout.isEmpty()) 0 else countLines(stdout)
                val statusOk = exitCode == 0
                val summary = buildString {
                    append("exit $exitCode")
                    if (outLines > 0) append(" • $outLines ${if (outLines == 1) "linha" else "linhas"}")
                    if (!statusOk && stderr.isNotEmpty()) append(" • ${stderr.lines().first().take(48)}")
                }
                val titlePrefix = if (statusOk) "Executou" else "Comando retornou erro"
                return running.copy(
                    title = "$titlePrefix `${cmd.take(36)}`",
                    detail = summary,
                    status = if (statusOk) AgentActionStatus.SUCCESS else AgentActionStatus.ERROR,
                    durationMs = result.durationMs
                )
            }

            "device_info" -> {
                val platform = res["platform"]?.toString().orEmpty()
                val arch = res["arch"]?.toString().orEmpty()
                val freeMem = (res["freeMemMB"] as? Number)?.toLong()
                val detailParts = buildList {
                    if (platform.isNotBlank() || arch.isNotBlank()) add("$platform/$arch".trim('/'))
                    if (freeMem != null) add("$freeMem MB livres")
                }.joinToString(" • ")
                "Consultou ambiente Termux" to detailParts.ifBlank { "Informações obtidas" }
            }

            else -> "Concluiu ${call.toolName}" to ""
        }

        return running.copy(
            title = title,
            detail = detail,
            status = AgentActionStatus.SUCCESS,
            durationMs = result.durationMs
        )
    }

    private fun countLines(text: String): Int {
        if (text.isEmpty()) return 0
        var lines = 1
        for (i in 0 until text.length) {
            if (text[i] == '\n') lines++
        }
        if (text.endsWith('\n') && lines > 1) lines--
        return lines
    }

    private fun fileName(path: String): String {
        val clean = path.trimEnd('/')
        val idx = clean.lastIndexOf('/')
        return if (idx >= 0 && idx + 1 < clean.length) clean.substring(idx + 1) else clean
    }

    private fun shortPath(path: String): String {
        val trimmed = path.trim()
        if (trimmed.length <= 34) return trimmed
        return "…/${fileName(trimmed)}"
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
