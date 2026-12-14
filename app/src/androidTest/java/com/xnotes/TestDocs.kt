package com.xnotes

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * Copies a fixture from `androidTest/assets/fixtures/` into the app's files folder and returns it,
 * so a UI test can open a known document. Fixtures are small, license-clean files.
 */
object TestDocs {
    fun fixture(name: String): File {
        val ctx = InstrumentationRegistry.getInstrumentation().context
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(target.filesDir, "fixtures/$name").also { it.parentFile?.mkdirs() }
        ctx.assets.open("fixtures/$name").use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}
