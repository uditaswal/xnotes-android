package com.xnotes.core.template

import com.xnotes.format.TemplateReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateStarterTest {
    @Test fun startersReadAsTheRequestedKindAndDrawTheirPattern() {
        for (kind in TemplateKind.entries) {
            for (pattern in TemplateStarter.Pattern.entries) {
                val template = TemplateReader.read(TemplateStarter.json(kind, pattern))
                assertEquals(kind, template.kind)
                assertEquals("My template", template.name)
                if (pattern == TemplateStarter.Pattern.BLANK) {
                    assertTrue(template.root.children.isEmpty())
                } else {
                    assertFalse(template.root.children.isEmpty())
                    assertEquals("spacing", template.spacingParam?.name)
                    assertTrue(template.usesInk)
                }
            }
        }
    }
}
