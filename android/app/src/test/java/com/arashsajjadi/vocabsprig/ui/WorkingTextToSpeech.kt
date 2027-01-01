package com.arashsajjadi.vocabsprig.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowTextToSpeech
import java.io.File
import java.util.Locale

/**
 * A speech engine that works, with [addOfflineVoice] for its voice. Robolectric's own never reports that it
 * started, and writes audio too short to count, so the app rightly treats it as silent.
 */
@Implements(TextToSpeech::class)
class WorkingTextToSpeech : ShadowTextToSpeech() {
    @Implementation
    override fun __constructor__(
        context: Context,
        listener: TextToSpeech.OnInitListener?,
        engine: String?,
        packageName: String?,
        useFallback: Boolean,
    ) {
        super.__constructor__(context, listener, engine, packageName, useFallback)
        Handler(Looper.getMainLooper()).post { listener?.onInit(TextToSpeech.SUCCESS) }
    }

    @Implementation
    override fun synthesizeToFile(text: CharSequence, params: Bundle?, file: File, utteranceId: String): Int {
        file.writeBytes(ByteArray(100))
        utteranceProgressListener?.onDone(utteranceId)
        return TextToSpeech.SUCCESS
    }
}

fun addOfflineVoice() = ShadowTextToSpeech.addVoice(
    Voice("en-ca-test", Locale.CANADA, Voice.QUALITY_HIGH, Voice.LATENCY_LOW, false, emptySet()),
)

/** What the phone's voice has been asked to say, oldest first. */
fun spokenAloud(): List<String> =
    ShadowTextToSpeech.getLastTextToSpeechInstance()?.let { shadowOf(it).spokenTextList }.orEmpty()
