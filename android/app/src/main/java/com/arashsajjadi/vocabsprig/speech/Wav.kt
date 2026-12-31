package com.arashsajjadi.vocabsprig.speech

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads a mono 16-bit PCM WAV file, the only kind the app bundles. */
fun readWav(bytes: ByteArray): Pcm {
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    fun tag() = ByteArray(4).also(buffer::get).decodeToString()
    require(bytes.size >= 12 && tag() == "RIFF") { "Not a WAV file" }
    buffer.int
    require(tag() == "WAVE") { "Not a WAV file" }
    var rate = 0
    while (buffer.remaining() >= 8) {
        val id = tag()
        val size = buffer.int
        require(size >= 0 && size <= buffer.remaining()) { "Truncated WAV chunk" }
        val next = buffer.position() + size + (size and 1)
        when (id) {
            "fmt " -> {
                val format = buffer.short.toInt()
                val channels = buffer.short.toInt()
                rate = buffer.int
                buffer.int
                buffer.short
                val bits = buffer.short.toInt()
                require(format == 1 && channels == 1 && bits == 16 && rate > 0) { "Only mono 16-bit PCM is read" }
            }
            "data" -> {
                require(rate > 0) { "The format must come before the data" }
                val samples = ShortArray(size / 2)
                buffer.asShortBuffer().get(samples)
                return Pcm(samples, rate)
            }
        }
        buffer.position(minOf(next, buffer.limit()))
    }
    throw IllegalArgumentException("No audio data")
}
