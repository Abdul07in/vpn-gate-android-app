package com.example

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

class MainActivity : ComponentActivity() {

    private val viewModel: VpnViewModel by viewModels()

    private val vpnServiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startVpnService()
        } else {
            viewModel.setConnectionState(false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme(dynamicColor = false) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    VpnAppScreen(
                        viewModel = viewModel,
                        onConnectClick = { connectVpn() },
                        onDisconnectClick = { disconnectVpn() }
                    )
                }
            }
        }
    }

    private fun connectVpn() {
        val server = viewModel.selectedServer.value ?: return
        try {
            val intent = VpnService.prepare(this)
            if (intent != null) {
                // Permission needed
                vpnServiceLauncher.launch(intent)
            } else {
                // Already have permission
                startVpnService()
            }
        } catch (e: SecurityException) {
            android.util.Log.e("MainActivity", "SecurityException during VpnService.prepare due to system UID/AppOps bug", e)
            // On some custom emulators, permission is already approved but prepare returns SecurityException. 
            // We can directly start the service.
            startVpnService()
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Exception during VpnService.prepare", e)
            startVpnService()
        }
    }

    private fun startVpnService() {
        val server = viewModel.selectedServer.value
        val serverName = server?.countryLong ?: "VPN Gate Server"
        val countryConfig = server?.countryShort ?: "JP"
        val ipConfig = server?.ip ?: ""
        val serviceIntent = Intent(this, GateVpnService::class.java).apply {
            action = GateVpnService.ACTION_CONNECT
            putExtra("SERVER_NAME", serverName)
            putExtra("SERVER_COUNTRY_SHORT", countryConfig)
            putExtra("SERVER_IP", ipConfig)
        }
        startService(serviceIntent)
        viewModel.setConnectionState(true)
    }

    private fun disconnectVpn() {
        val serviceIntent = Intent(this, GateVpnService::class.java).apply {
            action = GateVpnService.ACTION_DISCONNECT
        }
        startService(serviceIntent)
        viewModel.setConnectionState(false)
    }
}

fun countryCodeToEmoji(countryCode: String): String {
    if (countryCode.length != 2) return ""
    val firstLetter = Character.codePointAt(countryCode, 0) - 0x41 + 0x1F1E6
    val secondLetter = Character.codePointAt(countryCode, 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(firstLetter)) + String(Character.toChars(secondLetter))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnAppScreen(
    viewModel: VpnViewModel,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val selectedServer by viewModel.selectedServer.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(PolishPrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Security Shield",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "SecureGate",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            letterSpacing = (-0.5).sp
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                actions = {
                    IconButton(onClick = { viewModel.loadServers() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Data")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp)
        ) {
            ConnectionHeader(
                isConnected = isConnected,
                selectedServer = selectedServer,
                onToggleConnect = {
                    if (isConnected) onDisconnectClick() else onConnectClick()
                }
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Available Servers",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            when (val s = state) {
                is VpnState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = PolishPrimary)
                    }
                }
                is VpnState.Error -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Error loading servers: ${s.message}",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                is VpnState.Success -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        items(s.servers, key = { it.ip }) { server ->
                            ServerCard(
                                server = server,
                                isSelected = selectedServer?.ip == server.ip,
                                onClick = {
                                    if (!isConnected) {
                                        viewModel.selectServer(server)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectionHeader(
    isConnected: Boolean,
    selectedServer: VpnServer?,
    onToggleConnect: () -> Unit
) {
    val statusTitle = if (isConnected) "Securely Connected" else "Ready to Secure"
    val statusDesc = if (isConnected) "Traffic is fully secured & encrypted" else "Your traffic is currently exposed"
    val statusColor = if (isConnected) PolishSuccess else PolishPrimary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Status overview container card (F0F3F8 / PolishSurfaceVariant)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PolishSurfaceVariant),
            shape = RoundedCornerShape(32.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Glow & icon container
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(
                            color = statusColor.copy(alpha = 0.12f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .background(Color.White, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Shield Guard",
                            tint = statusColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = statusTitle,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = PolishTextPrimary
                )
                Text(
                    text = statusDesc,
                    fontSize = 13.sp,
                    color = PolishTextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        // 2. Active Connect Dial (Floating circular power button)
        Box(
            modifier = Modifier
                .size(196.dp)
                .background(Color.White, CircleShape)
                .border(10.dp, PolishSurfaceVariant, CircleShape)
                .clickable(enabled = selectedServer != null, onClick = onToggleConnect)
                .testTag("connect_button"),
            contentAlignment = Alignment.Center
        ) {
            val innerBgColor = if (isConnected) PolishSuccess else PolishPrimary
            
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .background(innerBgColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = if (isConnected) "Disconnect" else "Connect",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (isConnected) "CONNECTED" else "TAP TO CONNECT",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = PolishPrimary,
                    letterSpacing = 1.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        // 3. Current Selected Server Panel (Matches the white/border look in Design HTML)
        if (selectedServer != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, PolishBorder, RoundedCornerShape(24.dp)),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(24.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Flag emoji / Image
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(PolishSurfaceVariant, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = countryCodeToEmoji(selectedServer.countryShort),
                            fontSize = 24.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ACTIVE SERVER",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = PolishPrimary,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = selectedServer.countryLong,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = PolishTextPrimary
                        )
                        Text(
                            text = "IP: ${selectedServer.ip}",
                            fontSize = 12.sp,
                            color = PolishTextTertiary
                        )
                    }
                    IconButton(onClick = onToggleConnect) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Activate",
                            tint = PolishPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ServerCard(
    server: VpnServer,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (isSelected) PolishPrimary else PolishBorder
    val cardBg = if (isSelected) PolishPrimary.copy(alpha = 0.03f) else Color.White

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .border(1.dp, borderColor, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(PolishSurfaceVariant, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = countryCodeToEmoji(server.countryShort),
                    fontSize = 24.sp
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.countryLong,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = PolishTextPrimary
                )
                Text(
                    text = server.ip,
                    style = MaterialTheme.typography.bodySmall,
                    color = PolishTextTertiary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Speed,
                        contentDescription = "Speed",
                        modifier = Modifier.size(14.dp),
                        tint = PolishSuccess
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = formatSpeed(server.speed),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PolishTextPrimary
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.SignalCellularAlt,
                        contentDescription = "Ping",
                        modifier = Modifier.size(14.dp),
                        tint = PolishTextTertiary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${server.ping} ms",
                        style = MaterialTheme.typography.bodySmall,
                        color = PolishTextSecondary
                    )
                }
            }
        }
    }
}

fun formatSpeed(bitsPerSecond: Long): String {
    val mbps = bitsPerSecond / 1_000_000.0
    return String.format("%.2f Mbps", mbps)
}
