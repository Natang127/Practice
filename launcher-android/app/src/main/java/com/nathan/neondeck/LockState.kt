package com.nathan.neondeck

import android.content.Context
import java.security.MessageDigest

/** Lock settings shared by the launcher, the lock screen and the background service. */
object LockState {
    private fun p(c: Context) = c.getSharedPreferences("lock", Context.MODE_PRIVATE)
    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(("neondeck:" + s).toByteArray()).joinToString("") { "%02x".format(it) }

    fun enabled(c: Context) = p(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, on: Boolean) = p(c).edit().putBoolean("enabled", on).apply()
    fun hasPin(c: Context) = p(c).getString("pin", null) != null
    fun pinLength(c: Context) = p(c).getInt("len", 4)
    fun setPin(c: Context, pin: String) = p(c).edit().putString("pin", sha(pin)).putInt("len", pin.length).apply()
    fun clearPin(c: Context) = p(c).edit().remove("pin").apply()
    fun check(c: Context, pin: String) = p(c).getString("pin", null) == sha(pin)
    /** First install: code 5556, lock armed. Runs once. */
    fun firstRun(c: Context) {
        if (p(c).getBoolean("seeded", false)) return
        if (!hasPin(c)) setPin(c, "5556")
        p(c).edit().putBoolean("enabled", true).putBoolean("seeded", true).apply()
    }
    fun locked(c: Context) = p(c).getBoolean("locked", false)
    fun setLocked(c: Context, on: Boolean) = p(c).edit().putBoolean("locked", on).apply()
}
