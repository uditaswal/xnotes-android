package com.xnotes.core.readaloud

/** A voice the engine can speak with, offline only. */
data class SpeechVoice(val name: String, val label: String)

/** Whatever speaks: Android's text to speech in the app, a fake in tests. Calls and callbacks are on the main thread. */
interface SpeechEngine {
    /** Told how an utterance went; [id] is the one given to [speak]. */
    interface Listener {
        fun onDone(id: Int)
        fun onError(id: Int)

        /** The engine is up and has at least one voice that needs no network. */
        fun onReady(voices: List<SpeechVoice>)

        /** The engine is up but no voice is installed, or none that works offline. */
        fun onNoVoice()
    }

    var listener: Listener?

    /** Speaks [text] at once, in place of whatever is being spoken. */
    fun speak(id: Int, text: String, rate: Float)

    fun stop()

    fun setVoice(name: String?)

    fun release()
}

/**
 * The reading: a list of sentences, the one being read, and what the buttons do to it. Pausing
 * stops the voice, and playing again says the sentence afresh. Sentences may still be arriving
 * ([expectMore]); reaching the last one then waits for them instead of finishing.
 */
class ReadAloudPlayer(private val engine: SpeechEngine, private val onChange: () -> Unit = {}) : SpeechEngine.Listener {
    private val all = ArrayList<ReadSentence>()
    private var serial = 0
    private var speaking = 0
    private var errors = 0

    val sentences: List<ReadSentence> get() = all

    var index = 0
        private set

    var playing = false
        private set

    var finished = false
        private set

    /** More sentences are still being read in; running out is only a wait. */
    var expectMore = false

    var rate = 1f
        private set

    /** The voices offline, once the engine said; null before. */
    var voices: List<SpeechVoice>? = null
        private set

    var noVoice = false
        private set

    var failed = false
        private set

    private var wantPlay = false

    init {
        engine.listener = this
    }

    val current: ReadSentence? get() = all.getOrNull(index)

    /** Takes [list] to read, beginning at [at], and plays it. */
    fun start(list: List<ReadSentence>, at: Int) {
        all.clear()
        all.addAll(list)
        index = at.coerceIn(0, maxOf(all.size - 1, 0))
        finished = false
        failed = false
        errors = 0
        wantPlay = true
        playing = true
        speakCurrent()
        onChange()
    }

    /** Sentences that came after the first lot. A reading that waited for them goes on. */
    fun append(list: List<ReadSentence>) {
        if (list.isEmpty()) return
        val waiting = finished && wantPlay && index == all.size - 1
        all.addAll(list)
        if (waiting) {
            finished = false
            index++
            playing = true
            speakCurrent()
        }
        onChange()
    }

    fun play() {
        if (all.isEmpty()) return
        if (finished) index = 0
        finished = false
        wantPlay = true
        playing = true
        speakCurrent()
        onChange()
    }

    fun pause() {
        wantPlay = false
        playing = false
        speaking = 0
        engine.stop()
        onChange()
    }

    fun toggle() = if (playing) pause() else play()

    fun next() = jump(index + 1)

    fun previous() = jump(index - 1)

    private fun jump(to: Int) {
        if (all.isEmpty()) return
        index = to.coerceIn(0, all.size - 1)
        finished = false
        if (playing) speakCurrent() else engine.stop()
        onChange()
    }

    fun setRate(value: Float) {
        rate = value.coerceIn(MIN_RATE, MAX_RATE)
        if (playing) speakCurrent()
        onChange()
    }

    fun setVoice(name: String?) {
        engine.setVoice(name)
        if (playing) speakCurrent()
    }

    fun stop() {
        wantPlay = false
        playing = false
        speaking = 0
        engine.stop()
        engine.listener = null
        engine.release()
        all.clear()
        onChange()
    }

    private fun speakCurrent() {
        val s = current ?: return
        speaking = ++serial
        engine.speak(speaking, s.text, rate)
    }

    override fun onDone(id: Int) {
        if (id != speaking || !playing) return
        errors = 0
        advance()
    }

    override fun onError(id: Int) {
        if (id != speaking || !playing) return
        if (++errors >= MAX_ERRORS) {
            playing = false
            wantPlay = false
            failed = true
            onChange()
            return
        }
        advance()
    }

    private fun advance() {
        if (index + 1 < all.size) {
            index++
            speakCurrent()
        } else if (expectMore) {
            finished = true
        } else {
            finished = true
            playing = false
            wantPlay = false
        }
        onChange()
    }

    override fun onReady(voices: List<SpeechVoice>) {
        this.voices = voices
        noVoice = false
        onChange()
    }

    override fun onNoVoice() {
        voices = emptyList()
        noVoice = true
        playing = false
        wantPlay = false
        onChange()
    }

    companion object {
        const val MIN_RATE = 0.75f
        const val MAX_RATE = 2f
        const val MAX_ERRORS = 3

        /** The speeds the pill steps through. */
        val RATES = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

        /** The speed after [rate] in [RATES], round to the first. */
        fun nextRate(rate: Float): Float {
            val i = RATES.indexOfFirst { it > rate + 0.001f }
            return if (i < 0) RATES.first() else RATES[i]
        }
    }
}
