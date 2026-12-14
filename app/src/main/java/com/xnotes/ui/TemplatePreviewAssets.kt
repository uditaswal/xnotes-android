package com.xnotes.ui

import android.content.Context
import android.content.res.AssetManager
import com.xnotes.core.template.RecentTemplates
import com.xnotes.core.template.TemplateFields
import java.time.LocalDateTime

/** A typed-note template's Markdown with its `{{date}}`-style fields filled for [now]. */
internal fun readMarkdownTemplate(assets: AssetManager, asset: String, now: LocalDateTime = LocalDateTime.now()): String =
    TemplateFields.fill(assets.open("md_templates/$asset").bufferedReader().use { it.readText() }, now)

/**
 * The templates a person made notes from last, kept apart for typed notes (by file name) and
 * handwritten ones (by library key), so each gallery can lead with them.
 */
internal object TemplatePreviewRecents {
    private const val FILE = "template_recents"
    private const val TYPED = "typed"
    private const val PAGES = "pages"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun typed(context: Context): List<String> = RecentTemplates.decode(prefs(context).getString(TYPED, null))

    fun pages(context: Context): List<String> = RecentTemplates.decode(prefs(context).getString(PAGES, null))

    fun recordTyped(context: Context, asset: String) = record(context, TYPED, asset)

    fun recordPage(context: Context, key: String) = record(context, PAGES, key)

    private fun record(context: Context, slot: String, item: String) {
        val p = prefs(context)
        p.edit().putString(slot, RecentTemplates.encode(RecentTemplates.push(RecentTemplates.decode(p.getString(slot, null)), item))).apply()
    }
}
