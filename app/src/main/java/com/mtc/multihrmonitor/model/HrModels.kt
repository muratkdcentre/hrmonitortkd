package com.mtc.multihrmonitor.model

import java.util.Locale

enum class HrZone(
    val code: String,
    val label: String,
    val rangeText: String,
    val weight: Double
) {
    REST("REST", "Warmup / Rest", "< 50%", 0.0),
    Z1("Z1", "Very Light", "50–59%", 1.0),
    Z2("Z2", "Aerobic Base", "60–69%", 2.0),
    Z3("Z3", "Tempo", "70–79%", 3.0),
    Z4("Z4", "Threshold", "80–89%", 4.0),
    Z5("Z5", "Max / VO2", "90–100%", 5.0);

    companion object {
        fun fromBpm(bpm: Int, maxHr: Int): HrZone {
            if (bpm <= 0 || maxHr <= 0) return REST
            val pct = (bpm.toDouble() / maxHr.toDouble()) * 100.0
            return when {
                pct >= 90.0 -> Z5
                pct >= 80.0 -> Z4
                pct >= 70.0 -> Z3
                pct >= 60.0 -> Z2
                pct >= 50.0 -> Z1
                else -> REST
            }
        }
    }
}

enum class ConnectionStatus(val label: String) {
    CONNECTING("Menghubungkan..."),
    CONNECTED("Live"),
    RECONNECTING("Menyambung ulang..."),
    DISCONNECTED("Terputus"),
    NO_HR_SERVICE("Bukan Sensor HR"),
    SIMULATED("Simulasi")
}

data class ScannedBleDevice(
    val address: String,
    val name: String,
    val rssi: Int,
    val advertisesHrService: Boolean,
    val lastSeenMs: Long
)

data class AthleteHrSlot(
    val macAddress: String,
    val deviceName: String,
    val customName: String,
    val maxHr: Int = 195,
    val currentBpm: Int = 0,
    val lastPacketMs: Long = 0L,
    val status: ConnectionStatus = ConnectionStatus.CONNECTING,
    val batteryPercent: Int? = null,
    val isSimulated: Boolean = false,
    val restSeconds: Long = 0L,
    val z1Seconds: Long = 0L,
    val z2Seconds: Long = 0L,
    val z3Seconds: Long = 0L,
    val z4Seconds: Long = 0L,
    val z5Seconds: Long = 0L,
    val peakBpm: Int = 0,
    val hrSum: Long = 0L,
    val hrSamples: Long = 0L
) {
    val percentageMax: Int
        get() = if (currentBpm > 0 && maxHr > 0) {
            ((currentBpm.toDouble() / maxHr.toDouble()) * 100.0).toInt()
        } else 0

    val activeZone: HrZone
        get() = HrZone.fromBpm(currentBpm, maxHr)

    val averageBpm: Int
        get() = if (hrSamples > 0) (hrSum / hrSamples).toInt() else 0

    val edwardsTrimp: Double
        get() = (z1Seconds / 60.0) * 1.0 +
                (z2Seconds / 60.0) * 2.0 +
                (z3Seconds / 60.0) * 3.0 +
                (z4Seconds / 60.0) * 4.0 +
                (z5Seconds / 60.0) * 5.0

    val totalZonedSeconds: Long
        get() = z1Seconds + z2Seconds + z3Seconds + z4Seconds + z5Seconds
}

fun formatDurationMmSs(totalSeconds: Long): String {
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

fun formatDurationHhMmSs(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val mins = (totalSeconds % 3600L) / 60L
    val secs = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
}
