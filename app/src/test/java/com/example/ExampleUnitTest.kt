package com.example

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
}
