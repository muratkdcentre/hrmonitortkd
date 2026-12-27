package com.mtc.multihrmonitor

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mtc.multihrmonitor.model.*
import com.mtc.multihrmonitor.viewmodel.HrMonitorViewModel
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color(0xFF090D16),
                    surface = Color(0xFF111827),
                    primary = Color(0xFF38BDF8),
                    secondary = Color(0xFF10B981)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF090D16)
                ) {
                    HrMonitorApp()
                }
            }
        }
    }
}

private fun requiredPermissions(): Array<String> {
    val perms = mutableListOf<String>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        perms.add(Manifest.permission.BLUETOOTH_SCAN)
        perms.add(Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        perms.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    return perms.toTypedArray()
}

private fun zoneColors(zone: HrZone): Triple<Color, Color, Color> {
    return when (zone) {
        HrZone.REST -> Triple(Color(0xFF141C2B), Color(0xFF0F1623), Color(0xFF64748B))
        HrZone.Z1 -> Triple(Color(0xFF0C3654), Color(0xFF09253B), Color(0xFF38BDF8))
        HrZone.Z2 -> Triple(Color(0xFF084233), Color(0xFF062E24), Color(0xFF10B981))
        HrZone.Z3 -> Triple(Color(0xFF523907), Color(0xFF3B2805), Color(0xFFF59E0B))
        HrZone.Z4 -> Triple(Color(0xFF5E2208), Color(0xFF421705), Color(0xFFF97316))
        HrZone.Z5 -> Triple(Color(0xFF611018), Color(0xFF420A10), Color(0xFFEF4444))
    }
}

@Composable
fun HrMonitorApp(vm: HrMonitorViewModel = viewModel()) {
    val context = LocalContext.current
    val athletes by vm.athletes.collectAsState()
    val isRunning by vm.isSessionRunning.collectAsState()
    val sessionSeconds by vm.sessionSeconds.collectAsState()
    val isScanning by vm.isScanning.collectAsState()
    val scannedDevices by vm.scannedDevices.collectAsState()

    var showScanDialog by remember { mutableStateOf(false) }
    var editingAthlete by remember { mutableStateOf<AthleteHrSlot?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var pendingReconnectRecent by remember { mutableStateOf(false) }

    val enableBtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (vm.bleManager.isBluetoothEnabled()) {
            if (pendingReconnectRecent) {
                pendingReconnectRecent = false
                vm.reconnectRecentWearables()
            } else {
                showScanDialog = true
                vm.startBleScan()
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val btGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            results[Manifest.permission.BLUETOOTH_SCAN] == true &&
                    results[Manifest.permission.BLUETOOTH_CONNECT] == true
        } else {
            results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        }

        if (btGranted) {
            if (!vm.bleManager.isBluetoothEnabled()) {
                enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } else if (pendingReconnectRecent) {
                pendingReconnectRecent = false
                vm.reconnectRecentWearables()
            } else {
                showScanDialog = true
                vm.startBleScan()
            }
        } else {
            pendingReconnectRecent = false
            Toast.makeText(
                context,
                "Izin Bluetooth diperlukan untuk memindai wearable",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun ensureBluetoothReady(reconnectRecentOnly: Boolean = false) {
        pendingReconnectRecent = reconnectRecentOnly
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else if (!vm.bleManager.isBluetoothEnabled()) {
            enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else if (reconnectRecentOnly) {
            pendingReconnectRecent = false
            vm.reconnectRecentWearables()
        } else {
            showScanDialog = true
            vm.startBleScan()
        }
    }

    val recentCount = remember(athletes.size) { vm.getRecentWearableCount() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopControlBar(
            athleteCount = athletes.size,
            isRunning = isRunning,
            sessionSeconds = sessionSeconds,
            onToggleSession = { vm.toggleSession() },
            onRequestReset = { showResetConfirm = true },
            onExportCsv = {
                val intent = vm.buildCsvShareIntent()
                if (intent != null) {
                    context.startActivity(Intent.createChooser(intent, "Bagikan / Simpan CSV HR"))
                } else {
                    Toast.makeText(context, "Belum ada data atlet untuk diekspor", Toast.LENGTH_SHORT).show()
                }
            },
            onOpenScanner = { ensureBluetoothReady(reconnectRecentOnly = false) }
        )

        if (athletes.isEmpty()) {
            EmptyStateDashboard(
                recentWearableCount = recentCount,
                onOpenScanner = { ensureBluetoothReady(reconnectRecentOnly = false) },
                onReconnectRecent = { ensureBluetoothReady(reconnectRecentOnly = true) },
                onAddSimulated = { vm.addSimulatedAthlete() }
            )
        } else {
            val screenWidthDp = LocalConfiguration.current.screenWidthDp
            val columns = when {
                screenWidthDp < 600 -> 1
                athletes.size == 1 -> 1
                athletes.size in 2..4 -> 2
                athletes.size in 5..6 -> 3
                screenWidthDp >= 1100 -> 4
                else -> 3
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(athletes, key = { it.macAddress }) { slot ->
                    AthleteHrCard(
                        slot = slot,
                        isCompact = columns >= 3,
                        onEditClick = { editingAthlete = slot },
                        onRemoveClick = { vm.removeAthlete(slot.macAddress) }
                    )
                }
            }
        }
    }

    if (showScanDialog) {
        BleScannerDialog(
            isScanning = isScanning,
            scannedDevices = scannedDevices,
            connectedMacs = athletes.map { it.macAddress }.toSet(),
            onRefreshScan = {
                vm.stopBleScan()
                vm.startBleScan()
            },
            onToggleDevice = { vm.toggleWearable(it) },
            onAddSimulated = { vm.addSimulatedAthlete() },
            onDismiss = {
                vm.stopBleScan()
                showScanDialog = false
            }
        )
    }

    editingAthlete?.let { target ->
        EditAthleteDialog(
            slot = target,
            onSave = { newName, newMaxHr ->
                vm.updateAthleteConfig(target.macAddress, newName, newMaxHr)
                editingAthlete = null
            },
            onDismiss = { editingAthlete = null }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = Color(0xFF151E2E),
            title = { Text("Reset Timer & Menit Zona?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Waktu sesi dan catatan Z1–Z5 semua atlet akan dikembalikan ke 00:00. Koneksi wearable tetap tersambung.",
                    color = Color(0xFFCBD5E1)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.resetSession()
                        showResetConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text("Reset Sekarang", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Batal", color = Color(0xFF94A3B8))
                }
            }
        )
    }
}

@Composable
fun TopControlBar(
    athleteCount: Int,
    isRunning: Boolean,
    sessionSeconds: Long,
    onToggleSession: () -> Unit,
    onRequestReset: () -> Unit,
    onExportCsv: () -> Unit,
    onOpenScanner: () -> Unit
) {
    val isNarrowPhone = LocalConfiguration.current.screenWidthDp < 700

    Surface(
        color = Color(0xFF0E1420),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (isNarrowPhone) {
            // Compact 2-row layout for Pixel 7a portrait
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "MULTI-HR MONITOR",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                text = "BLE Broadcast • $athleteCount Wearable",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }

                    Button(
                        onClick = onOpenScanner,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BluetoothSearching,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "+ WEARABLE",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF162033), RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                if (isRunning) Color(0xFF10B981) else Color(0xFF28354D),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = formatDurationHhMmSs(sessionSeconds),
                            color = if (isRunning) Color(0xFF34D399) else Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = onToggleSession,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRunning) Color(0xFFF59E0B) else Color(0xFF10B981)
                            ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xFF06110D),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isRunning) "JEDA" else "MULAI",
                                color = Color(0xFF06110D),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp
                            )
                        }

                        OutlinedButton(
                            onClick = onRequestReset,
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reset",
                                tint = Color(0xFFCBD5E1),
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = onExportCsv,
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "CSV",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        } else {
            // Single-row wide bar for Pixel 7a landscape & Honor Pad 10
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "MULTI-HR MONITOR",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = "BLE Broadcast • $athleteCount Wearable",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF162033), RoundedCornerShape(10.dp))
                            .border(
                                1.dp,
                                if (isRunning) Color(0xFF10B981) else Color(0xFF28354D),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = formatDurationHhMmSs(sessionSeconds),
                            color = if (isRunning) Color(0xFF34D399) else Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Button(
                        onClick = onToggleSession,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRunning) Color(0xFFF59E0B) else Color(0xFF10B981)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF06110D),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isRunning) "JEDA" else "MULAI",
                            color = Color(0xFF06110D),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }

                    OutlinedButton(
                        onClick = onRequestReset,
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reset",
                            tint = Color(0xFFCBD5E1),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportCsv,
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "CSV",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    Button(
                        onClick = onOpenScanner,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BluetoothSearching,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "+ WEARABLE",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyStateDashboard(
    recentWearableCount: Int,
    onOpenScanner: () -> Unit,
    onReconnectRecent: () -> Unit,
    onAddSimulated: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            border = BorderStroke(1.dp, Color(0xFF1E293B)),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.widthIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .background(Color(0xFF0C4A6E), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Watch,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Belum Ada Wearable Terhubung",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "1. Aktifkan Broadcast Heart Rate di Garmin / smartwatch atlet.\n" +
                            "2. Tekan Scan Wearable BLE untuk memilih beberapa jam sekaligus.\n" +
                            "3. Tap bagian atas kotak untuk mengatur Nama Atlet & Max HR.",
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onOpenScanner,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Wearable BLE", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onAddSimulated,
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text("+ Simulasi", color = Color(0xFFCBD5E1))
                    }
                }

                if (recentWearableCount > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    TextButton(onClick = onReconnectRecent) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Sambung Ulang $recentWearableCount Jam Terakhir",
                            color = Color(0xFF34D399),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AthleteHrCard(
    slot: AthleteHrSlot,
    isCompact: Boolean,
    onEditClick: () -> Unit,
    onRemoveClick: () -> Unit
) {
    val activeZone = slot.activeZone
    val (bgTop, bgBottom, accent) = zoneColors(activeZone)

    val statusDotColor = when (slot.status) {
        ConnectionStatus.CONNECTED, ConnectionStatus.SIMULATED -> Color(0xFF22C55E)
        ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> Color(0xFFF59E0B)
        ConnectionStatus.DISCONNECTED, ConnectionStatus.NO_HR_SERVICE -> Color(0xFFEF4444)
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(2.dp, accent.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onEditClick() }
                        .padding(vertical = 2.dp, horizontal = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(statusDotColor, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = slot.customName,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (isCompact) 15.sp else 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit Nama & Max HR",
                        tint = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(14.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    slot.batteryPercent?.let { bat ->
                        Text(
                            text = "${bat}%",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { onEditClick() }
                    ) {
                        Text(
                            text = "MAX ${slot.maxHr}",
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = onRemoveClick,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Hapus",
                            tint = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = if (slot.currentBpm > 0) "${slot.currentBpm}" else "--",
                        color = Color.White,
                        fontSize = if (isCompact) 54.sp else 66.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.SansSerif,
                        lineHeight = if (isCompact) 54.sp else 66.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                        Text(
                            text = "BPM",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (slot.status != ConnectionStatus.CONNECTED && slot.status != ConnectionStatus.SIMULATED) {
                            Text(
                                text = slot.status.label,
                                color = Color(0xFFFBBF24),
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        color = accent,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = activeZone.code,
                            color = Color(0xFF060A12),
                            fontWeight = FontWeight.Black,
                            fontSize = if (isCompact) 18.sp else 22.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (slot.currentBpm > 0) "${slot.percentageMax}% HRmax" else "Menunggu sinyal",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = if (isCompact) 13.sp else 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "TRIMP ${String.format(Locale.US, "%.1f", slot.edwardsTrimp)}",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ZoneMiniBox(
                    zone = HrZone.Z1,
                    seconds = slot.z1Seconds,
                    isActive = activeZone == HrZone.Z1,
                    modifier = Modifier.weight(1f)
                )
                ZoneMiniBox(
                    zone = HrZone.Z2,
                    seconds = slot.z2Seconds,
                    isActive = activeZone == HrZone.Z2,
                    modifier = Modifier.weight(1f)
                )
                ZoneMiniBox(
                    zone = HrZone.Z3,
                    seconds = slot.z3Seconds,
                    isActive = activeZone == HrZone.Z3,
                    modifier = Modifier.weight(1f)
                )
                ZoneMiniBox(
                    zone = HrZone.Z4,
                    seconds = slot.z4Seconds,
                    isActive = activeZone == HrZone.Z4,
                    modifier = Modifier.weight(1f)
                )
                ZoneMiniBox(
                    zone = HrZone.Z5,
                    seconds = slot.z5Seconds,
                    isActive = activeZone == HrZone.Z5,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun ZoneMiniBox(
    zone: HrZone,
    seconds: Long,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val (_, _, accent) = zoneColors(zone)
    Box(
        modifier = modifier
            .background(
                color = if (isActive) accent.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.35f),
                shape = RoundedCornerShape(8.dp)
            )
            .border(
                width = if (isActive) 1.5.dp else 1.dp,
                color = if (isActive) accent else Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(vertical = 5.dp, horizontal = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = zone.code,
                color = accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = formatDurationMmSs(seconds),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
fun BleScannerDialog(
    isScanning: Boolean,
    scannedDevices: List<ScannedBleDevice>,
    connectedMacs: Set<String>,
    onRefreshScan: () -> Unit,
    onToggleDevice: (ScannedBleDevice) -> Unit,
    onAddSimulated: () -> Unit,
    onDismiss: () -> Unit
) {
    var showUnnamedDevices by remember { mutableStateOf(false) }
    val filteredList = remember(scannedDevices, showUnnamedDevices) {
        if (showUnnamedDevices) {
            scannedDevices
        } else {
            scannedDevices.filter { it.advertisesHrService || it.name.isNotBlank() }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF111827),
        modifier = Modifier.widthIn(max = 580.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pilih Wearable (Multi-Connect)",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = if (isScanning) "Memindai sinyal Bluetooth HR..." else "Pemindaian selesai",
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onRefreshScan) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Scan Ulang",
                        tint = Color(0xFF38BDF8)
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Checkbox(
                            checked = showUnnamedDevices,
                            onCheckedChange = { showUnnamedDevices = it }
                        )
                        Text(
                            text = "Sinyal tanpa nama",
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.sp
                        )
                    }
                    TextButton(onClick = onAddSimulated) {
                        Text("+ Simulasi", color = Color(0xFF34D399), fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (filteredList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (isScanning) {
                                CircularProgressIndicator(color = Color(0xFF38BDF8))
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            Text(
                                text = "Mencari smartwatch / chest strap...\nPastikan Broadcast HR di jam sudah aktif.",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredList, key = { it.address }) { dev ->
                            val isSelected = connectedMacs.contains(dev.address)
                            Surface(
                                color = if (isSelected) Color(0xFF0C4A6E) else Color(0xFF1E293B),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) Color(0xFF38BDF8) else Color(0xFF334155)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleDevice(dev) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = dev.name.ifBlank { "Perangkat BLE Tanpa Nama" },
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (dev.advertisesHrService) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Surface(
                                                    color = Color(0xFF065F46),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = "HR BROADCAST",
                                                        color = Color(0xFF34D399),
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = "${dev.address}  •  Sinyal ${dev.rssi} dBm",
                                            color = Color(0xFF94A3B8),
                                            fontSize = 11.sp
                                        )
                                    }

                                    Icon(
                                        imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.AddCircleOutline,
                                        contentDescription = null,
                                        tint = if (isSelected) Color(0xFF38BDF8) else Color(0xFF94A3B8),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
            ) {
                Text("Selesai (${connectedMacs.size})", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
fun EditAthleteDialog(
    slot: AthleteHrSlot,
    onSave: (String, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var nameInput by remember { mutableStateOf(slot.customName) }
    var maxHrInput by remember { mutableStateOf(slot.maxHr.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF111827),
        title = {
            Text(
                text = "Pengaturan Atlet & Max HR",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Wearable: ${slot.deviceName} (${slot.macAddress})",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Nama Atlet (Tampil di atas kotak)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = maxHrInput,
                    onValueChange = { maxHrInput = it.filter { ch -> ch.isDigit() }.take(3) },
                    label = { Text("Max HR (BPM)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    listOf(-5, -1, +1, +5).forEach { delta ->
                        OutlinedButton(
                            onClick = {
                                val current = maxHrInput.toIntOrNull() ?: 195
                                maxHrInput = (current + delta).coerceIn(100, 240).toString()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (delta > 0) "+$delta" else "$delta",
                                color = Color(0xFF38BDF8),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedMax = (maxHrInput.toIntOrNull() ?: 195).coerceIn(100, 240)
                    onSave(nameInput, parsedMax)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) {
                Text("Simpan", color = Color(0xFF06110D), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = Color(0xFF94A3B8))
            }
        }
    )
}
