package com.example

import com.example.engine.EngineRuntimeConfig
import com.example.engine.FlashAttentionMode
import com.example.engine.KvCacheType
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
  fun engineRuntimeConfig_hasExpectedDefaultsAndSupportedKvTypes() {
    val defaults = EngineRuntimeConfig()
    assertEquals("F16", defaults.kvCacheTypeK)
    assertEquals("F16", defaults.kvCacheTypeV)
    assertEquals("AUTO", defaults.flashAttentionMode)
    assertTrue(defaults.useJinjaTemplate)
    assertEquals(listOf("F16", "Q8_0", "Q5_1", "Q5_0", "Q4_1", "Q4_0"), KvCacheType.entries.map { it.id })
    assertEquals(listOf("AUTO", "ENABLED", "DISABLED"), FlashAttentionMode.entries.map { it.id })
  }
}
