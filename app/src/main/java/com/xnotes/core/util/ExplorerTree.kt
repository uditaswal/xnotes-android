package com.xnotes.core.util

internal data class ExplorerTreeRow<T>(
    val value: T,
    val id: String,
    val folder: Boolean,
    val ancestors: List<String>,
)

/** Flattens loaded branches in display order. Closed and unloaded branches have no visible children. */
internal fun <T> flattenExplorerTree(
    root: String,
    expanded: Set<String>,
    children: Map<String, List<T>>,
    idOf: (T) -> String,
    isFolder: (T) -> Boolean,
): List<ExplorerTreeRow<T>> = buildList {
    val seen = hashSetOf(root)
    fun append(parent: String, ancestors: List<String>) {
        for (entry in children[parent].orEmpty()) {
            val id = idOf(entry)
            if (!seen.add(id)) continue
            val folder = isFolder(entry)
            add(ExplorerTreeRow(entry, id, folder, ancestors))
            if (folder && id in expanded) append(id, ancestors + id)
        }
    }
    append(root, listOf(root))
}

/** The folders left open after [id] is tapped: closed if it was open, open if it was closed. */
internal fun toggleExplorerFolder(expanded: Set<String>, id: String): Set<String> =
    if (id in expanded) expanded - id else expanded + id

/** The folders left open once the note at the end of [chain] is shown: each of its parents opens, the root does not. */
internal fun expandExplorerPath(expanded: Set<String>, root: String, chain: List<String>): Set<String> =
    expanded + chain.filterNot { it == root }

/** How the navigation panel is coloured: near black, graphite, the app theme's surface, or a colour picked. */
internal enum class NavPanelMode(val id: String) {
    BLACK("black"),
    GRAPHITE("graphite"),
    THEME("theme"),
    CUSTOM("custom");

    companion object {
        fun fromId(id: String?): NavPanelMode = entries.firstOrNull { it.id == id } ?: BLACK
    }
}

/** The colours the navigation panel draws with, all chosen from its background so text always reads. */
internal data class NavPanelColors(
    val background: com.xnotes.core.model.Rgba,
    val text: com.xnotes.core.model.Rgba,
    val textDim: com.xnotes.core.model.Rgba,
    val divider: com.xnotes.core.model.Rgba,
    val pill: com.xnotes.core.model.Rgba,
)

/** Packed ARGB of the default Black panel, matching the canvas chrome. */
internal const val NAV_PANEL_BLACK = 0xFF0E0E10.toInt()

/** Packed ARGB of the Graphite panel. */
internal const val NAV_PANEL_GRAPHITE = 0xFF1C1D21.toInt()

/**
 * Resolves the panel's colours. [custom] is used only in [NavPanelMode.CUSTOM] and [themeSurface] only in
 * [NavPanelMode.THEME]. Text is light on a dark background and dark on a light one, whatever was picked.
 */
internal fun navPanelColors(
    mode: NavPanelMode,
    custom: com.xnotes.core.model.Rgba,
    themeSurface: com.xnotes.core.model.Rgba,
): NavPanelColors {
    val background = when (mode) {
        NavPanelMode.BLACK -> com.xnotes.core.model.Rgba.fromArgb(NAV_PANEL_BLACK)
        NavPanelMode.GRAPHITE -> com.xnotes.core.model.Rgba.fromArgb(NAV_PANEL_GRAPHITE)
        NavPanelMode.THEME -> themeSurface.withAlpha(255)
        NavPanelMode.CUSTOM -> custom.withAlpha(255)
    }
    val text = if (background.luminance() < 0.5) {
        com.xnotes.core.model.Rgba(0xF2, 0xF2, 0xF5)
    } else {
        com.xnotes.core.model.Rgba(0x17, 0x17, 0x1A)
    }
    return NavPanelColors(
        background = background,
        text = text,
        textDim = text.withAlpha(0xA6),
        divider = text.withAlpha(0x1F),
        pill = text.withAlpha(0x24),
    )
}
