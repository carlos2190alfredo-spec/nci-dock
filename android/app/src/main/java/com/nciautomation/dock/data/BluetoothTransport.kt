package com.nciautomation.dock.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.nciautomation.dock.net.FramedSocket
import java.io.IOException
import java.util.UUID

/** Bluetooth clásico (RFCOMM) con un Mac ya vinculado en los ajustes de Android. Mismo cifrado que por red. */
@SuppressLint("MissingPermission")
object BluetoothTransport {
    private val SERVICE: UUID = UUID.fromString("6e43492d-446f-636b-8000-4e4349444f43")

    fun hasPermission(ctx: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun adapter(ctx: Context): BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter

    fun ready(ctx: Context): Boolean = hasPermission(ctx) && adapter(ctx)?.isEnabled == true

    fun bonded(ctx: Context): List<Pair<String, String>> =
        if (!ready(ctx)) emptyList() else adapter(ctx)?.bondedDevices.orEmpty().map { (it.name ?: it.address) to it.address }.sortedBy { it.first }

    private fun pick(ctx: Context, address: String, macName: String): BluetoothDevice {
        val all = adapter(ctx)?.bondedDevices.orEmpty()
        return all.firstOrNull { it.address == address } ?: all.firstOrNull { it.name == macName }
            ?: throw IOException(tr("el Mac no está vinculado por Bluetooth"))
    }

    fun open(ctx: Context, address: String, macName: String): FramedSocket {
        val socket = pick(ctx, address, macName).createRfcommSocketToServiceRecord(SERVICE)
        try {
            socket.connect()
        } catch (e: Exception) { try { socket.close() } catch (_: Exception) {}; throw e }
        return FramedSocket.stream(socket.inputStream, socket.outputStream) { socket.close() }
    }
}
