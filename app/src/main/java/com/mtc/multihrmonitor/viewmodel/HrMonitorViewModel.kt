package com.mtc.multihrmonitor.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mtc.multihrmonitor.ble.BleHrManager
import com.mtc.multihrmonitor.data.AthleteProfileStore
import com.mtc.multihrmonitor.model.AthleteHrSlot
import com.mtc.multihrmonitor.model.ConnectionStatus
import com.mtc.multihrmonitor.model.HrZone
import com.mtc.multihrmonitor.model.ScannedBleDevice
import com.mtc.multihrmonitor.model.formatDurationHhMmSs
import com.mtc.multihrmonitor.model.formatDurationMmSs
import com.mtc.multihrmonitor.service.HrMonitorForegroundService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

class HrMonitorViewModel(application: Application) : AndroidViewModel(application), BleHrManager.Listener {

    private val appContext = application.applicationContext
    private val profileStore = AthleteProfileStore(appContext)
    val bleManager = BleHrManager(appContext)

    private val _athletes = MutableStateFlow<List<AthleteHrSlot>>(emptyList())
    val athletes: StateFlow<List<AthleteHrSlot>> = _athletes.asStateFlow()

    private val _isSessionRunning = MutableStateFlow(false)
    val isSessionRunning: StateFlow<Boolean> = _isSessionRunning.asStateFlow()

    private val _sessionSeconds = MutableStateFlow(0L)
    val sessionSeconds: StateFlow<Long> = _sessionSeconds.asStateFlow()

    val isScanning: StateFlow<Boolean> = bleManager.isScanning
    val scannedDevices: StateFlow<List<ScannedBleDevice>> = bleManager.scannedDevices

    private var timerJob: Job? = null
    private var simCounter = 0

    init {
        bleManager.listener = this
    }

    fun startBleScan() {
        bleManager.startScan()
    }

    fun stopBleScan() {
        bleManager.stopScan()
    }

    fun getRecentWearableCount(): Int = profileStore.getRecentWearableMacs().size

    fun reconnectRecentWearables() {
        val recentMacs = profileStore.getRecentWearableMacs()
        for (mac in recentMacs) {
            if (_athletes.value.none { it.macAddress.equals(mac, ignoreCase = true) }) {
                val fallbackName = "Wearable ${mac.takeLast(5)}"
                val profile = profileStore.getProfile(mac, fallbackName)
                val newSlot = AthleteHrSlot(
                    macAddress = mac,
                    deviceName = fallbackName,
                    customName = profile.customName,
                    maxHr = profile.maxHr,
                    status = ConnectionStatus.CONNECTING
                )
                _athletes.update { it + newSlot }
                bleManager.connectDevice(mac)
            }
        }
        syncForegroundService()
    }

    fun toggleWearable(device: ScannedBleDevice) {
        val exists = _athletes.value.any { it.macAddress == device.address }
        if (exists) {
            removeAthlete(device.address)
        } else {
            val fallbackName = device.name.ifBlank { "Wearable ${device.address.takeLast(5)}" }
            val profile = profileStore.getProfile(device.address, fallbackName)

            val newSlot = AthleteHrSlot(
                macAddress = device.address,
                deviceName = fallbackName,
                customName = profile.customName,
                maxHr = profile.maxHr,
                status = ConnectionStatus.CONNECTING
            )

            _athletes.update { updatedList ->
                val next = updatedList + newSlot
                profileStore.saveRecentWearableMacs(next.map { it.macAddress })
                next
            }
            bleManager.connectDevice(device.address)
            syncForegroundService()
        }
    }

    fun addSimulatedAthlete() {
        simCounter += 1
        val simMac = String.format(Locale.US, "SIM:00:00:00:00:%02X", simCounter)
        val defaultNames = listOf("Wira", "Vincent", "Nia", "Willen", "Sabum Maria", "Reren")
        val fallbackName = defaultNames[(simCounter - 1) % defaultNames.size] +
                if (simCounter > defaultNames.size) " #$simCounter" else ""
        val profile = profileStore.getProfile(simMac, fallbackName)
        val startBpm = Random.nextInt(118, 168)

        val simSlot = AthleteHrSlot(
            macAddress = simMac,
            deviceName = "Garmin Sim #$simCounter",
            customName = profile.customName,
            maxHr = profile.maxHr,
            currentBpm = startBpm,
            lastPacketMs = System.currentTimeMillis(),
            status = ConnectionStatus.SIMULATED,
            batteryPercent = Random.nextInt(65, 99),
            isSimulated = true
        )
        _athletes.update { it + simSlot }
        syncForegroundService()
    }

