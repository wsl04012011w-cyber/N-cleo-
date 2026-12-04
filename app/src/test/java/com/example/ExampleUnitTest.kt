package com.example

import com.example.data.local.MessageEntity
import com.example.data.local.MessageRole
import com.example.data.repository.detectVisionSupportHint
import com.example.engine.CONTEXT_SIZE_STEPS
import com.example.engine.DEFAULT_STREAMING_UPDATE_INTERVAL_MS
import com.example.engine.EngineRuntimeConfig
import com.example.engine.FlashAttentionMode
import com.example.engine.KvCacheType
import com.example.engine.MAX_STREAMING_UPDATE_INTERVAL_MS
import com.example.engine.MIN_STREAMING_UPDATE_INTERVAL_MS
import com.example.engine.STREAMING_INTERVAL_STEPS_MS
import com.example.engine.clampStreamingUpdateIntervalMs
import com.example.engine.compressHistoryDeterministically
import com.example.engine.estimateRamCeilingContext
import com.example.engine.formatContextTokensLabel
import com.example.engine.formatStreamingIntervalLabel
import com.example.engine.splitTextIntoChunks
import com.example.ui.components.MarkdownBlock
import com.example.ui.components.parseMarkdownBlocks
import com.example.ui.components.splitAssistantContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
