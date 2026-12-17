package com.xnotes.platform

import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MlKitInkTaskTest {
    @Test fun cancelledGoogleTaskLeavesItsCallerAvailableToRetry() = runBlocking {
        val failure = runCatching { Tasks.forCanceled<Boolean>().awaitInkTask() }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertTrue(isActive)
        assertEquals(true, Tasks.forResult(true).awaitInkTask())
    }

    @Test fun completedDownloadCanReturnNoValue() = runBlocking {
        assertNull(Tasks.forResult<Void>(null).awaitInkTask())
    }

    @Test fun failedGoogleTaskPreservesTheOriginalError() = runBlocking {
        val failure = IOException("Could not download the model")
        val caught = runCatching { Tasks.forException<Void>(failure).awaitInkTask() }.exceptionOrNull()
        assertTrue(caught is IOException)
        assertEquals(failure.message, caught?.message)
        // Coroutine stack recovery can copy the exception and link the original as its cause.
        assertTrue(caught === failure || caught?.cause === failure)
    }

    @Test fun cancellingTheCallerPreventsItFromUsingALateResult() = runBlocking {
        val download = TaskCompletionSource<Boolean>()
        var usedResult = false
        val caller = launch(start = CoroutineStart.UNDISPATCHED) {
            download.task.awaitInkTask()
            usedResult = true
        }
        caller.cancelAndJoin()
        download.setResult(true)
        assertTrue(caller.isCancelled)
        assertEquals(false, usedResult)
    }
}
