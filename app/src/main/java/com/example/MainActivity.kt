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
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import androidx.compose.animation.Crossfade
import com.example.ui.VpnSplashScreen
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
                var showSplash by remember { mutableStateOf(true) }
                
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(2200) // Professional cinematic duration
                    showSplash = false
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Crossfade(
                        targetState = showSplash,
                        animationSpec = tween(durationMillis = 600),
                        label = "splash_fade"
                    ) { splashActive ->
                        if (splashActive) {
                            VpnSplashScreen()
                        } else {
                            VpnAppScreen(
                                viewModel = viewModel,
                                onConnectClick = { connectVpn() },
                                onDisconnectClick = { disconnectVpn() }
                            )
                        }
                    }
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
    val searchQuery by viewModel.searchQuery.collectAsState()
    val selectedFilter by viewModel.selectedFilter.collectAsState()
    val filteredServers by viewModel.filteredServers.collectAsState()

    // Live Metrics
    val connectionTime by viewModel.connectionTime.collectAsState()
    val downloadSpeed by viewModel.downloadSpeed.collectAsState()
    val uploadSpeed by viewModel.uploadSpeed.collectAsState()
    val totalDataSecured by viewModel.totalDataSecured.collectAsState()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth > 720.dp
        
        Scaffold(
            topBar = {
                VpnTopAppBar(viewModel = viewModel)
            },
            containerColor = PolishBackground
        ) { paddingValues ->
            if (isWideScreen) {
                // Responsive Split Screen Layout
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    // Left Column: Interactive Dashboard Panel
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(start = 24.dp, end = 12.dp, bottom = 24.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Top
                    ) {
                        DashboardPanel(
                            isConnected = isConnected,
                            selectedServer = selectedServer,
                            connectionTime = connectionTime,
                            downloadSpeed = downloadSpeed,
                            uploadSpeed = uploadSpeed,
                            totalDataSecured = totalDataSecured,
                            onToggleConnect = {
                                if (isConnected) onDisconnectClick() else onConnectClick()
                            },
                            onSmartSecure = {
                                viewModel.selectSmartServer()
                                onConnectClick()
                            }
                        )
                    }

                    // Right Column: Searchable & Sortable Server Selection Suite
                    Column(
                        modifier = Modifier
                            .weight(1.2f)
                            .fillMaxHeight()
                            .padding(start = 12.dp, end = 24.dp, bottom = 24.dp)
                    ) {
                        ServerListSuite(
                            state = state,
                            filteredServers = filteredServers,
                            selectedServer = selectedServer,
                            isConnected = isConnected,
                            searchQuery = searchQuery,
                            selectedFilter = selectedFilter,
                            onSearchChange = { viewModel.setSearchQuery(it) },
                            onFilterSelect = { viewModel.setSelectedFilter(it) },
                            onServerSelect = { viewModel.selectServer(it) }
                        )
                    }
                }
            } else {
                // Compact Screen Layout: Highly intuitive single-column view
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Item 1: Status Dashboard
                    item {
                        DashboardPanel(
                            isConnected = isConnected,
                            selectedServer = selectedServer,
                            connectionTime = connectionTime,
                            downloadSpeed = downloadSpeed,
                            uploadSpeed = uploadSpeed,
                            totalDataSecured = totalDataSecured,
                            onToggleConnect = {
                                if (isConnected) onDisconnectClick() else onConnectClick()
                            },
                            onSmartSecure = {
                                viewModel.selectSmartServer()
                                onConnectClick()
                            }
                        )
                    }

                    // Item 2: Servers list header + search & filtering controls
                    item {
                        ServerListHeaderAndFilter(
                            searchQuery = searchQuery,
                            selectedFilter = selectedFilter,
                            onSearchChange = { viewModel.setSearchQuery(it) },
                            onFilterSelect = { viewModel.setSelectedFilter(it) }
                        )
                    }

                    // Item 3: Server List Body (Success/Empty/Loading/Error States)
                    when (state) {
                        is VpnState.Loading -> {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = PolishPrimary)
                                }
                            }
                        }
                        is VpnState.Error -> {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = "Error icon",
                                            tint = PolishDanger,
                                            modifier = Modifier.size(48.dp)
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = "Error loading servers: ${(state as VpnState.Error).message}",
                                            color = PolishDanger,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 14.sp
                                        )
                                    }
                                }
                            }
                        }
                        is VpnState.Success -> {
                            if (filteredServers.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                imageVector = Icons.Default.Search,
                                                contentDescription = "No locations",
                                                tint = PolishTextTertiary,
                                                modifier = Modifier.size(48.dp)
                                            )
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                text = "No locations found matching \"$searchQuery\"",
                                                color = PolishTextSecondary,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(filteredServers, key = { it.ip }) { server ->
                                    ServerCard(
                                        server = server,
                                        isSelected = selectedServer?.ip == server.ip,
                                        onClick = {
                                            if (!isConnected) {
                                                viewModel.selectServer(server)
                                            }
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DashboardPanel(
    isConnected: Boolean,
    selectedServer: VpnServer?,
    connectionTime: String,
    downloadSpeed: Double,
    uploadSpeed: Double,
    totalDataSecured: Double,
    onToggleConnect: () -> Unit,
    onSmartSecure: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Animated Header Connection State Badge
            val statusBgColor by animateColorAsState(
                targetValue = if (isConnected) PolishSuccess.copy(alpha = 0.1f) else PolishPrimary.copy(alpha = 0.08f),
                label = "statusBg"
            )
            val statusTextColor by animateColorAsState(
                targetValue = if (isConnected) PolishSuccess else PolishPrimary,
                label = "statusText"
            )

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(statusBgColor)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(statusTextColor, CircleShape)
                )
                Text(
                    text = if (isConnected) "SECURED CONNECTION" else "UNPROTECTED ONLINE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusTextColor,
                    letterSpacing = 0.8.sp
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Infinite Pulsing Wave Connected Button
            GlowPowerButton(
                isConnected = isConnected,
                isEnabled = selectedServer != null,
                onClick = onToggleConnect
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Active Country Tag & Quick Smart Connection Action
            if (selectedServer != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(PolishSurfaceVariant)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = countryCodeToEmoji(selectedServer.countryShort),
                        fontSize = 18.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = selectedServer.countryLong,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PolishTextPrimary
                    )
                    Text(
                        text = " • Ping: ${selectedServer.ping}ms",
                        fontSize = 12.sp,
                        color = PolishTextTertiary
                    )
                }
            } else {
                Button(
                    onClick = onSmartSecure,
                    colors = ButtonDefaults.buttonColors(containerColor = PolishPrimary),
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = "Smart Connect icon",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "⚡ SMART CONNECTION",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
            }

            // Real-Time Encrypted Speed Stats Display Panel (Smooth Entrance Overlay)
            AnimatedVisibility(visible = isConnected || totalDataSecured > 0.0) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(24.dp))
                    HorizontalDivider(color = PolishBorder.copy(alpha = 0.4f))
                    Spacer(modifier = Modifier.height(20.dp))

                    // Duration Card Metrics
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PolishSurfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Timer icon",
                                    tint = PolishPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "SECURE DURATION",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PolishTextTertiary,
                                    letterSpacing = 0.5.sp
                                )
                                Text(
                                    text = connectionTime,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PolishTextPrimary
                                )
                            }
                        }

                        // Encrypted Tunnel Volume Stat
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PolishPrimaryContainer.copy(alpha = 0.6f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = "Shield Guard Data",
                                    tint = PolishPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "SECURED DATA",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PolishTextTertiary,
                                    letterSpacing = 0.5.sp
                                )
                                Text(
                                    text = String.format("%.2f MB", totalDataSecured),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PolishPrimary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Download vs. Upload Fluctuating Speed Widgets
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Download Card Group
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(PolishSurfaceVariant)
                                .padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .background(Color.White, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowDownward,
                                        contentDescription = "Download signal",
                                        tint = PolishSuccess,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "DOWNLOAD",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = PolishTextTertiary
                                    )
                                    Text(
                                        text = String.format("%.1f Mbps", downloadSpeed),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PolishTextPrimary
                                    )
                                }
                            }
                        }

                        // Upload Card Group
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(PolishSurfaceVariant)
                                .padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .background(Color.White, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowUpward,
                                        contentDescription = "Upload signal",
                                        tint = PolishPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "UPLOAD",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = PolishTextTertiary
                                    )
                                    Text(
                                        text = String.format("%.1f Mbps", uploadSpeed),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PolishTextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GlowPowerButton(
    isConnected: Boolean,
    isEnabled: Boolean,
    onClick: () -> Unit
) {
    val buttonColor by animateColorAsState(
        targetValue = if (isConnected) PolishSuccess else PolishPrimary,
        animationSpec = tween(500),
        label = "btnColor"
    )

    // Breathing Radial pulse animation
    val infiniteTransition = rememberInfiniteTransition(label = "halo")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutLinearInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseScale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutLinearInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(210.dp)
    ) {
        // Glowing Halo Pulse Waves
        if (isConnected) {
            Box(
                modifier = Modifier
                    .size((150 * pulseScale).dp)
                    .background(buttonColor.copy(alpha = pulseAlpha), CircleShape)
            )
        }

        // Active Inner Connection Ring Frame
        Box(
            modifier = Modifier
                .size(175.dp)
                .background(Color.White, CircleShape)
                .border(6.dp, PolishSurfaceVariant, CircleShape)
                .clip(CircleShape)
                .clickable(enabled = isEnabled, onClick = onClick)
                .testTag("connect_button"),
            contentAlignment = Alignment.Center
        ) {
            // Tactile Power Node Core
            Box(
                modifier = Modifier
                    .size(130.dp)
                    .background(if (isEnabled) buttonColor else buttonColor.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (isConnected) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = "Shield Indicator",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isConnected) "CONNECTED" else if (isEnabled) "CONNECT" else "CHOOSE PORT",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.9f),
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerListHeaderAndFilter(
    searchQuery: String,
    selectedFilter: ServerFilter,
    onSearchChange: (String) -> Unit,
    onFilterSelect: (ServerFilter) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "CHOOSE SECURE GATE",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = PolishTextTertiary,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        // Premium Search Outfield (Responsive, Single-Line, Rounded)
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_field"),
            placeholder = { Text("Search by country or IP address...", fontSize = 14.sp) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search Icon",
                    tint = PolishTextTertiary
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear Search",
                            tint = PolishTextTertiary
                        )
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedBorderColor = PolishPrimary,
                unfocusedBorderColor = PolishBorder,
                focusedTextColor = PolishTextPrimary,
                unfocusedTextColor = PolishTextPrimary
            ),
            shape = RoundedCornerShape(20.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Horizontal Category Quick-Filter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ServerFilter.values().forEach { filter ->
                val isSelected = selectedFilter == filter
                val prefix = when (filter) {
                    ServerFilter.ALL -> "🌎"
                    ServerFilter.FASTEST -> "⚡"
                    ServerFilter.LOWEST_PING -> "📶"
                    ServerFilter.MOST_STABLE -> "🛡️"
                }
                val label = when (filter) {
                    ServerFilter.ALL -> "All Locations"
                    ServerFilter.FASTEST -> "Fastest"
                    ServerFilter.LOWEST_PING -> "Best Ping"
                    ServerFilter.MOST_STABLE -> "Most Stable"
                }

                FilterChip(
                    selected = isSelected,
                    onClick = { onFilterSelect(filter) },
                    label = { Text("$prefix $label", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    shape = RoundedCornerShape(100.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.White,
                        selectedContainerColor = PolishPrimaryContainer,
                        labelColor = PolishTextSecondary,
                        selectedLabelColor = PolishPrimary
                    ),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) PolishPrimary else PolishBorder
                    )
                )
            }
        }
    }
}

@Composable
fun ServerListSuite(
    state: VpnState,
    filteredServers: List<VpnServer>,
    selectedServer: VpnServer?,
    isConnected: Boolean,
    searchQuery: String,
    selectedFilter: ServerFilter,
    onSearchChange: (String) -> Unit,
    onFilterSelect: (ServerFilter) -> Unit,
    onServerSelect: (VpnServer) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        ServerListHeaderAndFilter(
            searchQuery = searchQuery,
            selectedFilter = selectedFilter,
            onSearchChange = onSearchChange,
            onFilterSelect = onFilterSelect
        )

        Spacer(modifier = Modifier.height(16.dp))

        when (state) {
            is VpnState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = PolishPrimary)
                }
            }
            is VpnState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Error Logo",
                            tint = PolishDanger,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Error loading servers: ${state.message}",
                            color = PolishDanger,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }
            }
            is VpnState.Success -> {
                if (filteredServers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "No locations",
                                tint = PolishTextTertiary,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "No locations found matching \"$searchQuery\"",
                                color = PolishTextSecondary,
                                fontSize = 14.sp
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredServers, key = { it.ip }) { server ->
                            ServerCard(
                                server = server,
                                isSelected = selectedServer?.ip == server.ip,
                                onClick = {
                                    if (!isConnected) {
                                        onServerSelect(server)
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
fun ServerCard(
    server: VpnServer,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) PolishPrimary else PolishBorder,
        label = "cardBorder"
    )
    val cardBg by animateColorAsState(
        targetValue = if (isSelected) PolishPrimary.copy(alpha = 0.04f) else Color.White,
        label = "cardBg"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(20.dp)
            ),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isSelected) 3.dp else 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Country flag block with custom glass layer
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(PolishSurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val emoji = countryCodeToEmoji(server.countryShort)
                if (emoji.isNotEmpty()) {
                    Text(
                        text = emoji,
                        fontSize = 24.sp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Public,
                        contentDescription = "Public Location icon",
                        tint = PolishTextTertiary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Text Info Panel Columns
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = server.countryLong,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = PolishTextPrimary
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selected Tick icon",
                            tint = PolishPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = server.ip,
                        fontSize = 12.sp,
                        color = PolishTextTertiary
                    )
                    Text(
                        text = "•",
                        fontSize = 12.sp,
                        color = PolishTextTertiary
                    )
                    Text(
                        text = if (server.operator.isNotBlank() && server.operator != "-") server.operator else "Public DNS",
                        fontSize = 11.sp,
                        color = PolishTextSecondary,
                        maxLines = 1
                    )
                }
            }

            // Stats Speed & Ping indicators
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Speed gauge metric
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = "Speed Icon logo",
                        modifier = Modifier.size(13.dp),
                        tint = PolishSuccess
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = formatSpeed(server.speed),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = PolishTextPrimary
                    )
                }

                // Ping connection delay metric with colored threshold
                val pingColor = when {
                    server.ping <= 0 -> PolishTextTertiary
                    server.ping < 30 -> PolishSuccess
                    server.ping < 110 -> Color(0xFFF2994A) // Amber Warning Orange
                    else -> PolishDanger
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.SignalCellularAlt,
                        contentDescription = "Signal Icon strength",
                        modifier = Modifier.size(13.dp),
                        tint = pingColor
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (server.ping <= 0) "n/a" else "${server.ping} ms",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = pingColor
                    )
                }
            }
        }
    }
}

fun formatSpeed(bitsPerSecond: Long): String {
    val mbps = bitsPerSecond / 1_000_000.0
    return String.format("%.1f Mbps", mbps)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnTopAppBar(viewModel: VpnViewModel) {
    CenterAlignedTopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PolishPrimary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Security Shield icon",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "Gate VPN",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.5).sp,
                    color = PolishTextPrimary
                )
            }
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
            containerColor = Color.Transparent,
            titleContentColor = PolishTextPrimary
        ),
        actions = {
            Box(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(PolishSurfaceVariant)
                    .clickable { viewModel.loadServers() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh Server List icon",
                    tint = PolishPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    )
}
