package com.xnotes.core.text

/** Counts words in the editable body, including headings and table cells. */
fun typedNoteWordCount(flow: TextFlow): Int =
    flow.paragraphs.sumOf { paragraph -> word.findAll(paragraph.plainText()).count() }

private val word = Regex("[\\p{L}\\p{N}]+(?:[’'−-][\\p{L}\\p{N}]+)*")
