package com.echoroom

import android.content.Context

/** The pairing and the last details typed, in the app's private preferences. */
class Store(context: Context) {
    private val p = context.getSharedPreferences("echo", Context.MODE_PRIVATE)

    fun pairing(): Pairing? {
        val site = p.getString("site", null) ?: return null
        val key = p.getString("key", null) ?: return null
        return Pairing(site, key)
    }

    fun savePairing(v: Pairing?) {
        p.edit().apply {
            if (v == null) remove("site").remove("key") else putString("site", v.site).putString("key", v.key)
        }.apply()
    }

    fun details() = Details(
        slug = p.getString("slug", "04")!!,
        tag = p.getString("tag", "SPEQI FREQI")!!,
        note = p.getString("note", "")!!,
        ttlMinutes = p.getInt("ttl", 45),
        open = p.getBoolean("open", true),
    )

    fun saveDetails(d: Details) {
        p.edit().putString("slug", d.slug).putString("tag", d.tag).putString("note", d.note)
            .putInt("ttl", d.ttlMinutes).putBoolean("open", d.open).apply()
    }

    /** Which this phone is: the room itself (true), or the remote for a room somewhere else. */
    fun host(): Boolean = p.getBoolean("host", false)
    fun saveHost(v: Boolean) = p.edit().putBoolean("host", v).apply()
    fun pocketKey(): String? = p.getString("pocket_key", null)
    fun savePocketKey(k: String) = p.edit().putString("pocket_key", k).apply()

    /** The text to show as the Bluetooth name; empty means the room's name. */
    fun signText(): String = p.getString("bt_text", "") ?: ""
    fun saveSignText(v: String) = p.edit().putString("bt_text", v).apply()

    /** The phone's own Bluetooth name while the room's is shown in its place; null when untouched. */
    fun bluetoothName(): String? = p.getString("bt_name", null)
    fun saveBluetoothName(v: String?) = p.edit().apply { if (v == null) remove("bt_name") else putString("bt_name", v) }.apply()

    /** Hours until the room takes itself down; 0 = only when told. */
    fun hours(): Double = p.getFloat("hours", 3f).toDouble()
    fun saveHours(h: Double) = p.edit().putFloat("hours", h.toFloat()).apply()
}
