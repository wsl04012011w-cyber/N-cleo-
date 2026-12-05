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
        "```tool_call" to "```"
    )

    private val GEMMA4_TOOL_CALL_REGEX = Regex(
        "<\\|tool_call>call:([a-zA-Z0-9_]+)\\{([\\s\\S]*?)\\}<tool_call\\|>"
    )

    private val COMPLETED_TOOL_BLOCK_REGEX = Regex(
        "<tool_call>[\\s\\S]*?</tool_call>|<\\|tool_call\\|>[\\s\\S]*?<\\|/tool_call\\|>|<\\|tool_call>call:[\\s\\S]*?<tool_call\\|>|<tool_response[^>]*>[\\s\\S]*?</tool_response>|```tool_call\\b[\\s\\S]*?```",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_PARTIAL_TOOL_PREFIX_REGEX = Regex(
        "(?:<\\|?(?:tool(?:_call)?|/tool_call|tool_response)?|```(?:tool_call)?)\\s*$",
        RegexOption.IGNORE_CASE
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

    fun extractNextToolCall(rawAssistantOutput: String): ParsedToolCall? {
        if (rawAssistantOutput.isBlank()) return null
        val scanTarget = stripThinkingForToolScan(rawAssistantOutput)
        if (scanTarget.isBlank()) return null

        // 1. Tags explícitas <tool_call>...</tool_call>, <|tool_call|>...<|/tool_call|>, ```tool_call...```
        var earliestMatch: ParsedToolCall? = null
        for ((openTag, closeTag) in TOOL_CALL_TAG_PAIRS) {
            val openIdx = scanTarget.indexOf(openTag, ignoreCase = true)
            if (openIdx < 0) continue
            val afterOpen = openIdx + openTag.length
            val closeIdx = scanTarget.indexOf(closeTag, startIndex = afterOpen, ignoreCase = true)
            if (closeIdx < 0) continue

            val inner = scanTarget.substring(afterOpen, closeIdx).trim()
            val parsed = parseToolJsonPayload(inner)
            if (parsed != null) {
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

        // 2. Formato nativo Gemma 4 (<|tool_call>call:tool_name{...}<tool_call|>)
        val gemmaMatch = GEMMA4_TOOL_CALL_REGEX.find(scanTarget)
        if (gemmaMatch != null) {
            val name = gemmaMatch.groupValues[1].trim()
            val body = gemmaMatch.groupValues[2]
            if (name in SUPPORTED_TOOLS) {
                val args = parseGemma4CallBody(body)
                return ParsedToolCall(
                    toolName = name,
                    arguments = args,
                    rawBlock = gemmaMatch.value,
                    startIndex = gemmaMatch.range.first,
                    endIndex = gemmaMatch.range.last + 1
                )
            }
        }

        // 3. Fallback: bloco ```json { "name": "...", "arguments": {...} } ```
        val jsonFenceRegex = Regex("```json\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        for (match in jsonFenceRegex.findAll(scanTarget)) {
            val parsed = parseToolJsonPayload(match.groupValues[1].trim())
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

        return null
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseToolJsonPayload(rawJson: String): Pair<String, Map<String, Any?>>? {
        val jsonStart = rawJson.indexOf('{')
        val jsonEnd = rawJson.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd <= jsonStart) return null
        val jsonSlice = rawJson.substring(jsonStart, jsonEnd + 1)
        val obj = TermuxAgentJson.parseObject(jsonSlice) ?: return null
        val name = (obj["name"] ?: obj["tool"] ?: obj["function"])?.toString()?.trim().orEmpty()
        if (name.isBlank()) return null
        val argsAny = obj["arguments"] ?: obj["args"] ?: obj["parameters"]
        val argsMap = when (argsAny) {
            is Map<*, *> -> argsAny.entries
                .mapNotNull { (k, v) -> k?.toString()?.let { it to v } }
                .toMap()
            is String -> TermuxAgentJson.parseObject(argsAny) ?: emptyMap()
            else -> emptyMap()
        }
        return name to argsMap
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
        var cleaned = COMPLETED_TOOL_BLOCK_REGEX.replace(text, "")
        if (isStreaming) {
            val openIdx = findUnclosedToolTagStart(cleaned)
            if (openIdx >= 0) {
                cleaned = cleaned.substring(0, openIdx)
            } else {
                cleaned = TRAILING_PARTIAL_TOOL_PREFIX_REGEX.replace(cleaned, "")
            }
        }
        return cleaned
    }

    private fun findUnclosedToolTagStart(text: String): Int {
        val openMarkers = listOf("<tool_call>", "<|tool_call|>", "<|tool_call>", "<tool_response", "```tool_call")
        var earliest = -1
        for (marker in openMarkers) {
            val idx = text.lastIndexOf(marker, ignoreCase = true)
            if (idx >= 0 && (earliest < 0 || idx < earliest)) {
                earliest = idx
            }
        }
        return earliest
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
