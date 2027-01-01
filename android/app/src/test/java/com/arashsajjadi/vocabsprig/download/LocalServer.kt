package com.arashsajjadi.vocabsprig.download

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/** A small HTTP server for one test: every connection gets one answer from [handler]. */
class LocalServer(var handler: (Request) -> Reply) : AutoCloseable {
    data class Request(val path: String, val headers: Map<String, String>)

    /** [length] may claim more than [body] to cut the connection short. */
    class Reply(val status: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap(), val length: Int = body.size)

    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf())

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val connection = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { serve(connection) } }
            }
        }
    }

    fun url(path: String = "/file") = "http://127.0.0.1:${socket.localPort}$path"

    private fun serve(connection: Socket): Unit = connection.use {
        val reader = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val path = reader.readLine()?.split(' ')?.getOrNull(1) ?: return
        val headers = generateSequence { reader.readLine() }.takeWhile { line -> line.isNotEmpty() }
            .associate { line -> line.substringBefore(':').lowercase() to line.substringAfter(':').trim() }
        val request = Request(path, headers)
        requests.add(request)
        val reply = handler(request)
        val head = buildString {
            append("HTTP/1.1 ${reply.status} Test\r\n")
            append("Content-Length: ${reply.length}\r\nConnection: close\r\n")
            reply.headers.forEach { (name, value) -> append("$name: $value\r\n") }
            append("\r\n")
        }
        val out = it.getOutputStream()
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(reply.body)
        out.flush()
    }

    override fun close() = socket.close()

    companion object {
        /** Answers with [data], honouring a "bytes=N-" range as a file server does. */
        fun file(data: ByteArray): (Request) -> Reply = { request ->
            val from = request.headers["range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
            if (from == null) {
                Reply(200, data)
            } else {
                Reply(206, data.copyOfRange(from, data.size), mapOf("Content-Range" to "bytes $from-${data.size - 1}/${data.size}"))
            }
        }
    }
}
