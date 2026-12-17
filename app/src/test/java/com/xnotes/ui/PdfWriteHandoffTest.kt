package com.xnotes.ui

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfWriteHandoffTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun cancellationBeforeEditorHandoffRestoresBytes() = runBlocking {
        val file = temp.newFile().apply { writeText("original") }
        val written = CountDownLatch(1)
        val release = CountDownLatch(1)
        val job = launch {
            handOffPdfWrite(
                write = {
                    val before = file.readText()
                    file.writeText("replacement")
                    written.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    before
                },
                accept = { error("A cancelled write must not reach history") },
                abandon = { file.writeText(it) },
            )
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { written.await(10, TimeUnit.SECONDS) })
            job.cancel()
        } finally {
            release.countDown()
        }
        job.join()
        assertEquals("original", file.readText())
    }

    @Test fun interruptedEngineWriteCanBeRestoredAfterItsThreadCloses() = runBlocking {
        val file = temp.newFile().apply { writeText("original") }
        val written = CountDownLatch(1)
        val release = CountDownLatch(1)
        val engine = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val job = launch {
            handOffPdfWrite(
                dispatcher = engine,
                write = {
                    val before = file.readText()
                    file.writeText("new revision")
                    written.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    before
                },
                accept = { error("A closed editor cannot record the revision") },
                abandon = { withContext(Dispatchers.IO) { file.writeText(it) } },
            )
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { written.await(10, TimeUnit.SECONDS) })
            engine.close()
            job.cancel()
        } finally {
            release.countDown()
            engine.close()
        }
        job.join()
        assertEquals("original", file.readText())
    }

    @Test fun acceptedWriteKeepsTheRevision() = runBlocking {
        val file = temp.newFile().apply { writeText("original") }
        val accepted = handOffPdfWrite(
            write = { file.readText().also { file.writeText("replacement") } },
            accept = { it },
            abandon = { error("An accepted write must not be rolled back") },
        )

        assertEquals("original", accepted)
        assertEquals("replacement", file.readText())
    }

    @Test fun editorRejectionRevertsTheWrite() = runBlocking {
        val file = temp.newFile().apply { writeText("original") }
        val rejection = runCatching {
            handOffPdfWrite(
                write = { file.readText().also { file.writeText("replacement") } },
                accept = { error("The active note switched") },
                abandon = { file.writeText(it) },
            )
        }.exceptionOrNull()

        assertEquals("The active note switched", rejection?.message)
        assertEquals("original", file.readText())
    }
}
