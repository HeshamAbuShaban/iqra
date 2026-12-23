package com.iqra.quran.data

import android.content.Context
import com.iqra.quran.ml.VoiceModel
import com.iqra.quran.ui.ReaderPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Fetches a voice model while the reader does something else.
 *
 * It belongs to the app and not to a screen: seventy megabytes on a phone's connection
 * take minutes, and leaving Settings must not throw them away.
 */
object VoiceDownloads {
    /** One download, running or failed. What arrived before a failure is kept. */
    data class State(val id: String, val bytes: Long, val of: Long, val failed: Boolean = false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state

    @Synchronized
    fun start(context: Context, model: VoiceModel) {
        val source = model.source ?: return
        if (job?.isActive == true) return
        val app = context.applicationContext
        _state.value = State(model.id, 0L, source.bytes)
        job = scope.launch {
            try {
                DataFetcher.fetchVoice(app, model) { _state.value = State(model.id, it, source.bytes) }
                // Somebody with nothing to listen with wants this one used.
                if (!VoiceModel.chosen(app).present(app)) ReaderPrefs.setVoiceModel(app, model.id)
                _state.value = null
            } catch (e: CancellationException) {
                _state.value = null
                throw e
            } catch (e: Exception) {
                android.util.Log.w("VoiceDownloads", "${model.id} was not fetched", e)
                _state.value = _state.value?.copy(failed = true)
            }
            // The screens read which files are there through the preferences' tick.
            ReaderPrefs.refresh()
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Give the space back. The model in use stays. */
    fun remove(context: Context, model: VoiceModel) {
        if (model.source == null || model.id == VoiceModel.chosen(context).id) return
        for (f in model.files(context)) f.delete()
        ReaderPrefs.refresh()
    }
}
