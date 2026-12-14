package com.xnotes.core.template

/** The shelves of the template gallery. [id] doubles as the tag on the handwritten templates. */
enum class TemplateCategory(val id: String) {
    PLANNING("planning"),
    WORK("work"),
    STUDY("study"),
    LIFE("life"),
    LEGAL("legal"),
}

/**
 * The templates the app ships, each as a typed note (`md_templates/<id>.md`) and as a handwritten
 * page (`templates/examples/<id>.xtemplate`) so both galleries offer the same set, under the same
 * names and shelves.
 */
object TemplateCatalog {

    class Item(val id: String, val category: TemplateCategory) {
        val markdownAsset: String get() = "$id.md"
        val pageAsset: String get() = "$id.xtemplate"

        /** The `id` the handwritten template file carries. */
        val pageId: String get() = "xnotes.pro.$id"
    }

    val items: List<Item> = listOf(
        Item("todo-list", TemplateCategory.PLANNING),
        Item("daily-timetable", TemplateCategory.PLANNING),
        Item("weekly-planner", TemplateCategory.PLANNING),
        Item("reminders", TemplateCategory.PLANNING),
        Item("meeting-notes", TemplateCategory.WORK),
        Item("project-tracker", TemplateCategory.WORK),
        Item("cornell-notes", TemplateCategory.STUDY),
        Item("reading-notes", TemplateCategory.STUDY),
        Item("habit-tracker", TemplateCategory.LIFE),
        Item("grocery-packing", TemplateCategory.LIFE),
        Item("case-summary", TemplateCategory.LEGAL),
        Item("hearing-notes", TemplateCategory.LEGAL),
        Item("client-intake", TemplateCategory.LEGAL),
        Item("matter-checklist", TemplateCategory.LEGAL),
        Item("time-log", TemplateCategory.LEGAL),
    )

    /** The item whose typed-note file is [asset], or null for Blank and anything unknown. */
    fun byMarkdownAsset(asset: String?): Item? = items.firstOrNull { it.markdownAsset == asset }

    fun inCategory(category: TemplateCategory): List<Item> = items.filter { it.category == category }
}
