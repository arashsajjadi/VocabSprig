package com.arashsajjadi.vocabsprig.sync.nearby

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.util.UUID

data class PairedDevice(val name: String, val address: String)

/**
 * Secure Bluetooth Classic (RFCOMM) with devices already paired in Android's settings. It never scans, never
 * becomes discoverable and has no unencrypted fallback. Listening lasts only while one side waits.
 */
class BluetoothLink(private val context: Context) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    val supported: Boolean get() = adapter != null

    val enabled: Boolean get() = adapter?.isEnabled == true

    /** The runtime permission still needed, or null. Before Android 12 there is none to ask for. */
    fun missingPermission(): String? = Manifest.permission.BLUETOOTH_CONNECT.takeIf {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission") // Checked by ready().
    fun pairedDevices(): List<PairedDevice> = ready().bondedDevices.orEmpty()
        .map { PairedDevice(it.name?.takeIf(String::isNotBlank) ?: it.address, it.address) }
        .sortedBy { it.name.lowercase() }

    /** Waits for one paired device to connect, then stops listening. */
    @SuppressLint("MissingPermission")
    suspend fun listen(timeoutMs: Int = LISTEN_TIMEOUT_MS): PeerConnection = withContext(Dispatchers.IO) {
        val server = ready().listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_ID)
        connectionOf(blocking(server, closeAfterSuccess = true) { server.accept(timeoutMs) })
    }

    @SuppressLint("MissingPermission")
    suspend fun connect(address: String): PeerConnection = withContext(Dispatchers.IO) {
        val socket = ready().getRemoteDevice(address).createRfcommSocketToServiceRecord(SERVICE_ID)
        blocking(socket, closeAfterSuccess = false) { socket.connect() }
        connectionOf(socket)
    }

    private fun ready(): BluetoothAdapter {
        val found = adapter ?: throw IOException("This device has no Bluetooth")
        if (missingPermission() != null) throw SecurityException("Nearby devices permission is off")
        if (!found.isEnabled) throw IOException("Bluetooth is off")
        return found
    }

    private fun connectionOf(socket: BluetoothSocket) =
        PeerConnection(socket.inputStream, socket.outputStream, socket::close)

    /** A blocking socket call only returns early if its socket is closed, so cancelling closes it. */
    private suspend fun <T> blocking(socket: Closeable, closeAfterSuccess: Boolean, call: () -> T): T =
        coroutineScope {
            var succeeded = false
            val guard = launch(Dispatchers.Default) {
                try {
                    awaitCancellation()
                } finally {
                    if (closeAfterSuccess || !succeeded) socket.close()
                }
            }
            try {
                call().also { succeeded = true }
            } catch (e: IOException) {
                ensureActive()
                throw e
            } finally {
                guard.cancel()
            }
        }

    private companion object {
        const val SERVICE_NAME = "VocabSprig exchange"
        val SERVICE_ID: UUID = UUID.fromString("5b0c9d7e-2f4a-4d0b-9a57-6c3e1b8f4a92")
        const val LISTEN_TIMEOUT_MS = 2 * 60_000
    }
}
