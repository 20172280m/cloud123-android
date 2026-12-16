package com.cloud123.app.ui.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewModelsTest {
    @Test
    fun readingFormatFollowsHarmonyWhitelist() {
        assertEquals(ReadingFormat.MARKDOWN, readingFormatOf("README.md"))
        assertEquals(ReadingFormat.JSON, readingFormatOf("data.json"))
        assertEquals(ReadingFormat.STRUCTURED, readingFormatOf("AndroidManifest.xml"))
        assertEquals(ReadingFormat.STRUCTURED, readingFormatOf("config.yaml"))
        assertEquals(ReadingFormat.NFO, readingFormatOf("Inception.nfo"))
        assertEquals(ReadingFormat.CODE, readingFormatOf("Main.kt"))
        assertEquals(ReadingFormat.CODE, readingFormatOf("Makefile"))
        assertEquals(ReadingFormat.PLAIN, readingFormatOf("notes.txt"))
        assertEquals(ReadingFormat.UNSUPPORTED, readingFormatOf("archive.bin"))
    }

    @Test
    fun markdownParsesBlocks() {
        val source = """
            # 标题

            一段 **粗体** 和 `代码`。

            > 引用
            > 第二行

            - 项目一
              - [x] 已完成
            1. 有序

            ```kotlin
            val x = 1
            ```

            | 名称 | 年份 |
            | --- | --- |
            | 盗梦空间 | 2010 |
        """.trimIndent()
        val blocks = parseMarkdown(source)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.level == 1 && it.text == "标题" })
        assertTrue(blocks.any { it is MarkdownBlock.Paragraph && it.text.contains("粗体") })
        assertTrue(blocks.any { it is MarkdownBlock.Quote && it.text.contains("引用") })
        assertTrue(blocks.count { it is MarkdownBlock.ListItem } >= 3)
        assertTrue(blocks.any { it is MarkdownBlock.ListItem && it.checked == true && it.text == "已完成" })
        assertTrue(blocks.any { it is MarkdownBlock.Code && it.language == "kotlin" && it.code.contains("val x") })
        val table = blocks.filterIsInstance<MarkdownBlock.Table>().single()
        assertEquals(listOf("名称", "年份"), table.header)
        assertEquals("盗梦空间", table.rows.first().first())
    }

    @Test
    fun codeHighlighterSplitsRoles() {
        val highlighter = CodeHighlighter(CodeLanguage.CLIKE)
        val tokens = highlighter.highlight("val name = \"cloud123\" // 注释")
        assertTrue(tokens.any { it.role == CodeTokenRole.KEYWORD && it.text == "val" })
        assertTrue(tokens.any { it.role == CodeTokenRole.STRING && it.text == "\"cloud123\"" })
        assertTrue(tokens.any { it.role == CodeTokenRole.COMMENT && it.text.startsWith("//") })

        val python = CodeHighlighter(CodeLanguage.PYTHON)
        val pyTokens = python.highlight("def hello(): # note")
        assertTrue(pyTokens.any { it.role == CodeTokenRole.KEYWORD && it.text == "def" })
        assertTrue(pyTokens.any { it.role == CodeTokenRole.FUNCTION && it.text == "hello" })
        assertTrue(pyTokens.any { it.role == CodeTokenRole.COMMENT })
    }

    @Test
    fun jsonAndXmlBuildTrees() {
        val json = parseJsonTree("""{"name":"123","items":[1,2,{"ok":true}]}""")
        assertNotNull(json)
        assertEquals("JSON", json!!.root.label)
        assertTrue(json.root.children.any { it.label == "items" && it.children.size == 3 })

        val xml = parseXmlTree("<root><item id=\"1\">hello</item><empty/></root>")
        assertNotNull(xml)
        assertEquals("root", xml!!.root.label)
        assertTrue(xml.root.children.any { it.label == "item" && it.value.contains("hello") })
    }

    @Test
    fun yamlBuildsIndentedTree() {
        val doc = parseYamlTree(
            """
            server:
              port: 8080
              hosts:
                - a
                - b
            debug: true
            """.trimIndent(),
        )
        assertNotNull(doc)
        val server = doc!!.root.children.first { it.label == "server" }
        assertTrue(server.children.any { it.label == "port" && it.value == "8080" })
        assertTrue(doc.root.children.any { it.label == "debug" && it.value == "true" })
    }

    @Test
    fun nfoParsesMovieCard() {
        val nfo = parseNfo(
            """
            <movie>
              <title>盗梦空间</title>
              <originaltitle>Inception</originaltitle>
              <year>2010</year>
              <rating>8.4</rating>
              <genre>科幻</genre>
              <genre>悬疑</genre>
              <runtime>148</runtime>
              <director>克里斯托弗·诺兰</director>
              <actor><name>莱昂纳多·迪卡普里奥</name><role>柯布</role></actor>
              <plot>梦境窃贼的故事。</plot>
            </movie>
            """.trimIndent(),
        )
        assertNotNull(nfo)
        assertEquals("盗梦空间", nfo!!.title)
        assertEquals("2010", nfo.year)
        assertTrue(nfo.genres.contains("科幻"))
        assertTrue(nfo.actors.contains("莱昂纳多"))
        assertTrue(nfo.plot.contains("梦境"))
    }
}
