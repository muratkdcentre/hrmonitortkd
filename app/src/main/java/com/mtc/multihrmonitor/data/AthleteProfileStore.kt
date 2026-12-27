package com.mtc.multihrmonitor.data

import android.content.Context

data class SavedAthleteProfile(
    val customName: String,
    val maxHr: Int
)

class AthleteProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("mtc_hr_profiles", Context.MODE_PRIVATE)

    fun getProfile(macAddress: String, fallbackName: String): SavedAthleteProfile {
        val cleanMac = macAddress.uppercase()
        val savedName = prefs.getString("name_$cleanMac", null)
        val savedMaxHr = prefs.getInt("maxhr_$cleanMac", 195)
        return SavedAthleteProfile(
            customName = if (!savedName.isNullOrBlank()) savedName else fallbackName,
            maxHr = savedMaxHr.coerceIn(100, 240)
        )
    }

    fun saveProfile(macAddress: String, customName: String, maxHr: Int) {
        val cleanMac = macAddress.uppercase()
        prefs.edit()
            .putString("name_$cleanMac", customName.trim())
            .putInt("maxhr_$cleanMac", maxHr.coerceIn(100, 240))
            .apply()
    }

    fun saveRecentWearableMacs(macs: List<String>) {
        val realMacs = macs.filterNot { it.startsWith("SIM:") }.map { it.uppercase() }
        if (realMacs.isNotEmpty()) {
            prefs.edit()
                .putStringSet("recent_wearable_macs", realMacs.toSet())
                .apply()
        }
    }

    fun getRecentWearableMacs(): List<String> {
        return prefs.getStringSet("recent_wearable_macs", emptySet())?.toList() ?: emptyList()
    }
}
