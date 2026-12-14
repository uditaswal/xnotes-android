package com.xnotes.core.util

import com.xnotes.core.model.Rgba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerNavTest {
    @Test
    fun `toggling opens a closed folder and closes an open one`() {
        val opened = toggleExplorerFolder(emptySet(), "a")
        assertEquals(setOf("a"), opened)
        assertEquals(emptySet<String>(), toggleExplorerFolder(opened, "a"))
    }

    @Test
    fun `showing a note opens its parents but never the root`() {
        val expanded = expandExplorerPath(setOf("x"), "root", listOf("root", "a", "b"))
        assertEquals(setOf("x", "a", "b"), expanded)
    }

    @Test
    fun `a folder cannot move into itself or its own child`() {
        val folder = ExplorerMoveSource("a", "root", folder = true)
        assertFalse(canDropExplorerEntries(listOf(folder), "a"))
        assertFalse(canDropExplorerEntries(listOf(folder), "a/b"))
        assertFalse(canDropExplorerEntries(listOf(folder), "c", ancestors = setOf("root", "a")))
        assertTrue(canDropExplorerEntries(listOf(folder), "c", ancestors = setOf("root")))
    }

    @Test
    fun `a note cannot move into the folder it is already in`() {
        val note = ExplorerMoveSource("n", "root", folder = false)
        assertFalse(canDropExplorerEntries(listOf(note), "root"))
        assertTrue(canDropExplorerEntries(listOf(note), "a"))
    }

    @Test
    fun `black and graphite are fixed and carry light text`() {
        val black = navPanelColors(NavPanelMode.BLACK, Rgba(255, 0, 0), Rgba(255, 255, 255))
        assertEquals(Rgba.fromArgb(NAV_PANEL_BLACK), black.background)
        assertTrue(black.text.luminance() > 0.8)
        val graphite = navPanelColors(NavPanelMode.GRAPHITE, Rgba(255, 0, 0), Rgba(255, 255, 255))
        assertEquals(Rgba.fromArgb(NAV_PANEL_GRAPHITE), graphite.background)
    }

    @Test
    fun `text flips to dark on a light custom or theme background`() {
        val custom = navPanelColors(NavPanelMode.CUSTOM, Rgba(250, 250, 240), Rgba(0, 0, 0))
        assertTrue(custom.text.luminance() < 0.2)
        val theme = navPanelColors(NavPanelMode.THEME, Rgba(0, 0, 0), Rgba(245, 245, 245, 128))
        assertEquals(255, theme.background.a)
        assertTrue(theme.text.luminance() < 0.2)
    }

    @Test
    fun `unknown mode ids fall back to black`() {
        assertEquals(NavPanelMode.BLACK, NavPanelMode.fromId(null))
        assertEquals(NavPanelMode.BLACK, NavPanelMode.fromId("nope"))
        assertEquals(NavPanelMode.CUSTOM, NavPanelMode.fromId("custom"))
    }
}
