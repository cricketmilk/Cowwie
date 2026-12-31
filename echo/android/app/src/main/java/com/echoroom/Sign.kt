package com.echoroom

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * A line of the host's choosing as this phone's Bluetooth name: a second sign, seen in the Bluetooth lists of
 * phones nearby the way the hotspot's name is seen in their Wi-Fi lists. The phone's own name is
 * kept and put back when the room ends.
 */
object Sign {
    /** What the app must be allowed before it may touch the Bluetooth name. Nothing to ask on older phones. */
    val permissions: Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE) else emptyArray()

    fun allowed(context: Context) = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Sets the name and asks the phone to be visible for an hour. Returns what to tell the person. */
    @SuppressLint("MissingPermission")
    fun show(context: Context, store: Store, name: String): String {
        if (name.isBlank()) return "Enter some text for the sign first."
        val a = adapter(context) ?: return "This phone has no Bluetooth."
        return try {
            if (!a.isEnabled) {
                context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return "Turn Bluetooth on, then try again."
            }
            if (store.bluetoothName() == null) store.saveBluetoothName(a.name ?: "")
            a.name = name.take(60)
            // An hour is the longest a phone agrees to stay visible to others.
            context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 3600).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Bluetooth now shows \"$name\"."
        } catch (e: Exception) {
            "The Bluetooth name could not be changed on this phone."
        }
    }

    /** Puts the phone's own name back, if it was changed. */
    @SuppressLint("MissingPermission")
    fun restore(context: Context, store: Store) {
        val old = store.bluetoothName() ?: return
        store.saveBluetoothName(null)
        if (old.isNotEmpty() && allowed(context)) runCatching { adapter(context)?.name = old }
    }
}