    fun removeAthlete(macAddress: String) {
        if (!macAddress.startsWith("SIM:")) {
            bleManager.disconnectDevice(macAddress)
        }
        _athletes.update { list -> list.filterNot { it.macAddress == macAddress } }
        syncForegroundService()
    }

    fun updateAthleteConfig(macAddress: String, newName: String, newMaxHr: Int) {
        val cleanName = newName.trim().ifBlank { "Atlet" }
        val cleanMax = newMaxHr.coerceIn(100, 240)
        profileStore.saveProfile(macAddress, cleanName, cleanMax)

        _athletes.update { list ->
            list.map { slot ->
                if (slot.macAddress == macAddress) {
                    slot.copy(customName = cleanName, maxHr = cleanMax)
                } else {
                    slot
                }
            }
        }
    }

    fun toggleSession() {
        if (_isSessionRunning.value) {
            pauseSession()
        } else {
            startSession()
        }
    }

    fun startSession() {
        if (_isSessionRunning.value) return
        _isSessionRunning.value = true
        syncForegroundService()

        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive && _isSessionRunning.value) {
                delay(1000L)
                tickOneSecond()
            }
        }
    }

    fun pauseSession() {
        _isSessionRunning.value = false
        timerJob?.cancel()
        syncForegroundService()
    }

    fun resetSession() {
        pauseSession()
        _sessionSeconds.value = 0L
        _athletes.update { list ->
            list.map { slot ->
                slot.copy(
                    restSeconds = 0L,
                    z1Seconds = 0L,
                    z2Seconds = 0L,
                    z3Seconds = 0L,
                    z4Seconds = 0L,
                    z5Seconds = 0L,
                    peakBpm = 0,
                    hrSum = 0L,
                    hrSamples = 0L
                )
            }
        }
        syncForegroundService()
    }

    private fun tickOneSecond() {
        val now = System.currentTimeMillis()
        _sessionSeconds.update { it + 1L }

        _athletes.update { list ->
            list.map { slot ->
                val updatedSlot = if (slot.isSimulated) {
                    val delta = Random.nextInt(-3, 5)
                    val nextBpm = (slot.currentBpm + delta).coerceIn(95, slot.maxHr)
                    slot.copy(currentBpm = nextBpm, lastPacketMs = now)
                } else {
                    slot
                }

                val isSignalFresh = updatedSlot.currentBpm > 0 && (now - updatedSlot.lastPacketMs) <= 6000L
                if (!isSignalFresh) {
                    updatedSlot
                } else {
                    val zone = HrZone.fromBpm(updatedSlot.currentBpm, updatedSlot.maxHr)
                    updatedSlot.copy(
                        restSeconds = if (zone == HrZone.REST) updatedSlot.restSeconds + 1 else updatedSlot.restSeconds,
                        z1Seconds = if (zone == HrZone.Z1) updatedSlot.z1Seconds + 1 else updatedSlot.z1Seconds,
                        z2Seconds = if (zone == HrZone.Z2) updatedSlot.z2Seconds + 1 else updatedSlot.z2Seconds,
                        z3Seconds = if (zone == HrZone.Z3) updatedSlot.z3Seconds + 1 else updatedSlot.z3Seconds,
                        z4Seconds = if (zone == HrZone.Z4) updatedSlot.z4Seconds + 1 else updatedSlot.z4Seconds,
                        z5Seconds = if (zone == HrZone.Z5) updatedSlot.z5Seconds + 1 else updatedSlot.z5Seconds,
                        peakBpm = maxOf(updatedSlot.peakBpm, updatedSlot.currentBpm),
                        hrSum = updatedSlot.hrSum + updatedSlot.currentBpm,
                        hrSamples = updatedSlot.hrSamples + 1
                    )
                }
            }
        }

        if (_sessionSeconds.value % 5L == 0L) {
            syncForegroundService()
        }
    }

    override fun onDeviceStatusChanged(macAddress: String, status: ConnectionStatus) {
        _athletes.update { list ->
            list.map { slot ->
                if (slot.macAddress == macAddress) {
                    slot.copy(
                        status = status,
                        currentBpm = if (status == ConnectionStatus.DISCONNECTED || status == ConnectionStatus.NO_HR_SERVICE) 0 else slot.currentBpm
                    )
                } else {
                    slot
                }
            }
        }
    }

    override fun onHeartRateReceived(macAddress: String, bpm: Int) {
        val now = System.currentTimeMillis()
        _athletes.update { list ->
            list.map { slot ->
                if (slot.macAddress == macAddress) {
                    slot.copy(
                        currentBpm = bpm,
                        lastPacketMs = now,
                        status = ConnectionStatus.CONNECTED
                    )
                } else {
                    slot
                }
            }
        }
    }

    override fun onBatteryLevelReceived(macAddress: String, batteryPercent: Int) {
        _athletes.update { list ->
            list.map { slot ->
                if (slot.macAddress == macAddress) {
                    slot.copy(batteryPercent = batteryPercent)
                } else {
                    slot
                }
            }
        }
    }

    fun buildCsvShareIntent(): Intent? {
        val currentAthletes = _athletes.value
        if (currentAthletes.isEmpty()) return null

        val exportDir = File(appContext.cacheDir, "exports").apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val csvFile = File(exportDir, "MTC_HR_Session_$timestamp.csv")

        val sb = StringBuilder()
        sb.appendLine("Nama Atlet,Device MAC,Max HR,Avg HR,Peak HR,Durasi Sesi,REST (<50%) [mm:ss],Z1 (50-59%) [mm:ss],Z2 (60-69%) [mm:ss],Z3 (70-79%) [mm:ss],Z4 (80-89%) [mm:ss],Z5 (90-100%) [mm:ss],Z1 (menit),Z2 (menit),Z3 (menit),Z4 (menit),Z5 (menit),Edwards TRIMP")

        val sessionFmt = formatDurationHhMmSs(_sessionSeconds.value)
        for (a in currentAthletes) {
            val escapedName = a.customName.replace("\"", "\"\"")
            val safeName = "\"$escapedName\""
            val z1Min = String.format(Locale.US, "%.2f", a.z1Seconds / 60.0)
            val z2Min = String.format(Locale.US, "%.2f", a.z2Seconds / 60.0)
            val z3Min = String.format(Locale.US, "%.2f", a.z3Seconds / 60.0)
            val z4Min = String.format(Locale.US, "%.2f", a.z4Seconds / 60.0)
            val z5Min = String.format(Locale.US, "%.2f", a.z5Seconds / 60.0)
            val trimp = String.format(Locale.US, "%.1f", a.edwardsTrimp)

            sb.appendLine(
                "$safeName,${a.macAddress},${a.maxHr},${a.averageBpm},${a.peakBpm},$sessionFmt," +
                        "${formatDurationMmSs(a.restSeconds)}," +
                        "${formatDurationMmSs(a.z1Seconds)},${formatDurationMmSs(a.z2Seconds)}," +
                        "${formatDurationMmSs(a.z3Seconds)},${formatDurationMmSs(a.z4Seconds)}," +
                        "${formatDurationMmSs(a.z5Seconds)},$z1Min,$z2Min,$z3Min,$z4Min,$z5Min,$trimp"
            )
        }

        csvFile.writeText(sb.toString(), Charsets.UTF_8)

        val uri: Uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            csvFile
        )

        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "Laporan Zona HR Sesi Latihan ($timestamp)")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun syncForegroundService() {
        val count = _athletes.value.size
        if (count == 0 && !_isSessionRunning.value) {
            HrMonitorForegroundService.stop(appContext)
        } else {
            val stateLabel = if (_isSessionRunning.value) "Merekam" else "Standby"
            val timeStr = formatDurationHhMmSs(_sessionSeconds.value)
            HrMonitorForegroundService.startOrUpdate(
                appContext,
                "$stateLabel ($timeStr) • $count wearable terpasang"
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        bleManager.disconnectAll()
        HrMonitorForegroundService.stop(appContext)
    }
}
