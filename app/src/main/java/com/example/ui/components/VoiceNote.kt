package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.ui.theme.FbBlue
import kotlinx.coroutines.delay
import java.io.File

/** Longest voice note, in seconds. Short notes keep uploads small on weak signal. */
const val MAX_VOICE_NOTE_SECONDS = 60

fun formatVoiceDuration(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Records a short voice note as AAC in an MP4 file (about 240 KB a minute). */
private class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    var outputFile: File? = null
        private set

    fun start(): Boolean = try {
        val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.mp4")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(22050)
        r.setAudioEncodingBitRate(32_000)
        r.setMaxDuration(MAX_VOICE_NOTE_SECONDS * 1000)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        outputFile = file
        true
    } catch (e: Exception) {
        Log.e("VoiceNoteRecorder", "Could not start recording: ${e.message}")
        release()
        false
    }

    fun stop(): File? {
        val r = recorder ?: return null
        return try {
            r.stop()
            outputFile
        } catch (e: Exception) {
            // stop() throws when almost nothing was recorded
            outputFile?.delete()
            null
        } finally {
            release()
        }
    }

    fun release() {
        runCatching { recorder?.release() }
        recorder = null
    }
}

/**
 * Record-a-voice-note panel used in the post composer.
 * [onRecorded] gets the local file URI and the length in seconds, or null when the note is deleted.
 */
@Composable
fun VoiceRecorderPanel(
    recordedUri: String?,
    recordedSeconds: Int,
    onRecorded: (uri: String?, seconds: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val recorder = remember { VoiceNoteRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    fun startRecording() {
        error = null
        if (recorder.start()) {
            elapsed = 0
            isRecording = true
        } else {
            error = "Could not start the microphone. Please try again."
        }
    }

    fun stopRecording() {
        isRecording = false
        val file = recorder.stop()
        if (file != null && elapsed >= 1) {
            onRecorded(Uri.fromFile(file).toString(), elapsed.coerceAtMost(MAX_VOICE_NOTE_SECONDS))
        } else {
            error = "That was too short. Hold on a little longer."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else error = "Yarkhoon needs the microphone to record a voice post."
    }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(1000)
            elapsed += 1
            if (elapsed >= MAX_VOICE_NOTE_SECONDS) stopRecording()
        }
    }

    DisposableEffect(Unit) {
        onDispose { recorder.release() }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = FbBlue.copy(alpha = 0.07f),
        modifier = modifier.fillMaxWidth().testTag("voice_recorder_panel")
    ) {
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Voice post · آواز میں پوسٹ",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Speak in Khowar, Urdu or any language, up to $MAX_VOICE_NOTE_SECONDS seconds.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))

            if (recordedUri != null && !isRecording) {
                VoiceNotePlayer(audioUrl = recordedUri, durationSec = recordedSeconds)
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = {
                    runCatching { Uri.parse(recordedUri).path?.let { File(it).delete() } }
                    onRecorded(null, 0)
                }) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete and record again")
                }
            } else {
                FilledIconButton(
                    onClick = {
                        if (isRecording) {
                            stopRecording()
                        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            startRecording()
                        } else {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.size(64.dp).testTag("voice_record_btn"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isRecording) Color(0xFFD32F2F) else FbBlue
                    )
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (isRecording) "Stop recording" else "Start recording",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (isRecording) "Recording ${formatVoiceDuration(elapsed)} / ${formatVoiceDuration(MAX_VOICE_NOTE_SECONDS)} · tap to stop"
                    else "Tap the microphone to record",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isRecording) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            error?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Small play/pause bar for a voice note. Audio is only downloaded after the person taps play. */
@Composable
fun VoiceNotePlayer(audioUrl: String, durationSec: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var player by remember(audioUrl) { mutableStateOf<ExoPlayer?>(null) }
    var isPlaying by remember(audioUrl) { mutableStateOf(false) }
    var positionSec by remember(audioUrl) { mutableStateOf(0) }
    var failed by remember(audioUrl) { mutableStateOf(false) }

    DisposableEffect(audioUrl) {
        onDispose {
            player?.release()
            player = null
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            positionSec = ((player?.currentPosition ?: 0L) / 1000L).toInt()
            delay(500)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(24.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("voice_note_player"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = {
                val p = player ?: ExoPlayer.Builder(context).build().also { created ->
                    created.setMediaItem(MediaItem.fromUri(audioUrl))
                    created.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            isPlaying = playing
                        }

                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) {
                                created.seekTo(0)
                                created.pause()
                                positionSec = 0
                            }
                        }

                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            failed = true
                            isPlaying = false
                        }
                    })
                    created.prepare()
                    player = created
                }
                if (p.isPlaying) p.pause() else p.play()
            },
            modifier = Modifier
                .size(40.dp)
                .background(FbBlue, CircleShape)
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause voice note" else "Play voice note",
                tint = Color.White
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            val total = durationSec.coerceAtLeast(1)
            LinearProgressIndicator(
                progress = { (positionSec.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = FbBlue
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (failed) "Could not play this voice note" else "🎤 ${formatVoiceDuration(positionSec)} / ${formatVoiceDuration(durationSec)}",
                style = MaterialTheme.typography.labelSmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
