package com.arashsajjadi.vocabsprig.sync.nearby

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status

/**
 * TLS over any pair of blocking streams, because a Bluetooth socket is not a `java.net.Socket`. All the
 * cryptography is the platform's `SSLEngine`; this only moves its records to and from the wire. Both sides
 * must present a certificate.
 */
class TlsChannel private constructor(
    private val engine: SSLEngine,
    private val wireIn: InputStream,
    private val wireOut: OutputStream,
) : Closeable {
    private var netIn = ByteBuffer.allocate(engine.session.packetBufferSize)
    private var netOut = ByteBuffer.allocate(engine.session.packetBufferSize)

    /** Decrypted bytes not yet read; kept ready for reading. */
    private var appIn = ByteBuffer.allocate(engine.session.applicationBufferSize).apply { limit(0) }

    val peerCertificate: X509Certificate
        get() = engine.session.peerCertificates.first() as X509Certificate

    val input: InputStream = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (!appIn.hasRemaining()) if (!receive()) return -1
            val count = minOf(len, appIn.remaining())
            appIn.get(b, off, count)
            return count
        }
    }

    val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))

        override fun write(b: ByteArray, off: Int, len: Int) = send(ByteBuffer.wrap(b, off, len))

        override fun flush() = wireOut.flush()
    }

    private fun handshake() {
        engine.beginHandshake()
        while (true) {
            when (engine.handshakeStatus) {
                HandshakeStatus.NOT_HANDSHAKING, HandshakeStatus.FINISHED -> return
                HandshakeStatus.NEED_WRAP -> send(ByteBuffer.allocate(0))
                HandshakeStatus.NEED_TASK -> runTasks()
                else -> if (!receive()) throw IOException("The connection closed during the secure handshake")
            }
        }
    }

    /** Encrypts [source] into records and puts them on the wire. An empty source sends handshake data. */
    private fun send(source: ByteBuffer) {
        do {
            netOut.clear()
            val result = engine.wrap(source, netOut)
            if (result.status == Status.BUFFER_OVERFLOW) {
                netOut = ByteBuffer.allocate(netOut.capacity() * 2)
                continue
            }
            netOut.flip()
            wireOut.write(netOut.array(), 0, netOut.limit())
            if (result.status == Status.CLOSED) break
            if (result.handshakeStatus == HandshakeStatus.NEED_TASK) runTasks()
        } while (source.hasRemaining())
        wireOut.flush()
    }

    /** Takes one record off the wire, reading as much as it needs. False once the other side has closed. */
    private fun receive(): Boolean {
        while (true) {
            netIn.flip()
            appIn.compact()
            val result = engine.unwrap(netIn, appIn)
            netIn.compact()
            appIn.flip()
            when (result.status) {
                Status.OK -> {
                    if (result.handshakeStatus == HandshakeStatus.NEED_TASK) runTasks()
                    // A key update mid-stream needs an answer before the other side goes on.
                    if (engine.handshakeStatus == HandshakeStatus.NEED_WRAP) send(ByteBuffer.allocate(0))
                    return true
                }
                Status.BUFFER_OVERFLOW -> appIn = enlarge(appIn)
                Status.BUFFER_UNDERFLOW -> {
                    if (!netIn.hasRemaining()) netIn = ByteBuffer.allocate(netIn.capacity() * 2).put(netIn.flip() as ByteBuffer)
                    val count = wireIn.read(netIn.array(), netIn.position(), netIn.remaining())
                    if (count < 0) return false
                    netIn.position(netIn.position() + count)
                }
                Status.CLOSED, null -> return false
            }
        }
    }

    private fun enlarge(ready: ByteBuffer): ByteBuffer {
        val larger = ByteBuffer.allocate(ready.capacity() * 2)
        larger.put(ready)
        larger.flip()
        return larger
    }

    private fun runTasks() {
        while (true) (engine.delegatedTask ?: return).run()
    }

    override fun close() {
        runCatching {
            engine.closeOutbound()
            send(ByteBuffer.allocate(0))
        }
    }

    companion object {
        fun handshake(context: SSLContext, client: Boolean, input: InputStream, output: OutputStream): TlsChannel {
            val engine = context.createSSLEngine().apply {
                useClientMode = client
                if (!client) needClientAuth = true
            }
            return TlsChannel(engine, input, output).apply { handshake() }
        }
    }
}
