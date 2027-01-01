package com.music.laya.desktop

import com.music.laya.data.LosslessStatus
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertTrue

class DesktopLosslessLabelsTest {
    @Test
    fun everyLosslessStatusHasALabelInEachCatalogue() {
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        DesktopStrings.available.filter { it.tag.isNotBlank() }.forEach { language ->
            val path = "/strings/${language.tag}.xml"
            val document = requireNotNull(javaClass.getResourceAsStream(path)).use { parser.parse(it) }
            val strings = document.getElementsByTagName("string")
            val labels = (0 until strings.length).mapNotNull { index ->
                val row = strings.item(index)
                row.attributes.getNamedItem("name")?.nodeValue?.takeIf { row.textContent.isNotBlank() }
            }.toSet()
            for (status in LosslessStatus.entries) {
                val key = "lossless_status_${status.name.lowercase()}"
                assertTrue(key in labels, "$key is missing from $path")
            }
        }
    }
}
