package com.xnotes

import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Glue
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.tools.Tool
import com.xnotes.ui.Editor
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T11 on the device: tap the Diagram tool on the toolbar, draw two boxes, join them with an arrow,
 * move one box, and the arrow's end follows it.
 */
@RunWith(AndroidJUnit4::class)
class DiagramToolDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun drawTwoBoxesJoinThemWithAnArrowAndTheArrowFollowsAMovedBox() {
        val editor = openFixture()

        // Toolbar, Diagram: the tool arms and its bar floats up.
        ui.onNodeWithContentDescription(label(R.string.tool_diagram)).performScrollTo().performClick()
        ui.waitUntil(timeoutMillis = 10_000) { ui.onAllNodesWithContentDescription(label(R.string.diagram_rectangle)).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("diagram-bar").assertExists()
        ui.runOnIdle { assertEquals(Tool.DIAGRAM, editor.tool) }

        // Two rectangles, each dragged out with the pen. A press while something is selected only puts it away.
        ui.onNodeWithTag("diagram-pick-rectangle").performClick()
        drag(editor, Pt(200.0, 300.0), Pt(500.0, 450.0))
        ui.runOnIdle { editor.controller.clearSelection() }
        drag(editor, Pt(800.0, 300.0), Pt(1100.0, 450.0))
        ui.runOnIdle { editor.controller.clearSelection() }
        val shapes = ui.runOnIdle { editor.state.document.pages[0].items.filterIsInstance<ShapeItem>() }
        assertEquals(2, shapes.size)

        // An arrow from the first box's right middle to the second box's left middle glues to both.
        ui.onNodeWithTag("diagram-pick-arrow").performClick()
        drag(editor, Pt(500.0, 375.0), Pt(800.0, 375.0))
        val arrow = ui.runOnIdle { editor.state.document.pages[0].items.filterIsInstance<ConnectorItem>().single() }
        assertSame(shapes[0], arrow.start.target)
        assertSame(shapes[1], arrow.end.target)

        // Move the second box with the Select pick; the arrow's end goes with it.
        ui.runOnIdle { editor.controller.clearSelection() }
        ui.onNodeWithTag("diagram-pick-select").performClick()
        val before = ui.runOnIdle { arrow.end.at }
        drag(editor, Pt(950.0, 340.0), Pt(950.0, 640.0))
        val after = ui.runOnIdle { arrow.end.at }
        assertTrue("arrow end should have moved down: $before -> $after", after.y > before.y + 100.0)
        assertSame(shapes[1], arrow.end.target)
        ui.runOnIdle {
            val point = Glue.point(shapes[1], arrow.end.point)
            assertNotNull(point)
            assertTrue(point!!.at.distanceTo(arrow.end.at) < 1.0)
        }
    }

    private fun openFixture(): Editor {
        val fixture = TestDocs.fixture("text3.pdf")
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val activity = ui.activity
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also { editor ->
                activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.onAllNodesWithContentDescription(label(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { assertEquals(3, editor.pageCount) }
        return editor
    }

    /** A stylus drag on page 1 from page-pixel point [from] to [to], in a few steps. */
    private fun drag(editor: Editor, from: Pt, to: Pt) {
        ui.runOnIdle {
            val state = editor.state
            fun viewport(p: Pt) = state.contentToViewport(state.fromPageSpace(0, p))
            val downTime = SystemClock.uptimeMillis()
            fun send(action: Int, p: Pt, at: Long) {
                val v = viewport(p)
                val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
                val coords = arrayOf(MotionEvent.PointerCoords().apply { x = v.x.toFloat(); y = v.y.toFloat(); pressure = 1f; size = 1f })
                val e = MotionEvent.obtain(downTime, at, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
                editor.view.dispatchTouchEvent(e)
                e.recycle()
            }
            send(MotionEvent.ACTION_DOWN, from, downTime)
            val steps = 8
            for (i in 1..steps) {
                val t = i / steps.toDouble()
                send(MotionEvent.ACTION_MOVE, Pt(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t), downTime + i * 16L)
            }
            send(MotionEvent.ACTION_UP, to, downTime + (steps + 1) * 16L)
        }
        ui.waitForIdle()
    }

    private fun label(resource: Int): String = ui.activity.getString(resource)
}
