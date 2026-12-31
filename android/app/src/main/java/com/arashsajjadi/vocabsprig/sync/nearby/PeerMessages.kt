package com.arashsajjadi.vocabsprig.sync.nearby

import com.arashsajjadi.vocabsprig.sync.format.TransferException
import com.arashsajjadi.vocabsprig.sync.format.WireRanges
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/* The frames two devices exchange inside TLS: a type byte, a length and a bounded payload. */

@Serializable
internal data class Hello(
    val protocol: Int,
    val originId: String,
    val alias: String,
    val learnerIds: List<String>,
    val events: Int,
    val words: Int,
    val eventSchema: Int,
    val keyId: String,
    /** How often this side's key has been replaced; see KeyRing. */
    val keyGeneration: Int = 0,
    /** This side already trusts the other's certificate. */
    val trusted: Boolean,
    /** What this side holds, so only missing events are sent. */
    val received: WireRanges,
)

@Serializable
internal data class Decision(val accept: Boolean)

/** Sent only after the package has been stored. */
@Serializable
internal data class Receipt(val applied: Boolean, val received: WireRanges = emptyMap())

internal enum class Frame(val code: Int, val limit: Long) {
    HELLO(1, 1L shl 20),
    DECISION(2, 1024),
    KEY(3, 64),
    PACKAGE(4, 384L * 1024 * 1024),
    RECEIPT(5, 1L shl 20),
}

internal class Frames(private val input: DataInputStream, private val output: DataOutputStream) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun <T> send(frame: Frame, serializer: KSerializer<T>, value: T) =
        send(frame, json.encodeToString(serializer, value).toByteArray())

    fun send(frame: Frame, payload: ByteArray) {
        header(frame, payload.size.toLong())
        output.write(payload)
        output.flush()
    }

    fun send(frame: Frame, file: File) {
        header(frame, file.length())
        file.inputStream().use { it.copyTo(output) }
        output.flush()
    }

    fun <T> receive(frame: Frame, serializer: KSerializer<T>): T {
        val bytes = receive(frame)
        return runCatching { json.decodeFromString(serializer, bytes.decodeToString()) }
            .getOrElse { throw TransferException.Damaged(it) }
    }

    fun receive(frame: Frame): ByteArray {
        val length = expect(frame).toInt()
        return ByteArray(length).also { input.readFully(it) }
    }

    fun receive(frame: Frame, into: File) {
        var left = expect(frame)
        val buffer = ByteArray(16 * 1024)
        into.outputStream().use { sink ->
            while (left > 0) {
                val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (count < 0) throw TransferException.Damaged()
                sink.write(buffer, 0, count)
                left -= count
            }
        }
    }

    private fun header(frame: Frame, length: Long) {
        if (length > frame.limit) throw TransferException.TooLarge()
        output.writeByte(frame.code)
        output.writeLong(length)
    }

    private fun expect(frame: Frame): Long {
        if (input.readByte().toInt() != frame.code) throw TransferException.Damaged()
        val length = input.readLong()
        if (length !in 0..frame.limit) throw TransferException.TooLarge()
        return length
    }
}
