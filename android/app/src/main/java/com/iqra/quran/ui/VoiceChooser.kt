package com.iqra.quran.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iqra.quran.R
import com.iqra.quran.data.VoiceDownloads
import com.iqra.quran.ml.VoiceModel

/**
 * What the app can listen with: which engine is in use, which others are on the phone,
 * and how to get the rest. [models] is what to offer.
 */
@Composable
internal fun VoiceChooser(models: List<VoiceModel> = VoiceModel.all) {
    val ctx = LocalContext.current
    val tick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val download by VoiceDownloads.state.collectAsStateWithLifecycle()
    val chosen = remember(tick) { VoiceModel.chosen(ctx).id }
    for (m in models) {
        val here = remember(tick) { m.present(ctx) }
        val mine = download?.takeIf { it.id == m.id }
        VoiceRow(
            model = m,
            inUse = here && m.id == chosen,
            here = here,
            download = mine,
            // One at a time: two at once on a phone's connection finish later than either.
            canFetch = download == null || mine?.failed == true || download?.failed == true,
            onUse = { ReaderPrefs.setVoiceModel(ctx, m.id) },
            onFetch = { VoiceDownloads.start(ctx, m) },
            onRemove = { VoiceDownloads.remove(ctx, m) },
        )
    }
}

/**
 * One line for the first screen while the app has nothing to listen with. Otherwise a
 * reader finds out only after he has begun to recite.
 */
@Composable
internal fun NoVoiceYet(onChoose: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val tick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    if (remember(tick) { VoiceModel.chosen(ctx).present(ctx) }) return
    val download by VoiceDownloads.state.collectAsStateWithLifecycle()
    val coming = download?.takeIf { !it.failed }
    Text(
        if (coming == null) stringResource(R.string.home_no_voice)
        else stringResource(R.string.home_voice_coming, megabytes(coming.bytes), megabytes(coming.of)),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().clickable(onClick = onChoose).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun VoiceRow(
    model: VoiceModel,
    inUse: Boolean,
    here: Boolean,
    download: VoiceDownloads.State?,
    canFetch: Boolean,
    onUse: () -> Unit,
    onFetch: () -> Unit,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val source = model.source
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(nameOf(model)),
                fontSize = 15.sp,
                fontWeight = if (inUse) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            if (inUse) Text(stringResource(R.string.voice_in_use), fontSize = 12.sp, color = cs.primary)
            else if (!here && source == null) {
                Text(stringResource(R.string.voice_not_here), fontSize = 12.sp, color = cs.onSurfaceVariant)
            }
        }
        Text(stringResource(noteOf(model)), fontSize = 12.sp, color = cs.onSurface.copy(alpha = 0.6f))
        if (download != null && !download.failed) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { download.bytes.toFloat() / download.of },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.voice_progress, megabytes(download.bytes), megabytes(download.of)),
                    fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = VoiceDownloads::cancel) { Text(stringResource(R.string.action_cancel)) }
            }
        } else if (!here && source != null) {
            if (download != null) {
                Text(stringResource(R.string.voice_failed), fontSize = 12.sp, color = cs.error)
            }
            TextButton(onClick = onFetch, enabled = canFetch) {
                Text(stringResource(R.string.voice_download, megabytes(source.bytes)))
            }
        } else if (here && !inUse) {
            Row {
                TextButton(onClick = onUse) { Text(stringResource(R.string.voice_use)) }
                if (source != null) {
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onRemove) {
                        Text(stringResource(R.string.voice_remove), color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun nameOf(m: VoiceModel) = when (m) {
    VoiceModel.TILAWA_LITE -> R.string.voice_tilawa_lite
    VoiceModel.TILAWA_FULL -> R.string.voice_tilawa_full
    else -> R.string.voice_quranlab
}

private fun noteOf(m: VoiceModel) = when (m) {
    VoiceModel.TILAWA_LITE -> R.string.voice_tilawa_lite_note
    VoiceModel.TILAWA_FULL -> R.string.voice_tilawa_full_note
    else -> R.string.voice_quranlab_note
}

private fun megabytes(b: Long) = f("%.0f MB", b / 1_000_000.0)
