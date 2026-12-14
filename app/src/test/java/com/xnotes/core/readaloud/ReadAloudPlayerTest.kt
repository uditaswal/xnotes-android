package com.xnotes.core.readaloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A voice that says nothing: it records what it was asked to say, and the test says when each is done. */
private class FakeEngine : SpeechEngine {
    override var listener: SpeechEngine.Listener? = null
    val said = ArrayList<Pair<Int, String>>()
    var rates = ArrayList<Float>()
    var stops = 0
    var released = false
    override fun speak(id: Int, text: String, rate: Float) { said += id to text; rates += rate }
    override fun stop() { stops++ }
    override fun setVoice(name: String?) = Unit
    override fun release() { released = true }
    fun finishLast() { listener?.onDone(said.last().first) }
    fun failLast() { listener?.onError(said.last().first) }
}

class ReadAloudPlayerTest {
    private fun sentences(vararg texts: String) = texts.mapIndexed { i, t -> ReadSentence(0, i * 10, i * 10 + t.length, t) }

    @Test fun startingSpeaksTheFirstSentenceAndEachDoneMovesOn() {
        val engine = FakeEngine()
        val seen = ArrayList<Int>()
        lateinit var player: ReadAloudPlayer
        player = ReadAloudPlayer(engine) { seen += player.index }
        player.start(sentences("One.", "Two.", "Three."), 0)
        assertEquals("One.", engine.said.last().second)
        engine.finishLast()
        assertEquals("Two.", engine.said.last().second)
        assertEquals(1, player.index)
        engine.finishLast()
        engine.finishLast()
        assertTrue(player.finished)
        assertFalse(player.playing)
        assertTrue(seen.contains(2))
    }

    @Test fun startingPartWayBeginsThere() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One.", "Two.", "Three."), 2)
        assertEquals("Three.", engine.said.single().second)
    }

    @Test fun pausingStopsTheVoiceAndPlayingSaysTheSentenceAgain() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One.", "Two."), 0)
        player.pause()
        assertEquals(1, engine.stops)
        assertFalse(player.playing)
        player.play()
        assertEquals(listOf("One.", "One."), engine.said.map { it.second })
    }

    @Test fun aLateDoneFromBeforeAPauseIsIgnored() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One.", "Two."), 0)
        val old = engine.said.last().first
        player.pause()
        engine.listener?.onDone(old)
        assertEquals(0, player.index)
    }

    @Test fun backAndForwardMoveBySentenceAndStayInRange() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One.", "Two.", "Three."), 1)
        player.next()
        assertEquals("Three.", engine.said.last().second)
        player.next()
        assertEquals(2, player.index)
        player.previous()
        player.previous()
        player.previous()
        assertEquals(0, player.index)
        assertEquals("One.", engine.said.last().second)
    }

    @Test fun movingWhilePausedStaysSilent() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One.", "Two."), 0)
        player.pause()
        val before = engine.said.size
        player.next()
        assertEquals(before, engine.said.size)
        assertEquals(1, player.index)
    }

    @Test fun aNewSpeedIsClampedAndTakesEffectAtOnce() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One."), 0)
        player.setRate(5f)
        assertEquals(2f, player.rate, 0f)
        assertEquals(2f, engine.rates.last(), 0f)
        player.setRate(0.1f)
        assertEquals(0.75f, player.rate, 0f)
    }

    @Test fun speedStepsRoundTheListAndBackToTheFirst() {
        assertEquals(1f, ReadAloudPlayer.nextRate(0.75f), 0f)
        assertEquals(1.25f, ReadAloudPlayer.nextRate(1f), 0f)
        assertEquals(0.75f, ReadAloudPlayer.nextRate(2f), 0f)
    }

    @Test fun reachingTheEndWhileMoreIsComingWaitsAndThenGoesOn() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.expectMore = true
        player.start(sentences("One."), 0)
        engine.finishLast()
        assertTrue(player.playing)
        player.append(sentences("Two."))
        assertEquals("Two.", engine.said.last().second)
        assertEquals(1, player.index)
    }

    @Test fun threeErrorsInARowStopWithAFailure() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("a.", "b.", "c.", "d."), 0)
        engine.failLast()
        engine.failLast()
        engine.failLast()
        assertTrue(player.failed)
        assertFalse(player.playing)
    }

    @Test fun noOfflineVoiceStopsAndSaysSo() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One."), 0)
        engine.listener?.onNoVoice()
        assertTrue(player.noVoice)
        assertFalse(player.playing)
    }

    @Test fun stoppingReleasesTheEngineAndClearsTheList() {
        val engine = FakeEngine()
        val player = ReadAloudPlayer(engine)
        player.start(sentences("One."), 0)
        player.stop()
        assertTrue(engine.released)
        assertNull(player.current)
    }
}
