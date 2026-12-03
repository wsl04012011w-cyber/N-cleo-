package com.example

import com.example.data.local.MessageEntity
import com.example.data.local.MessageRole
import com.example.engine.CONTEXT_SIZE_STEPS
import com.example.engine.EngineRuntimeConfig
import com.example.engine.FlashAttentionMode
import com.example.engine.KvCacheType
import com.example.engine.ThinkingCapability
import com.example.engine.resolveEffectiveThinkingMode
import com.example.engine.compressHistoryDeterministically
import com.example.engine.estimateRamCeilingContext
import com.example.engine.formatContextTokensLabel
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
  fun resolveEffectiveThinkingMode_usesModelDefaultForFirstRequest() {
    val qwenThinking = ThinkingCapability(
      supportedModes = listOf("off", "on"),
      defaultMode = "on"
    )

    assertEquals("on", resolveEffectiveThinkingMode("auto", qwenThinking))
    assertEquals("off", resolveEffectiveThinkingMode("off", qwenThinking))
    assertEquals("off", resolveEffectiveThinkingMode("auto", ThinkingCapability()))
  }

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
}
