package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import timber.log.Timber
import java.io.File

/**
 * Records the consent voice clip (AAC in an .m4a file) and plays it back.
 * Recording stops by itself at the limit given to [start].
 */
class ConsentVoiceRecorder(
    private val context: Context,
    private val onMaxDurationReached: () -> Unit,
) {

    private var maxDurationSec = 0

    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var outputFile: File? = null
    private var startedAt = 0L

    val isRecording: Boolean
        get() = recorder != null

    val isPlaying: Boolean
        get() = player?.isPlaying == true

    val elapsedSec: Int
        get() = if (recorder == null) 0 else ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()

    /**
     * Starts recording into [file], stopping by itself after [maxDurationSec].
     * Returns false if the microphone could not be started.
     */
    fun start(file: File, maxDurationSec: Int): Boolean {
        release()
        this.maxDurationSec = maxDurationSec
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(44_100)
            r.setMaxDuration(maxDurationSec * 1000)
            r.setOutputFile(file.absolutePath)
            r.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onMaxDurationReached()
            }
            r.prepare()
            r.start()
            recorder = r
            outputFile = file
            startedAt = SystemClock.elapsedRealtime()
            true
        } catch (e: Exception) {
            Timber.e(e, "Could not start consent recording")
            r.release()
            file.delete()
            false
        }
    }

    /** Stops recording. Returns the file and its length in seconds, or null if it failed. */
    fun stop(): Pair<File, Int>? {
        val r = recorder ?: return null
        val file = outputFile
        val duration = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
            .coerceAtMost(maxDurationSec)
        recorder = null
        outputFile = null
        return try {
            r.stop()
            if (file != null && file.length() > 0) file to duration else null
        } catch (e: Exception) {
            // stop() throws when nothing usable was recorded
            Timber.e(e, "Could not stop consent recording")
            file?.delete()
            null
        } finally {
            r.release()
        }
    }

    fun play(file: File, onComplete: () -> Unit): Boolean {
        stopPlayback()
        // Held in [player] before setup, so a failure below is released by stopPlayback().
        val p = MediaPlayer().also { player = it }
        return try {
            p.apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopPlayback()
                    onComplete()
                }
                prepare()
                start()
            }
            true
        } catch (e: Exception) {
            Timber.e(e, "Could not play consent recording")
            stopPlayback()
            false
        }
    }

    fun stopPlayback() {
        player?.let {
            try {
                if (it.isPlaying) it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        player = null
    }

    /** Stops everything. An unfinished recording is deleted. */
    fun release() {
        recorder?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            it.release()
            outputFile?.delete()
        }
        recorder = null
        outputFile = null
        stopPlayback()
    }
}
