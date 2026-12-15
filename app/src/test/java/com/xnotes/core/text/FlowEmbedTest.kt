package com.xnotes.core.text

import com.xnotes.core.FakeTextMeasurer
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FlowEmbedTest {
    @Test fun aNestedSourceCanFinishLoadingWithoutEditingItsParent() {
        fun paragraph(text: String) = Paragraph(mutableListOf(Run(text, CharStyle.DEFAULT)))
        val flow = TextFlow().apply { paragraphs.add(paragraph("![[parent]]")) }
        val parent = EmbedContent.Body(listOf(paragraph("![[child]]")))
        var child: EmbedContent = EmbedContent.Loading
        val layout = FlowLayout(FakeTextMeasurer())
        layout.embeds.resolver = EmbedResolver { ref, _ -> if (ref.name == "parent") parent else child }
        fun nested() = layout.layoutPageless(flow, 600.0, 96).pages.single().embeds.single()
            .body!!.pages.single().embeds.single()
        assertNull(nested().body)
        child = EmbedContent.Body(listOf(paragraph("Loaded")))
        assertNotNull(nested().body)
    }
}
