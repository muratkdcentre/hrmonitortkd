package com.mtc.multihrmonitor.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.mtc.multihrmonitor.model.ConnectionStatus
import com.mtc.multihrmonitor.model.ScannedBleDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class BleHrManager(private val context: Context) {

    companion object {
        val HR_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HR_MEASUREMENT_CHAR_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL_CHAR_UUID: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    interface Listener {
        fun onDeviceStatusChanged(macAddress: String, status: ConnectionStatus)
        fun onHeartRateReceived(macAddress: String, bpm: Int)
        fun onBatteryLevelReceived(macAddress: String, batteryPercent: Int)
    }

    var listener: Listener? = null

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val discoveredMap = ConcurrentHashMap<String, ScannedBleDevice>()
    private val _scannedDevices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val scannedDevices: StateFlow<List<ScannedBleDevice>> = _scannedDevices.asStateFlow()

    private val trackedDevices = ConcurrentHashMap<String, BluetoothDevice>()
    private val activeGatts = ConcurrentHashMap<String, BluetoothGatt>()
    private val connectQueue = ArrayDeque<BluetoothDevice>()
    private var isProcessingQueue = false

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun startScan() {
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        if (_isScanning.value) return

        discoveredMap.clear()

        // Also seed devices already connected via GATT on this phone/tablet (e.g. Garmin paired to Pixel 7a)
        try {
            val systemConnected = bluetoothManager?.getConnectedDevices(BluetoothProfile.GATT) ?: emptyList()
            val now = System.currentTimeMillis()
            for (dev in systemConnected) {
                val addr = dev.address ?: continue
                val devName = try { dev.name?.trim().orEmpty() } catch (_: Exception) { "" }
                discoveredMap[addr] = ScannedBleDevice(
                    address = addr,
                    name = devName,
                    rssi = -45,
                    advertisesHrService = false,
                    lastSeenMs = now
                )
            }
        } catch (_: Exception) {
        }
        publishScannedList()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
        } catch (_: Exception) {
            _isScanning.value = false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!_isScanning.value) return
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        } finally {
            _isScanning.value = false
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val recordName = result.scanRecord?.deviceName
            val deviceName = try { device.name } catch (_: Exception) { null }
            val resolvedName = when {
                !recordName.isNullOrBlank() -> recordName.trim()
                !deviceName.isNullOrBlank() -> deviceName.trim()
                else -> ""
            }

            val advertisesHr = result.scanRecord?.serviceUuids?.contains(ParcelUuid(HR_SERVICE_UUID)) == true

            val existing = discoveredMap[address]
            val finalName = if (resolvedName.isNotEmpty()) resolvedName else (existing?.name ?: "")
            val finalAdvertisesHr = advertisesHr || (existing?.advertisesHrService == true)

            discoveredMap[address] = ScannedBleDevice(
                address = address,
                name = finalName,
                rssi = result.rssi,
                advertisesHrService = finalAdvertisesHr,
                lastSeenMs = System.currentTimeMillis()
            )

            publishScannedList()
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
        }
    }

    private fun publishScannedList() {
        val sorted = discoveredMap.values.sortedWith(
            compareByDescending<ScannedBleDevice> { it.advertisesHrService }
                .thenByDescending { it.name.isNotEmpty() }
                .thenByDescending { it.rssi }
        )
        _scannedDevices.value = sorted
    }

    @SuppressLint("MissingPermission")
    fun connectDevice(macAddress: String) {
        val adapter = bluetoothAdapter ?: return
        val device = try {
            adapter.getRemoteDevice(macAddress)
        } catch (_: Exception) {
            return
        }

        trackedDevices[macAddress] = device
        listener?.onDeviceStatusChanged(macAddress, ConnectionStatus.CONNECTING)

        activeGatts.remove(macAddress)?.let { oldGatt ->
            try {
                oldGatt.disconnect()
                oldGatt.close()
            } catch (_: Exception) {
            }
        }

        synchronized(connectQueue) {
            if (connectQueue.none { it.address == macAddress }) {
                connectQueue.addLast(device)
            }
        }
        processNextInQueue()
    }

    @SuppressLint("MissingPermission")
    private fun processNextInQueue() {
        if (isProcessingQueue) return
        val nextDevice = synchronized(connectQueue) {
            if (connectQueue.isEmpty()) null else connectQueue.removeFirst()
        } ?: return

        if (!trackedDevices.containsKey(nextDevice.address)) {
            processNextInQueue()
            return
        }

        isProcessingQueue = true
        mainHandler.post {
            try {
                val gatt = nextDevice.connectGatt(
                    context,
                    false,
                    createGattCallback(nextDevice.address),
                    BluetoothDevice.TRANSPORT_LE
                )
                if (gatt != null) {
                    activeGatts[nextDevice.address] = gatt
                } else {
                    listener?.onDeviceStatusChanged(nextDevice.address, ConnectionStatus.DISCONNECTED)
                }
            } catch (_: Exception) {
                listener?.onDeviceStatusChanged(nextDevice.address, ConnectionStatus.DISCONNECTED)
            }

            mainHandler.postDelayed({
                isProcessingQueue = false
                processNextInQueue()
            }, 400L)
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnectDevice(macAddress: String) {
        trackedDevices.remove(macAddress)
        synchronized(connectQueue) {
            connectQueue.removeAll { it.address == macAddress }
        }
        activeGatts.remove(macAddress)?.let { gatt ->
            try {
                gatt.disconnect()
                gatt.close()
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnectAll() {
        stopScan()
        val addresses = trackedDevices.keys.toList()
        addresses.forEach { disconnectDevice(it) }
    }

    private fun createGattCallback(macAddress: String): BluetoothGattCallback {
        return object : BluetoothGattCallback() {

            @SuppressLint("MissingPermission")
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (!trackedDevices.containsKey(macAddress)) {
                    try {
                        gatt.close()
                    } catch (_: Exception) {
                    }
                    return
                }

                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    listener?.onDeviceStatusChanged(macAddress, ConnectionStatus.CONNECTED)
                    mainHandler.postDelayed({
                        try {
                            gatt.discoverServices()
                        } catch (_: Exception) {
                        }
                    }, 200L)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    activeGatts.remove(macAddress)
                    try {
                        gatt.close()
                    } catch (_: Exception) {
                    }

                    if (trackedDevices.containsKey(macAddress)) {
                        listener?.onDeviceStatusChanged(macAddress, ConnectionStatus.RECONNECTING)
                        mainHandler.postDelayed({
                            val device = trackedDevices[macAddress]
                            if (device != null) {
                                synchronized(connectQueue) {
                                    if (connectQueue.none { it.address == macAddress }) {
                                        connectQueue.addLast(device)
                                    }
                                }
                                processNextInQueue()
                            }
                        }, 1500L)
                    }
                }
            }

            @SuppressLint("MissingPermission")
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) return

                val hrService = gatt.getService(HR_SERVICE_UUID)
                val hrChar = hrService?.getCharacteristic(HR_MEASUREMENT_CHAR_UUID)

                if (hrChar == null) {
                    listener?.onDeviceStatusChanged(macAddress, ConnectionStatus.NO_HR_SERVICE)
                    return
                }

                gatt.setCharacteristicNotification(hrChar, true)
                val descriptor = hrChar.getDescriptor(CCCD_UUID)
                if (descriptor != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    } else {
                        @Suppress("DEPRECATION")
                        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        gatt.writeDescriptor(descriptor)
                    }
                }
            }

            @SuppressLint("MissingPermission")
            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                if (descriptor.characteristic.uuid == HR_MEASUREMENT_CHAR_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                    val batteryChar = gatt.getService(BATTERY_SERVICE_UUID)
                        ?.getCharacteristic(BATTERY_LEVEL_CHAR_UUID)
                    if (batteryChar != null) {
                        try {
                            gatt.readCharacteristic(batteryChar)
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                handleCharacteristicData(macAddress, characteristic.uuid, value)
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                handleCharacteristicData(macAddress, characteristic.uuid, value)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    handleCharacteristicData(macAddress, characteristic.uuid, value)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    @Suppress("DEPRECATION")
                    val value = characteristic.value ?: return
                    handleCharacteristicData(macAddress, characteristic.uuid, value)
                }
            }
        }
    }

    private fun handleCharacteristicData(macAddress: String, charUuid: UUID, data: ByteArray) {
        if (data.isEmpty()) return
        when (charUuid) {
            HR_MEASUREMENT_CHAR_UUID -> {
                val flags = data[0].toInt() and 0xFF
                val isUint16 = (flags and 0x01) != 0
                val bpm = if (isUint16 && data.size >= 3) {
                    ((data[2].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
                } else if (data.size >= 2) {
                    data[1].toInt() and 0xFF
                } else {
                    0
                }
                if (bpm in 25..245) {
                    listener?.onHeartRateReceived(macAddress, bpm)
                }
            }

            BATTERY_LEVEL_CHAR_UUID -> {
                val level = (data[0].toInt() and 0xFF).coerceIn(0, 100)
                listener?.onBatteryLevelReceived(macAddress, level)
            }
        }
    }
}
