package com.arashsajjadi.vocabsprig.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Which addresses a download may use, at the start and at every redirect. */
fun interface UrlPolicy {
    fun allows(url: URL): Boolean

    companion object {
        /** HTTPS only, at the publishers of the files the app accepts and their own file hosts. */
        val PUBLISHERS = UrlPolicy { url ->
            url.protocol == "https" && (url.port == -1 || url.port == 443) && url.userInfo == null &&
                url.host.lowercase().let { host ->
                    host == "huggingface.co" || host.endsWith(".huggingface.co") || host.endsWith(".hf.co") ||
                        host == "github.com" || host == "release-assets.githubusercontent.com" ||
                        host == "objects.githubusercontent.com"
                }
        }
    }
}

/** Why a download stopped. */
sealed class DownloadFailure(message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** The connection failed; another attempt may continue from the bytes kept. */
    class Network(message: String, cause: Throwable? = null) : DownloadFailure(message, cause)

    /** The publisher refused the file, or sent it somewhere the app does not accept. */
    class Unavailable(message: String) : DownloadFailure(message)

    /** The bytes were not the expected file, so nothing was kept. */
    class Corrupt(message: String) : DownloadFailure(message)

    class NoSpace(val needed: Long) : DownloadFailure("not enough storage")
}

/**
 * Fetches one file of known length and SHA-256, continuing where an earlier attempt stopped. Nothing longer
 * than the expected length is written, and a complete file whose digest differs is deleted.
 */
class HttpDownload(
    private val policy: UrlPolicy = UrlPolicy.PUBLISHERS,
    private val timeoutMs: Int = 60_000,
) {
    suspend fun fetch(url: String, bytes: Long, sha256: String, part: File, progress: (Long) -> Unit): Unit =
        withContext(Dispatchers.IO) {
            part.parentFile?.mkdirs()
            if (part.length() > bytes) part.delete()
            val kept = part.length()
            if (kept == bytes) {
                if (digest(part) == sha256) return@withContext
                part.delete()
                throw DownloadFailure.Corrupt("the kept file did not match")
            }
            val connection = connect(URL(url), kept)
            try {
                val from = when (connection.responseCode) {
                    HttpURLConnection.HTTP_PARTIAL -> {
                        val range = connection.getHeaderField("Content-Range").orEmpty()
                        if (!range.startsWith("bytes $kept-")) throw DownloadFailure.Network("unexpected range: $range")
                        kept
                    }
                    HttpURLConnection.HTTP_OK -> 0L
                    // The kept bytes no longer fit the file there; start again.
                    416 -> {
                        part.delete()
                        throw DownloadFailure.Network("the range was refused")
                    }
                    408, 429, in 500..599 -> throw DownloadFailure.Network("server answered ${connection.responseCode}")
                    else -> throw DownloadFailure.Unavailable("server answered ${connection.responseCode}")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                if (from > 0) hash(part, digest)
                var total = from
                progress(total)
                connection.inputStream.use { source ->
                    FileOutputStream(part, from > 0).use { out ->
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = read(source, buffer)
                            if (read < 0) break
                            total += read
                            if (total > bytes) {
                                out.close()
                                part.delete()
                                throw DownloadFailure.Corrupt("longer than expected")
                            }
                            digest.update(buffer, 0, read)
                            out.write(buffer, 0, read)
                            progress(total)
                        }
                        out.fd.sync()
                    }
                }
                if (total < bytes) throw DownloadFailure.Network("the connection ended early")
                if (digest.digest().toHex() != sha256) {
                    part.delete()
                    throw DownloadFailure.Corrupt("the file did not match")
                }
            } finally {
                connection.disconnect()
            }
        }

    /** Follows redirects itself, so every address can be checked. */
    private fun connect(start: URL, from: Long): HttpURLConnection {
        var url = start
        repeat(MAX_REDIRECTS) {
            if (!policy.allows(url)) throw DownloadFailure.Unavailable("refused address: ${url.protocol}://${url.host}")
            val connection = try {
                (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    // A generic name: the platform's default would describe the phone.
                    setRequestProperty("User-Agent", "VocabSprig")
                    setRequestProperty("Accept-Encoding", "identity")
                    if (from > 0) setRequestProperty("Range", "bytes=$from-")
                    connect()
                }
            } catch (failure: IOException) {
                throw DownloadFailure.Network("could not connect", failure)
            }
            val code = try {
                connection.responseCode
            } catch (failure: IOException) {
                connection.disconnect()
                throw DownloadFailure.Network("no answer", failure)
            }
            if (code !in REDIRECTS) return connection
            val next = connection.getHeaderField("Location")
            connection.disconnect()
            url = URL(url, next ?: throw DownloadFailure.Unavailable("redirect without an address"))
        }
        throw DownloadFailure.Unavailable("too many redirects")
    }

    private fun read(source: InputStream, buffer: ByteArray): Int = try {
        source.read(buffer)
    } catch (failure: IOException) {
        throw DownloadFailure.Network("the connection broke", failure)
    }

    private suspend fun digest(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        hash(file, digest)
        return digest.digest().toHex()
    }

    private suspend fun hash(file: File, digest: MessageDigest) {
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private companion object {
        const val BUFFER = 1 shl 18
        const val MAX_REDIRECTS = 6
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
