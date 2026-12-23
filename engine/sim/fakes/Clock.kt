@file:OptIn(kotlinx.coroutines.InternalCoroutinesApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package sim

import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Runnable

/**
 * One thread and a virtual clock, standing in for Main, IO and Default.
 *
 * Time moves only when nothing is left to run, so an hour of recitation takes
 * seconds and every run is the same.
 */
object Clock : CoroutineDispatcher(), Delay {
    @JvmField
    var now = 1_800_000_000_000L

    private class Task(val at: Long, val order: Long, val run: Runnable) : Comparable<Task> {
        override fun compareTo(other: Task) = compareValuesBy(this, other, { it.at }, { it.order })
    }

    private val queue = PriorityQueue<Task>()
    private var order = 0L

    private fun add(at: Long, r: Runnable) = Task(at, order++, r).also { queue.add(it) }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        synchronized(queue) { add(now, block) }
    }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        synchronized(queue) {
            add(now + maxOf(0L, timeMillis), Runnable { with(continuation) { resumeUndispatched(Unit) } })
        }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
        val t = synchronized(queue) { add(now + timeMillis, block) }
        return DisposableHandle { synchronized(queue) { queue.remove(t) } }
    }

    fun at(time: Long, f: () -> Unit) {
        synchronized(queue) { add(time, Runnable { f() }) }
    }

    fun runUntil(time: Long) {
        while (true) {
            val t = synchronized(queue) { queue.peek()?.takeIf { it.at <= time }?.also { queue.poll() } } ?: break
            if (t.at > now) now = t.at
            t.run.run()
        }
        if (time > now) now = time
    }

    fun run(ms: Long) = runUntil(now + ms)
}

/** A sound of the recognizer's alphabet, and when it is said. */
class Sound(val at: Long, val unit: String)

/** What the microphone will hear, and how the phone behaves meanwhile. */
object Room {
    var sounds: List<Sound> = emptyList()
        private set

    /** Milliseconds one decode takes. */
    var decodeMs = 45L
    var microphoneFails = false

    /**
     * How the recognizer hands out sounds. True: as sherpa does, a chunk at a
     * time, from the audio it was given. False: at the time they are due, which is
     * how a device record is replayed - its times are when the phone LOGGED them.
     */
    var fromAudio = true
    var next = 0

    /** Real audio at 16 kHz, and when its first sample is heard. */
    var wave: FloatArray? = null
        private set
    var waveAt = 0L
        private set

    /** How loud the room is when nobody speaks (RMS). */
    var hiss = 0f

    fun play(recording: FloatArray, at: Long) {
        wave = recording
        waveAt = at
    }

    fun load(said: List<Sound>) {
        sounds = said.sortedBy { it.at }
        next = 0
    }

    fun due() = next < sounds.size && sounds[next].at <= Clock.now

    /** Index of the first sound at or after [ms]. */
    fun first(ms: Long): Int {
        var lo = 0
        var hi = sounds.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sounds[mid].at < ms) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Whether [ms] is inside a sound, or, in a replay, near one. */
    fun loud(ms: Long): Boolean {
        val i = first(ms - if (fromAudio) 220 else 600)
        return i < sounds.size && sounds[i].at <= ms + if (fromAudio) 60 else 1200
    }
}
