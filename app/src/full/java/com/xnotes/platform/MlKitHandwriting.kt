package com.xnotes.platform

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.xnotes.core.handwriting.InkStroke
import java.io.IOException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * ML Kit Digital Ink recognition for English. The model downloads over Wi-Fi from Preferences or
 * on first conversion. Recognition then runs on the device and only opens a recogniser when needed.
 */
internal class MlKitHandwriting(private val context: Context) : HandwritingEngine {
    private val model: DigitalInkRecognitionModel by lazy {
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag("en-US")
            ?: error("No English ink model")
        DigitalInkRecognitionModel.builder(id).build()
    }
    private var recognizer: DigitalInkRecognizer? = null

    override suspend fun isReady(): Boolean =
        RemoteModelManager.getInstance().isModelDownloaded(model).awaitInkTask()

    override fun downloadWifiAvailable() = handwritingDownloadWifi(context)

    override suspend fun prepare() {
        val conditions = DownloadConditions.Builder().requireWifi().build()
        RemoteModelManager.getInstance().download(model, conditions).awaitInkTask()
        NoteSearchIndexer.handwritingReady(context)
    }

    override suspend fun recognizeLine(line: List<InkStroke>): String {
        val ink = Ink.builder()
        for (stroke in line) {
            val b = Ink.Stroke.builder()
            for (p in stroke.points) b.addPoint(Ink.Point.create(p.x.toFloat(), p.y.toFloat(), p.t))
            ink.addStroke(b.build())
        }
        val r = recognizer ?: DigitalInkRecognition.getClient(
            DigitalInkRecognizerOptions.builder(model).build(),
        ).also { recognizer = it }
        val result = r.recognize(ink.build()).awaitInkTask()
        return result.candidates.firstOrNull()?.text.orEmpty()
    }

    /** Frees the recogniser once a conversion is over. */
    override fun close() {
        recognizer?.close()
        recognizer = null
    }
}

/** Report a cancelled ML Kit request as a retryable failure without cancelling its caller. */
internal suspend fun <T> Task<T>.awaitInkTask(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener(Executor(Runnable::run)) { task ->
        when {
            task.isCanceled -> continuation.resumeWithException(IOException("Handwriting task was cancelled"))
            task.isSuccessful -> continuation.resume(task.result)
            else -> continuation.resumeWithException(task.exception ?: IllegalStateException("Handwriting task failed"))
        }
    }
}
