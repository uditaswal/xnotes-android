package com.xnotes

import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.lifecycleScope
import com.xnotes.core.geometry.Pt
import com.xnotes.platform.SystemClipboard
import com.xnotes.ui.Editor
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PdfSelectionColumnsDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun draggingDownTheLeftColumnCopiesOnlyItsText() {
        val fixture = TestDocs.fixture("selection-columns.pdf")
        val activity = ui.activity
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also {
                activity.lifecycleScope.launch { it.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(20_000) { ui.runOnIdle { editor.hasPdf && editor.pageCount == 1 } }
        ui.onNodeWithContentDescription(activity.getString(R.string.tool_pan)).performScrollTo().performClick()
        val old = ui.runOnIdle { editor.preferences }
        ui.runOnIdle { editor.applyPreferences(old.copy(fingerDraws = false)) }
        val down = SystemClock.uptimeMillis()
        fun point(x: Double, y: Double) = ui.runOnIdle {
            val state = editor.state
            val scale = state.document.dpi / 72.0
            state.contentToViewport(state.fromPageSpace(0, Pt(x * scale, (792.0 - y) * scale)))
        }
        fun send(action: Int, at: Pt) = ui.runOnIdle {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.x.toFloat(), at.y.toFloat(), 0)
            editor.view.dispatchTouchEvent(event)
            event.recycle()
        }
        try {
            val start = point(78.0, 725.0)
            val end = point(142.0, 689.0)
            send(MotionEvent.ACTION_DOWN, start)
            try {
                ui.waitUntil(10_000) { ui.runOnIdle { editor.pdfText.selection != null } }
                send(MotionEvent.ACTION_MOVE, end)
            } finally {
                send(MotionEvent.ACTION_UP, end)
            }
            ui.runOnIdle { editor.copyPdfText() }
            ui.waitUntil(10_000) { ui.runOnIdle { SystemClipboard.text(activity)?.contains("LeftThree") == true } }
            val copied = ui.runOnIdle { SystemClipboard.text(activity).orEmpty() }
            assertTrue(copied.contains("LeftOne") && copied.contains("LeftTwo"))
            assertFalse(copied.contains("Right"))
        } finally {
            ui.runOnIdle {
                editor.pdfText.clear()
                editor.applyPreferences(old)
            }
        }
    }
}
