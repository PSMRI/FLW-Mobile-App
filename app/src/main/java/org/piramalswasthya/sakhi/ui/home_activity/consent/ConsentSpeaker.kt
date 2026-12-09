package org.piramalswasthya.sakhi.ui.home_activity.consent

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Reads consent text aloud with the phone's built-in text-to-speech. A language counts as
 * supported only when an installed voice can speak it without network.
 */
class ConsentSpeaker(context: Context, private val onReady: () -> Unit) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var ready = false
    @Volatile
    private var lastUtteranceId: String? = null
    private var onFinished: ((completed: Boolean) -> Unit)? = null

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        mainHandler.post { onReady() }
    }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null && utteranceId == lastUtteranceId) finish(true)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (isCurrent(utteranceId)) finish(false)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (isCurrent(utteranceId)) finish(false)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) = Unit
        })
    }

    /** True when [utteranceId] belongs to the text being read now (not an earlier, stopped one). */
    private fun isCurrent(utteranceId: String?): Boolean {
        val current = lastUtteranceId ?: return false
        return utteranceId != null &&
                utteranceId.substringBeforeLast('_') == current.substringBeforeLast('_')
    }

    val isSpeaking: Boolean
        get() = lastUtteranceId != null

    fun isLanguageSupported(languageCode: String): Boolean {
        if (!ready) return false
        val locale = Locale.forLanguageTag(languageCode)
        val availability = try {
            tts.isLanguageAvailable(locale)
        } catch (e: Exception) {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
        if (availability < TextToSpeech.LANG_AVAILABLE) return false
        val voices = try {
            tts.voices
        } catch (e: Exception) {
            null
        } ?: return true
        return voices.any { voice ->
            voice.locale.language == locale.language &&
                    !voice.isNetworkConnectionRequired &&
                    !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
    }

    /**
     * Speaks [text] in [languageCode]. [onFinished] is called on the main thread with true when
     * the whole text was read to the end, false when it failed or was stopped.
     */
    fun speak(text: String, languageCode: String, onFinished: (completed: Boolean) -> Unit) {
        stop()
        if (!ready) {
            onFinished(false)
            return
        }
        tts.language = Locale.forLanguageTag(languageCode)
        val chunks = chunk(text)
        synchronized(this) {
            this.onFinished = onFinished
            lastUtteranceId = "consent_${System.nanoTime()}_${chunks.lastIndex}"
        }
        if (chunks.isEmpty()) {
            finish(true)
            return
        }
        val prefix = lastUtteranceId!!.substringBeforeLast('_')
        chunks.forEachIndexed { index, chunk ->
            // A failed enqueue gets no utterance callback, so end the reading here.
            if (tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, "${prefix}_$index") == TextToSpeech.ERROR) {
                tts.stop()
                finish(false)
                return
            }
        }
    }

    fun stop() {
        if (lastUtteranceId != null) {
            tts.stop()
            finish(false)
        }
    }

    fun shutdown() {
        synchronized(this) {
            onFinished = null
            lastUtteranceId = null
        }
        tts.stop()
        tts.shutdown()
    }

    private fun finish(completed: Boolean) {
        val callback = synchronized(this) {
            val c = onFinished
            onFinished = null
            lastUtteranceId = null
            c
        } ?: return
        mainHandler.post { callback(completed) }
    }

    /** Splits text into pieces the engine accepts, on paragraph and sentence boundaries. */
    private fun chunk(text: String): List<String> {
        val max = (TextToSpeech.getMaxSpeechInputLength() - 100).coerceAtLeast(500)
        val result = mutableListOf<String>()
        text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.forEach { paragraph ->
            var rest = paragraph
            while (rest.length > max) {
                val cut = rest.lastIndexOfAny(charArrayOf('.', '।', '?', '!', ' '), max)
                    .takeIf { it > 0 } ?: max
                result += rest.substring(0, cut + 1).trim()
                rest = rest.substring(cut + 1).trim()
            }
            if (rest.isNotEmpty()) result += rest
        }
        return result
    }
}
