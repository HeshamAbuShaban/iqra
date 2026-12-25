package android.media

import sim.Clock

class AudioAttributes {
    class Builder {
        fun setUsage(i: Int) = this
        fun setContentType(i: Int) = this
        fun build() = AudioAttributes()
    }
}

class PlaybackParams {
    fun setSpeed(speed: Float) = this
}

/** The reference reciter: ready after 200 ms, and silent. */
class MediaPlayer {
    fun interface OnCompletionListener { fun onCompletion(p: MediaPlayer) }
    fun interface OnErrorListener { fun onError(p: MediaPlayer, what: Int, extra: Int): Boolean }
    fun interface OnPreparedListener { fun onPrepared(p: MediaPlayer) }

    private var playing = false
    private var released = false
    private var at = 0
    private var prepared: OnPreparedListener? = null

    fun setAudioAttributes(a: AudioAttributes) {}
    fun setDataSource(s: String) {}
    fun setOnPreparedListener(l: OnPreparedListener?) { prepared = l }
    fun setOnCompletionListener(l: OnCompletionListener?) {}
    fun setOnErrorListener(l: OnErrorListener?) {}
    fun getPlaybackParams() = PlaybackParams()
    fun setPlaybackParams(p: PlaybackParams) {}
    fun prepareAsync() = Clock.at(Clock.now + 200) { if (!released) prepared?.onPrepared(this) }
    fun start() { playing = true }
    fun pause() { playing = false }
    fun stop() { playing = false }
    fun release() { playing = false; released = true }
    fun isPlaying() = playing
    fun seekTo(ms: Int) { at = ms }
    fun getCurrentPosition() = at
    fun getDuration() = 60_000
}
