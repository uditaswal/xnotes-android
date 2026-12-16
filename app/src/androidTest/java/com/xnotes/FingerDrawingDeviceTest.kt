package com.xnotes

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.core.model.Stroke
import com.xnotes.core.tools.Tool
import com.xnotes.ui.Editor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FingerDrawingDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun penSettingsSwitchFingerBetweenPanningAndDrawing() {
        val activity = ui.activity
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle { field.get(activity) as Editor }
        val original = ui.runOnIdle { editor.preferences }
        try {
            ui.runOnIdle {
                editor.newNote()
                editor.selectTool(Tool.PEN)
                editor.applyPreferences(original.copy(fingerDraws = false))
            }
            dragFinger(editor)
            assertEquals(0, strokes(editor))

            ui.onNodeWithContentDescription(activity.getString(R.string.tool_pen))
                .performScrollTo().performClick()
            ui.onNodeWithText(activity.getString(R.string.finger_drawing_toggle)).performClick()
            ui.runOnIdle { assertTrue(editor.controller.fingerDraws) }
            Espresso.pressBack()
            dragFinger(editor)
            assertEquals(1, strokes(editor))
        } finally {
            ui.runOnIdle { editor.applyPreferences(original) }
        }
    }

    private fun strokes(editor: Editor): Int = ui.runOnIdle {
        editor.state.document.pages.sumOf { page -> page.items.count { it is Stroke } }
    }

    private fun dragFinger(editor: Editor) {
        ui.runOnIdle {
            val center = editor.state.clearCenter()
            val down = SystemClock.uptimeMillis()
            val properties = arrayOf(MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            })
            for (step in 0..8) {
                val action = when (step) {
                    0 -> MotionEvent.ACTION_DOWN
                    8 -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val coordinates = arrayOf(MotionEvent.PointerCoords().apply {
                    x = center.x.toFloat() - 60f + 15f * step
                    y = center.y.toFloat() - 70f
                    pressure = 1f
                    size = 1f
                })
                val event = MotionEvent.obtain(
                    down, down + step * 16L, action, 1, properties, coordinates,
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
                )
                editor.view.dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }
}
