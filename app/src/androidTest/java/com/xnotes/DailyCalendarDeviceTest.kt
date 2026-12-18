package com.xnotes

import android.provider.DocumentsContract
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.calendar.DailyHours
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.DailyCalendar
import com.xnotes.ui.DailyNotes
import com.xnotes.ui.DailySettings
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T19 on the device. The Today button (Home sidebar) and the tray's Calendar cell call
 * [DailyNotes.today] and [DailyCalendar.show]; the tests call those same entry points so they do not
 * depend on where the sidebar sits at a given screen width.
 */
@RunWith(AndroidJUnit4::class)
class DailyCalendarDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun withFolder(body: (File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "daily-${UUID.randomUUID()}").apply { mkdir() }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        val daily = DailySettings(context)
        val oldFolder = daily.folder
        val oldTemplate = daily.template
        daily.folder = "Daily"
        daily.template = "daily-timetable.md"
        try {
            body(folder)
        } finally {
            daily.folder = oldFolder
            daily.template = oldTemplate
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    /** Today twice gives one note, `Daily/<date>.md`, made from the Daily timetable, not two. */
    @Test fun tappingTodayTwiceOpensTheSameNote() = withFolder { folder ->
        ActivityScenario.launch(EditorActivity::class.java).use {
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("typed-note").fetchSemanticsNodes().isEmpty() }
            compose.runOnUiThread { DailyNotes.today(); DailyNotes.today() }
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("daily-day-bar").fetchSemanticsNodes().isNotEmpty() }
            val notes = File(folder, "Daily").listFiles().orEmpty().filter { it.extension == "md" }
            assertEquals(listOf("${LocalDate.now()}.md"), notes.map { it.name })
            compose.runOnIdle { assertEquals(null, DailyNotes.pending()) }
            assertTrue(notes.single().readText().contains("Top three priorities"))
            compose.runOnUiThread { DailyNotes.today() }
            compose.waitForIdle()
            assertEquals(1, File(folder, "Daily").listFiles().orEmpty().count { it.extension == "md" })
        }
    }

    /** An explicit edit changes this day's hours and keeps the rest of its note. */
    @Test fun dailyHoursCanBeEditedFromTheNote() = withFolder { folder ->
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = DailySettings(context)
        val today = LocalDate.now()
        val previous = settings.hoursPlan().dates[today]
        settings.setDateHours(today, DailyHours())
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                compose.runOnUiThread { DailyNotes.today() }
                val description = context.getString(R.string.daily_hours_title)
                compose.waitUntil(20_000) {
                    compose.onAllNodesWithTag("daily-day-bar").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithContentDescription(description).performClick()
                compose.onNodeWithText(context.getString(R.string.daily_wake)).assertIsDisplayed()
                compose.onNodeWithText("22:00").performClick()
                compose.onNodeWithText("02:00").performClick()
                compose.onNodeWithText(context.getString(R.string.save)).performClick()
                val note = File(folder, "Daily/$today.md")
                compose.waitUntil(20_000) {
                    runCatching { note.readText().contains("Waking hours 06:00–02:00") }.getOrDefault(false)
                }
                assertTrue(note.readText().contains("Top three priorities"))
            }
        } finally {
            settings.setDateHours(today, previous)
        }
    }

    /** Reordering an overnight schedule keeps each filled plan beside its hour. */
    @Test fun changingOvernightHoursKeepsPlansWithTheirTimes() = withFolder { folder ->
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val template = context.assets.open("md_templates/daily-timetable.md").bufferedReader().use { it.readText() }
        val text = com.xnotes.core.calendar.DailyHoursMarkdown.fill(template, DailyHours(22, 2))
            .replace("| 22:00 | |", "| 22:00 | Start shift |")
            .replace("| 01:00 | |", "| 01:00 | Break |")
        val note = File(folder, "Daily/${LocalDate.now()}.md")
        note.parentFile!!.mkdirs()
        note.writeText(text)
        ActivityScenario.launch(EditorActivity::class.java).use {
            compose.runOnUiThread { DailyNotes.today() }
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("daily-day-bar").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(context.getString(R.string.daily_hours_title)).performClick()
            compose.onNodeWithTag("daily-hour-wake").performClick()
            compose.onNodeWithTag("daily-hour-option-0").performClick()
            compose.onNodeWithTag("daily-hour-sleep").performClick()
            compose.onNodeWithTag("daily-hour-option-23").performScrollTo().performClick()
            compose.onNodeWithText(context.getString(R.string.save)).performClick()
            compose.waitUntil(20_000) {
                runCatching { note.readText().contains("Waking hours 00:00–23:00") }.getOrDefault(false)
            }
            val saved = note.readText()
            assertTrue(saved.contains("Start shift"))
            assertTrue(saved.contains("Break"))
            assertTrue(saved.indexOf("Break") < saved.indexOf("Start shift"))
        }
    }

    /** The header arrows go to the day before, which is made on the way. */
    @Test fun thePreviousDayArrowMakesYesterdaysNote() = withFolder { folder ->
        ActivityScenario.launch(EditorActivity::class.java).use {
            compose.runOnUiThread { DailyNotes.today() }
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("daily-previous").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("daily-previous").performClick()
            val yesterday = "${LocalDate.now().minusDays(1)}.md"
            compose.waitUntil(20_000) { File(folder, "Daily/$yesterday").exists() }
        }
    }

    /** A task due tomorrow and a dated property both show on tomorrow's cell, and the task can be opened. */
    @Test fun aTaskDueTomorrowAppearsInTheCalendar() = withFolder { folder ->
        val tomorrow = LocalDate.now().plusDays(1)
        val text = TestDocs.fixture("calendar-dates.md").readText().replace("{{tomorrow}}", tomorrow.toString())
        File(folder, "Case.md").writeText(text)
        ActivityScenario.launch(EditorActivity::class.java).use {
            compose.runOnUiThread { DailyCalendar.show() }
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("calendar-month").fetchSemanticsNodes().isNotEmpty() }
            val cell = hasTestTag("calendar-day-$tomorrow")
            if (compose.onAllNodes(cell).fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("calendar-next").performClick()
            compose.waitUntil(20_000) { compose.onAllNodes(cell).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(cell).performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithText("File the reply", substring = true).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(compose.onAllNodes(hasText("hearing", substring = true)).fetchSemanticsNodes().isNotEmpty())
            compose.onAllNodesWithText("File the reply", substring = true)[0].performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("typed-note").fetchSemanticsNodes().isNotEmpty() }
        }
    }
}
