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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * ML Kit Digital Ink recognition for English. The language model (a few MB) is downloaded once,
 * on Wi-Fi, when the user first converts handwriting; after that recognition runs on the device
 * and the recogniser is created only while a conversion is running, so idle cost is nil.
 */
internal class MlKitHandwriting(private val context: Context) : HandwritingEngine {
    private val model: DigitalInkRecognitionModel by lazy {
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag("en-US")
            ?: error("No English ink model")
        DigitalInkRecognitionModel.builder(id).build()
    }
    private var recognizer: DigitalInkRecognizer? = null

    override suspend fun isReady(): Boolean =
        RemoteModelManager.getInstance().isModelDownloaded(model).await()

    override suspend fun prepare() {
        val conditions = DownloadConditions.Builder().requireWifi().build()
        RemoteModelManager.getInstance().download(model, conditions).await()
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
        val result = r.recognize(ink.build()).await()
        return result.candidates.firstOrNull()?.text.orEmpty()
    }

    /** Frees the recogniser once a conversion is over. */
    override fun close() {
        recognizer?.close()
        recognizer = null
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { task ->
            when {
                task.isCanceled -> cont.cancel()
                task.isSuccessful -> cont.resume(task.result)
                else -> cont.resumeWithException(task.exception ?: IllegalStateException("Handwriting task failed"))
            }
        }
    }
}
