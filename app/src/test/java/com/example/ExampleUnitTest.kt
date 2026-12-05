package com.example

import com.example.data.local.MessageEntity
import com.example.data.local.MessageRole
import com.example.data.repository.detectVisionSupportHint
import com.example.engine.AgentActionLog
import com.example.engine.AgentActionStatus
import com.example.engine.CONTEXT_SIZE_STEPS
import com.example.engine.DEFAULT_STREAMING_UPDATE_INTERVAL_MS
import com.example.engine.EngineRuntimeConfig
import com.example.engine.FlashAttentionMode
import com.example.engine.KvCacheType
import com.example.engine.MAX_STREAMING_UPDATE_INTERVAL_MS
import com.example.engine.MIN_STREAMING_UPDATE_INTERVAL_MS
import com.example.engine.STREAMING_INTERVAL_STEPS_MS
import com.example.engine.TermuxAgentJson
import com.example.engine.TermuxAgentPromptAndParser
import com.example.engine.TermuxToolCallResult
import com.example.engine.clampStreamingUpdateIntervalMs
import com.example.engine.compressHistoryDeterministically
import com.example.engine.estimateRamCeilingContext
import com.example.engine.formatContextTokensLabel
import com.example.engine.formatStreamingIntervalLabel
import com.example.engine.isValidTermuxTunnelUrl
import com.example.engine.normalizeTermuxTunnelUrl
import com.example.engine.splitTextIntoChunks
import com.example.ui.components.MarkdownBlock
import com.example.ui.components.parseMarkdownBlocks
import com.example.ui.components.splitAssistantContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun parseMarkdownBlocks_handlesHeadingsCodeBlocksAndTables() {
    val markdown = """
      # Título principal
      Texto com ==grifo destacado== e **negrito**.

      ```kotlin
      fun hello() = println("ok")
      ```

      | Modelo | Velocidade |
      | --- | --- |
      | Qwen 3.5 | 18 tok/s |
    """.trimIndent()

    val blocks = parseMarkdownBlocks(markdown)
    assertEquals(4, blocks.size)
    assertTrue(blocks[0] is MarkdownBlock.Heading)
    assertTrue(blocks[1] is MarkdownBlock.Paragraph)
    val code = blocks[2] as MarkdownBlock.CodeBlock
    assertEquals("kotlin", code.language)
    assertTrue(code.isClosed)
    val table = blocks[3] as MarkdownBlock.Table
    assertEquals(listOf("Modelo", "Velocidade"), table.headers)
    assertEquals(listOf(listOf("Qwen 3.5", "18 tok/s")), table.rows)
  }

  @Test
  fun splitAssistantContent_transitionsThinkingStateCleanly() {
    val streaming = splitAssistantContent("<think>\nAnalisando passos...", isCurrentlyStreaming = true)
    assertTrue(streaming.isThinking)
    assertTrue(streaming.isThinkingInProgress)
    assertEquals("", streaming.mainBody)

    val completed = splitAssistantContent(
      "<think>\nAnalisando passos...\n</think>\n\nResposta final.",
      isCurrentlyStreaming = true
    )
    assertTrue(completed.isThinking)
    assertFalse(completed.isThinkingInProgress)
    assertEquals("Analisando passos...", completed.collapsibleBody)
    assertEquals("Resposta final.", completed.mainBody)
  }

  @Test
  fun splitTextIntoChunks_preservesAll100KbContentWithoutLoss() {
    val line = "Linha de teste com conteúdo extenso para validar leitura integral de arquivo grande 0123456789.\n"
    val fullText = line.repeat(1150) // > 100 KB
    assertTrue(fullText.length > 100_000)

    val chunks = splitTextIntoChunks(fullText, maxChars = 12_000)
    assertTrue(chunks.size >= 8)
    assertTrue(chunks.all { it.length <= 12_000 })
    assertEquals(fullText, chunks.joinToString(""))
  }

  @Test
  fun engineRuntimeConfig_hasExpectedDefaultsAnd128KContextRange() {
    val defaults = EngineRuntimeConfig()
    assertEquals("F16", defaults.kvCacheTypeK)
    assertEquals("F16", defaults.kvCacheTypeV)
    assertEquals("ENABLED", defaults.flashAttentionMode)
    assertTrue(defaults.useJinjaTemplate)
    assertEquals(8192, defaults.contextLength)
    assertEquals(0, defaults.threadCountOverride)
    assertTrue(defaults.pinBigCoresAffinity)
    assertTrue(defaults.useExtraBufts)
    assertFalse(defaults.useMlock)
    assertEquals(131072, CONTEXT_SIZE_STEPS.last())
    assertEquals("8K", formatContextTokensLabel(8192))
    assertEquals("128K", formatContextTokensLabel(131072))
    assertEquals(listOf("F16", "Q8_0", "Q5_1", "Q5_0", "Q4_1", "Q4_0"), KvCacheType.entries.map { it.id })
    assertEquals(listOf("AUTO", "ENABLED", "DISABLED"), FlashAttentionMode.entries.map { it.id })
  }

  @Test
  fun estimateRamCeilingContext_scalesWithMemoryAndKvQuantization() {
    val lowRamF16 = estimateRamCeilingContext(
      availMb = 900L,
      totalMb = 4096L,
      modelMb = 1400L,
      isModelAlreadyMapped = true,
      kvK = "F16",
      kvV = "F16",
      flashAttnMode = "AUTO"
    )
    val lowRamQ4 = estimateRamCeilingContext(
      availMb = 900L,
      totalMb = 4096L,
      modelMb = 1400L,
      isModelAlreadyMapped = true,
      kvK = "Q4_0",
      kvV = "Q4_0",
      flashAttnMode = "AUTO"
    )
    assertTrue(lowRamQ4 >= lowRamF16)
    assertTrue(lowRamF16 in 4096..32768)

    val highRamCeiling = estimateRamCeilingContext(
      availMb = 6400L,
      totalMb = 12288L,
      modelMb = 1600L,
      isModelAlreadyMapped = true,
      kvK = "Q8_0",
      kvV = "Q8_0",
      flashAttnMode = "ENABLED"
    )
    assertEquals(131072, highRamCeiling)
  }

  @Test
  fun compressHistoryDeterministically_stripsThinkTagsAndBoundsOutput() {
    val older = listOf(
      MessageEntity(
        conversationId = "c1",
        role = MessageRole.USER,
        content = "Analise meu código Kotlin por favor."
      ),
      MessageEntity(
        conversationId = "c1",
        role = MessageRole.ASSISTANT,
        content = "<think>raciocínio interno longo</think>Encontrei dois pontos de melhoria na arquitetura."
      )
    )
    val compressed = compressHistoryDeterministically(older, maxChars = 400)
    assertTrue(compressed.contains("Usuário:"))
    assertTrue(compressed.contains("Assistente:"))
    assertFalse(compressed.contains("raciocínio interno longo"))
    assertTrue(compressed.length <= 400)
  }

  @Test
  fun streamingUpdateInterval_clampsAndFormatsExpectedRange() {
    assertEquals(100L, MIN_STREAMING_UPDATE_INTERVAL_MS)
    assertEquals(10_000L, MAX_STREAMING_UPDATE_INTERVAL_MS)
    assertEquals(1000L, DEFAULT_STREAMING_UPDATE_INTERVAL_MS)
    assertEquals(100L, STREAMING_INTERVAL_STEPS_MS.first())
    assertEquals(10_000L, STREAMING_INTERVAL_STEPS_MS.last())
    assertEquals(100L, clampStreamingUpdateIntervalMs(10L))
    assertEquals(10_000L, clampStreamingUpdateIntervalMs(30_000L))
    assertEquals("100 ms", formatStreamingIntervalLabel(100L))
    assertEquals("1 s", formatStreamingIntervalLabel(1000L))
    assertEquals("1.5 s", formatStreamingIntervalLabel(1500L))
    assertEquals("10 s", formatStreamingIntervalLabel(10_000L))
  }

  @Test
  fun detectVisionSupportHint_recognizesOmniVlAndIntegratedModels() {
    assertTrue(detectVisionSupportHint("Qwen2.5-Omni-3B-Q4_K_M"))
    assertTrue(detectVisionSupportHint("Model-Omini-2B-Q8_0"))
    assertTrue(detectVisionSupportHint("Qwen3-VL-2B-Instruct-Q4_K_M"))
    assertTrue(detectVisionSupportHint("MiniCPM-V-2_6-Q4_K_M"))
    assertTrue(detectVisionSupportHint("gemma-3n-E2B-it-Q4_K_M"))
    assertTrue(detectVisionSupportHint("gemma-4-E2B-it-Q4_K_M"))
    assertTrue(detectVisionSupportHint("gemma-4-E4B-it-Q4_K_M"))
    assertFalse(detectVisionSupportHint("gemma-3-1b-it-Q4_K_M"))
    assertFalse(detectVisionSupportHint("Llama-3.2-3B-Instruct-Q4_K_M"))
  }

  @Test
  fun splitAssistantContent_handlesGemma4ChannelThinkingAndEmptyStubs() {
    val prefixPending = splitAssistantContent("<|channel>", isCurrentlyStreaming = true)
    assertTrue(prefixPending.isThinking)
    assertTrue(prefixPending.isThinkingInProgress)
    assertEquals("", prefixPending.mainBody)

    val streaming = splitAssistantContent(
      "<|channel>thought\nAvaliando opções para o Gemma E2B...",
      isCurrentlyStreaming = true
    )
    assertTrue(streaming.isThinking)
    assertTrue(streaming.isThinkingInProgress)
    assertEquals("Avaliando opções para o Gemma E2B...", streaming.collapsibleBody)
    assertEquals("", streaming.mainBody)

    val completed = splitAssistantContent(
      "<|channel>thought\nPasso 1\nPasso 2\n<channel|>\nResposta final do Gemma 4.",
      isCurrentlyStreaming = false
    )
    assertTrue(completed.isThinking)
    assertFalse(completed.isThinkingInProgress)
    assertEquals("Passo 1\nPasso 2", completed.collapsibleBody)
    assertEquals("Resposta final do Gemma 4.", completed.mainBody)

    val emptyStub = splitAssistantContent(
      "<|channel>thought\n<channel|>\nResposta direta sem pensamento.",
      isCurrentlyStreaming = false
    )
    assertFalse(emptyStub.isThinking)
    assertFalse(emptyStub.isThinkingInProgress)
    assertEquals("Resposta direta sem pensamento.", emptyStub.mainBody)

    val harmony = splitAssistantContent(
      "<|channel|>analysis<|message|>Raciocínio interno.<|end|><|start|>assistant<|channel|>final<|message|>Resposta Harmony.",
      isCurrentlyStreaming = false
    )
    assertTrue(harmony.isThinking)
    assertEquals("Raciocínio interno.", harmony.collapsibleBody)
    assertEquals("Resposta Harmony.", harmony.mainBody)
  }

  @Test
  fun compressHistoryDeterministically_stripsGemmaChannelThinkingBlocks() {
    val older = listOf(
      MessageEntity(
        conversationId = "c2",
        role = MessageRole.USER,
        content = "Explique coroutineScope."
      ),
      MessageEntity(
        conversationId = "c2",
        role = MessageRole.ASSISTANT,
        content = "<|channel>thought\nPensamento secreto Gemma E2B\n<channel|>\ncoroutineScope cria um escopo filho estruturado."
      )
    )
    val compressed = compressHistoryDeterministically(older, maxChars = 400)
    assertFalse(compressed.contains("Pensamento secreto Gemma E2B"))
    assertFalse(compressed.contains("<|channel>"))
    assertFalse(compressed.contains("<channel|>"))
    assertTrue(compressed.contains("coroutineScope cria um escopo filho estruturado."))
  }

  @Test
  fun termuxTunnelUrl_normalizesAndValidatesCorrectly() {
    assertEquals(
      "https://abc-xyz.trycloudflare.com",
      normalizeTermuxTunnelUrl("  abc-xyz.trycloudflare.com/mcp/  ")
    )
    assertEquals(
      "https://abc-xyz.trycloudflare.com",
      normalizeTermuxTunnelUrl("https://abc-xyz.trycloudflare.com/health")
    )
    assertEquals(
      "http://127.0.0.1:8765",
      normalizeTermuxTunnelUrl("127.0.0.1:8765/call")
    )
    assertTrue(isValidTermuxTunnelUrl("https://abc-xyz.trycloudflare.com/mcp"))
    assertTrue(isValidTermuxTunnelUrl("localhost:8765"))
    assertFalse(isValidTermuxTunnelUrl(""))
    assertFalse(isValidTermuxTunnelUrl("url invalida com espacos"))
    assertFalse(isValidTermuxTunnelUrl("apenasword"))
  }

  @Test
  fun termuxAgentJson_roundTripsMapsAndActionLogsWithEscaping() {
    val payload = mapOf(
      "name" to "write_file",
      "args" to mapOf(
        "filePath" to "~/teste.py",
        "content" to "print(\"olá\\nmundo\")\n",
        "append" to false,
        "count" to 2
      )
    )
    val encoded = TermuxAgentJson.encodeMap(payload)
    val decoded = TermuxAgentJson.parseObject(encoded)
    assertNotNull(decoded)
    assertEquals("write_file", decoded?.get("name"))
    val args = decoded?.get("args") as? Map<*, *>
    assertEquals("~/teste.py", args?.get("filePath"))
    assertEquals("print(\"olá\\nmundo\")\n", args?.get("content"))
    assertEquals(false, args?.get("append"))
    assertEquals(2L, args?.get("count"))

    val actions = listOf(
      AgentActionLog(
        id = "a1",
        toolName = "read_file",
        title = "Abriu app.py",
        detail = "42 linhas • 1.2 KB",
        status = AgentActionStatus.SUCCESS,
        durationMs = 135L,
        timestampMs = 1700000000L
      ),
      AgentActionLog(
        id = "a2",
        toolName = "run_shell",
        title = "Comando falhou",
        detail = "exit 1",
        status = AgentActionStatus.ERROR,
        durationMs = 88L,
        timestampMs = 1700000100L
      )
    )
    val actionsJson = TermuxAgentJson.encodeAgentActions(actions)
    val restored = TermuxAgentJson.decodeAgentActions(actionsJson)
    assertEquals(2, restored.size)
    assertEquals(actions[0].title, restored[0].title)
    assertEquals(AgentActionStatus.SUCCESS, restored[0].status)
    assertEquals(AgentActionStatus.ERROR, restored[1].status)
    assertEquals(135L, restored[0].durationMs)
  }

  @Test
  fun termuxAgentPromptAndParser_extractsToolCallsAndIgnoresInsideThinking() {
    val sysPrompt = TermuxAgentPromptAndParser.buildAgenticSystemPrompt("Responda sempre em PT-BR.")
    assertTrue(sysPrompt.contains("Responda sempre em PT-BR."))
    TermuxAgentPromptAndParser.SUPPORTED_TOOLS.forEach { toolName ->
      assertTrue("Prompt deve listar $toolName", sysPrompt.contains(toolName))
    }

    // Não deve disparar enquanto <think> ou <|channel>thought estiver aberto
    val insideOpenThink = "<think>\nVou chamar <tool_call>{\"name\":\"list_files\",\"arguments\":{}}</tool_call>"
    assertNull(TermuxAgentPromptAndParser.extractNextToolCall(insideOpenThink))

    val insideGemmaChannel = "<|channel>thought\n<|tool_call>call:device_info{}<tool_call|>"
    assertNull(TermuxAgentPromptAndParser.extractNextToolCall(insideGemmaChannel))

    // XML <tool_call> padrão após fechar thinking
    val xmlOutput = """
      <think>Preciso ver a pasta inicial.</think>
      <tool_call>
      {"name": "list_files", "arguments": {"dirPath": "~/projetos"}}
      </tool_call>
    """.trimIndent()
    val xmlCall = TermuxAgentPromptAndParser.extractNextToolCall(xmlOutput)
    assertNotNull(xmlCall)
    assertEquals("list_files", xmlCall?.toolName)
    assertEquals("~/projetos", xmlCall?.arguments?.get("dirPath"))

    // Formato nativo Gemma 4 fora do canal de pensamento
    val gemmaOutput = "<|channel>thought\nChecando ambiente.\n<channel|><|tool_call>call:run_shell{command:\"ls -la\"}<tool_call|>"
    val gemmaCall = TermuxAgentPromptAndParser.extractNextToolCall(gemmaOutput)
    assertNotNull(gemmaCall)
    assertEquals("run_shell", gemmaCall?.toolName)
    assertEquals("ls -la", gemmaCall?.arguments?.get("command"))

    // Limpeza visual durante streaming e finalização
    val partialStream = "Vou verificar agora.\n<tool_call>\n{\"name\":\"read_file\""
    assertEquals("Vou verificar agora.\n", TermuxAgentPromptAndParser.stripToolCallArtifacts(partialStream, isStreaming = true))

    val fullWithTool = "Analisando arquivos...\n<tool_call>\n{\"name\":\"device_info\",\"arguments\":{}}\n</tool_call>\nPronto."
    assertEquals(
      "Analisando arquivos...\n\nPronto.",
      TermuxAgentPromptAndParser.stripToolCallArtifacts(fullWithTool, isStreaming = false)
    )
  }

  @Test
  fun termuxAgentPromptAndParser_tracksLineCountDeltasAndShellStatuses() {
    val lineCache = mutableMapOf<String, Int>()
    val readCall = TermuxAgentPromptAndParser.extractNextToolCall(
      "<tool_call>{\"name\":\"read_file\",\"arguments\":{\"filePath\":\"~/notes.txt\"}}</tool_call>"
    )!!
    val runningRead = TermuxAgentPromptAndParser.createRunningAction(readCall)
    assertEquals(AgentActionStatus.RUNNING, runningRead.status)
    assertTrue(runningRead.title.contains("notes.txt"))

    val completedRead = TermuxAgentPromptAndParser.createCompletedAction(
      running = runningRead,
      call = readCall,
      result = TermuxToolCallResult(
        ok = true,
        rawJsonResult = "{}",
        resultMap = mapOf(
          "ok" to true,
          "path" to "/data/data/com.termux/files/home/notes.txt",
          "size" to 25L,
          "content" to "linha1\nlinha2\nlinha3\n",
          "truncated" to false
        ),
        durationMs = 42L
      ),
      readFileLineCounts = lineCache
    )
    assertEquals(AgentActionStatus.SUCCESS, completedRead.status)
    assertEquals("Abriu notes.txt", completedRead.title)
    assertTrue(completedRead.detail.contains("3 linhas"))

    val writeCall = TermuxAgentPromptAndParser.extractNextToolCall(
      "<tool_call>{\"name\":\"write_file\",\"arguments\":{\"filePath\":\"~/notes.txt\",\"content\":\"a\\nb\\nc\\nd\\ne\\n\"}}</tool_call>"
    )!!
    val runningWrite = TermuxAgentPromptAndParser.createRunningAction(writeCall)
    val completedWrite = TermuxAgentPromptAndParser.createCompletedAction(
      running = runningWrite,
      call = writeCall,
      result = TermuxToolCallResult(
        ok = true,
        rawJsonResult = "{}",
        resultMap = mapOf(
          "ok" to true,
          "path" to "/data/data/com.termux/files/home/notes.txt",
          "bytesWritten" to 10L
        ),
        durationMs = 19L
      ),
      readFileLineCounts = lineCache
    )
    assertEquals(AgentActionStatus.SUCCESS, completedWrite.status)
    assertEquals("Modificou notes.txt", completedWrite.title)
    assertTrue(completedWrite.detail.contains("5 linhas (+2)"))

    val shellCall = TermuxAgentPromptAndParser.extractNextToolCall(
      "<tool_call>{\"name\":\"run_shell\",\"arguments\":{\"command\":\"cat inexistente\"}}</tool_call>"
    )!!
    val runningShell = TermuxAgentPromptAndParser.createRunningAction(shellCall)
    val failedShell = TermuxAgentPromptAndParser.createCompletedAction(
      running = runningShell,
      call = shellCall,
      result = TermuxToolCallResult(
        ok = true,
        rawJsonResult = "{}",
        resultMap = mapOf(
          "ok" to false,
          "exitCode" to 1,
          "stdout" to "",
          "stderr" to "cat: inexistente: No such file or directory"
        ),
        durationMs = 15L
      ),
      readFileLineCounts = lineCache
    )
    assertEquals(AgentActionStatus.ERROR, failedShell.status)
    assertTrue(failedShell.detail.contains("exit 1"))
  }

  @Test
  fun termuxAgentPromptAndParser_handlesBareJsonLfm3TagsAndStreamingSuppression() {
    // 1. Caso exato do screenshot (LFM3 1.7B): JSON puro após fechar thinking, sem tag <tool_call>
    val lfm3ScreenshotOutput = """
      <think>
      O usuário quer listar o diretório inicial no Termux.
      </think>
      {
        "name": "list_files",
        "arguments": {
          "dirPath": "~"
        }
      }
    """.trimIndent()
    val bareCall = TermuxAgentPromptAndParser.extractNextToolCall(lfm3ScreenshotOutput)
    assertNotNull(bareCall)
    assertEquals("list_files", bareCall?.toolName)
    assertEquals("~", bareCall?.arguments?.get("dirPath"))
    assertEquals(
      "<think>\nO usuário quer listar o diretório inicial no Termux.\n</think>\n",
      TermuxAgentPromptAndParser.stripToolCallArtifacts(lfm3ScreenshotOutput, isStreaming = false)
    )

    // 2. Supressão durante streaming quando JSON puro de tool começa a aparecer
    val streamingPrefix1 = "<think>Ok</think>\n{\n  \"name\": \"list_"
    assertEquals(
      "<think>Ok</think>\n",
      TermuxAgentPromptAndParser.stripToolCallArtifacts(streamingPrefix1, isStreaming = true)
    )

    // 3. JSON comum (não é ferramenta) NÃO deve ser bloqueado nem removido
    val normalJson = "Exemplo de payload:\n{\"name\": \"Maria\", \"city\": \"SP\"}"
    assertNull(TermuxAgentPromptAndParser.extractNextToolCall(normalJson))
    assertEquals(normalJson, TermuxAgentPromptAndParser.stripToolCallArtifacts(normalJson, isStreaming = true))
    assertEquals(normalJson, TermuxAgentPromptAndParser.stripToolCallArtifacts(normalJson, isStreaming = false))

    // 4. Bloco ```kotlin fechado normal NÃO deve ser truncado durante streaming
    val normalKotlinCode = "Código:\n```kotlin\nfun ok() = 1\n```\nPronto."
    assertEquals(
      normalKotlinCode,
      TermuxAgentPromptAndParser.stripToolCallArtifacts(normalKotlinCode, isStreaming = true)
    )

    // 5. Formato nativo LFM3 (<|tool_call_start|>...<|tool_call_end|>) com JSON e com chamada Pythonic
    val lfmNativeJson = "<|tool_call_start|>{\"name\":\"device_info\",\"arguments\":{}}<|tool_call_end|>"
    val lfmJsonCall = TermuxAgentPromptAndParser.extractNextToolCall(lfmNativeJson)
    assertNotNull(lfmJsonCall)
    assertEquals("device_info", lfmJsonCall?.toolName)
    assertEquals("", TermuxAgentPromptAndParser.stripToolCallArtifacts(lfmNativeJson, isStreaming = false))

    val lfmPythonic = "<|tool_call_start|>[read_file(filePath=\"~/notas.txt\", maxChars=4000)]<|tool_call_end|>"
    val lfmPyCall = TermuxAgentPromptAndParser.extractNextToolCall(lfmPythonic)
    assertNotNull(lfmPyCall)
    assertEquals("read_file", lfmPyCall?.toolName)
    assertEquals("~/notas.txt", lfmPyCall?.arguments?.get("filePath"))
    assertEquals(4000L, lfmPyCall?.arguments?.get("maxChars"))
    assertEquals("", TermuxAgentPromptAndParser.stripToolCallArtifacts(lfmPythonic, isStreaming = false))

    // 6. Bloco sem tag de fechamento em fim de geração (EOG)
    val unclosedAtEog = "<tool_call>\n{\"name\":\"list_files\",\"arguments\":{\"dirPath\":\"/sdcard\"}}"
    assertNull(TermuxAgentPromptAndParser.extractNextToolCall(unclosedAtEog, allowUnclosedAtEnd = false))
    val recoveredEog = TermuxAgentPromptAndParser.extractNextToolCall(unclosedAtEog, allowUnclosedAtEnd = true)
    assertNotNull(recoveredEog)
    assertEquals("list_files", recoveredEog?.toolName)
    assertEquals("/sdcard", recoveredEog?.arguments?.get("dirPath"))
  }
}
