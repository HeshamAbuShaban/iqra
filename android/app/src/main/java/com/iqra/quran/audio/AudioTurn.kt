package com.iqra.quran.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * One activity's turn with the phone's audio.
 *
 * While it is held, other apps are asked to be quiet. [onInterrupted] runs when
 * the turn is lost to something else - a call, another player - or when the
 * headphones come out and sound would suddenly play aloud.
 *
 * Without it a recitation was judged against whatever else the phone was playing,
 * and a reference reciter kept going over a phone call and out of the speaker in
 * a mosque when the headphone plug was pulled.
 *
 * Losing a turn never resumes by itself: the reader pressed pause, or life did,
 * and either way it is theirs to undo.
 */
class AudioTurn(private val context: Context, private val onInterrupted: () -> Unit) {

    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var held = false

    /** An `AudioFocusRequest`, typed loosely because the class starts at API 26. */
    private var request: Any? = null

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        // A request to lower the volume for a moment is not an interruption.
        if (change == AudioManager.AUDIOFOCUS_LOSS ||
            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
        ) {
            held = false
            onInterrupted()
        }
    }

    private var unplugged: BroadcastReceiver? = null

    /**
     * Take the turn. [alone] asks for silence from everything, which is what a
     * recording needs; playback only asks other players to stop.
     *
     * Refusal is not fatal and is not reported: the app works as it did before.
     */
    fun take(alone: Boolean) {
        if (held) return
        val am = manager ?: return
        val gain = if (alone) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            else AudioManager.AUDIOFOCUS_GAIN
        try {
            val answer = if (Build.VERSION.SDK_INT >= 26) {
                val r = AudioFocusRequest.Builder(gain)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(listener)
                    .build()
                request = r
                am.requestAudioFocus(r)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, gain)
            }
            held = answer == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } catch (e: Exception) {
            Log.w(TAG, "audio focus not taken", e)
        }
        if (!alone) watchThePlug()
    }

    fun release() {
        unplugged?.let { r -> runCatching { context.unregisterReceiver(r) } }
        unplugged = null
        if (!held) return
        held = false
        val am = manager ?: return
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                (request as? AudioFocusRequest)?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(listener)
            }
        } catch (e: Exception) {
            Log.w(TAG, "audio focus not returned", e)
        }
    }

    private fun watchThePlug() {
        if (unplugged != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) onInterrupted()
            }
        }
        try {
            ContextCompat.registerReceiver(
                context, r, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            unplugged = r
        } catch (e: Exception) {
            Log.w(TAG, "headphone plug not watched", e)
        }
    }

    private companion object {
        const val TAG = "AudioTurn"
    }
}
