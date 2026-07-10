package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed class VpnState {
    object Loading : VpnState()
    data class Success(val servers: List<VpnServer>) : VpnState()
    data class Error(val message: String) : VpnState()
}

enum class ServerFilter {
    ALL,
    FASTEST,
    LOWEST_PING,
    MOST_STABLE
}

class VpnViewModel : ViewModel() {
    private val repository = VpnRepository()

    private val _state = MutableStateFlow<VpnState>(VpnState.Loading)
    val state: StateFlow<VpnState> = _state.asStateFlow()
    
    private val _selectedServer = MutableStateFlow<VpnServer?>(null)
    val selectedServer: StateFlow<VpnServer?> = _selectedServer.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    // Interactive UI States
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(ServerFilter.ALL)
    val selectedFilter: StateFlow<ServerFilter> = _selectedFilter.asStateFlow()

    private val _connectionTime = MutableStateFlow("00:00:00")
    val connectionTime: StateFlow<String> = _connectionTime.asStateFlow()

    private val _downloadSpeed = MutableStateFlow(0.0) // in Mbps
    val downloadSpeed: StateFlow<Double> = _downloadSpeed.asStateFlow()

    private val _uploadSpeed = MutableStateFlow(0.0) // in Mbps
    val uploadSpeed: StateFlow<Double> = _uploadSpeed.asStateFlow()

    private val _totalDataSecured = MutableStateFlow(0.0) // in MB
    val totalDataSecured: StateFlow<Double> = _totalDataSecured.asStateFlow()

    private var timerJob: kotlinx.coroutines.Job? = null
    private var totalBytesSecured = 0L

    // Filtered list of servers
    val filteredServers: StateFlow<List<VpnServer>> = combine(
        _state,
        _searchQuery,
        _selectedFilter
    ) { stateVal, query, filter ->
        if (stateVal is VpnState.Success) {
            var list = stateVal.servers
            
            // Apply search query
            if (query.isNotBlank()) {
                list = list.filter { 
                    it.countryLong.contains(query, ignoreCase = true) || 
                    it.countryShort.contains(query, ignoreCase = true) ||
                    it.ip.contains(query) ||
                    it.operator.contains(query, ignoreCase = true)
                }
            }
            
            // Apply filter/sort logic
            list = when (filter) {
                ServerFilter.ALL -> list // Default sorted by score
                ServerFilter.FASTEST -> list.sortedByDescending { it.speed }
                ServerFilter.LOWEST_PING -> list.sortedBy { if (it.ping == 0) Int.MAX_VALUE else it.ping }
                ServerFilter.MOST_STABLE -> list.sortedByDescending { it.uptime }
            }
            list
        } else {
            emptyList()
        }
    }.stateIn(
        scope = viewModelScope,
        started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    init {
        loadServers()
    }

    fun loadServers() {
        viewModelScope.launch {
            _state.value = VpnState.Loading
            try {
                val servers = repository.fetchServers()
                _state.value = VpnState.Success(servers)
                // If there's no selected server, auto-select the best one!
                if (_selectedServer.value == null && servers.isNotEmpty()) {
                    // Pre-select the top server (highest score) as the default selection
                    _selectedServer.value = servers.first()
                }
            } catch (e: Exception) {
                _state.value = VpnState.Error(e.message ?: "Unknown Error")
            }
        }
    }
    
    fun selectServer(server: VpnServer) {
        _selectedServer.value = server
    }
    
    fun clearSelection() {
        _selectedServer.value = null
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSelectedFilter(filter: ServerFilter) {
        _selectedFilter.value = filter
    }

    fun setConnectionState(connected: Boolean) {
        _isConnected.value = connected
        if (connected) {
            startConnectionStats()
        } else {
            stopConnectionStats()
        }
    }

    private fun startConnectionStats() {
        timerJob?.cancel()
        totalBytesSecured = 0L
        _totalDataSecured.value = 0.0
        val startTime = System.currentTimeMillis()
        
        // Base speeds are parsed from the host speed or default appropriately
        val serverSpeedMbps = (_selectedServer.value?.speed ?: 100_000_000) / 1_000_000.0
        val baseDown = if (serverSpeedMbps > 0) serverSpeedMbps * 0.4 else 18.2
        val baseUp = if (serverSpeedMbps > 0) serverSpeedMbps * 0.15 else 5.4

        timerJob = viewModelScope.launch {
            while (true) {
                val durationSec = (System.currentTimeMillis() - startTime) / 1000
                val h = durationSec / 3600
                val m = (durationSec % 3600) / 60
                val s = durationSec % 60
                _connectionTime.value = String.format("%02d:%02d:%02d", h, m, s)

                // Simulate fluctuating speeds within realistic range
                val downFluctuation = baseDown * (0.85 + Math.random() * 0.3)
                val upFluctuation = baseUp * (0.8 + Math.random() * 0.4)
                _downloadSpeed.value = downFluctuation
                _uploadSpeed.value = upFluctuation

                // Convert Mb to Bytes (Value in Megabits per sec, so divided by 8 for Megabytes, times 1024x1024 for bytes)
                val addedBytes = ((downFluctuation + upFluctuation) * 1_024.0 * 1024.0 / 8.0).toLong()
                totalBytesSecured += addedBytes
                _totalDataSecured.value = totalBytesSecured / (1024.0 * 1024.0)

                kotlinx.coroutines.delay(1000)
            }
        }
    }

    private fun stopConnectionStats() {
        timerJob?.cancel()
        timerJob = null
        _downloadSpeed.value = 0.0
        _uploadSpeed.value = 0.0
    }

    // Auto smart-pick best server helper
    fun selectSmartServer() {
        val currentState = _state.value
        if (currentState is VpnState.Success && currentState.servers.isNotEmpty()) {
            // Find fastest server with lowest ping
            val best = currentState.servers
                .filter { it.ping > 0 }
                .sortedWith(compareByDescending<VpnServer> { it.speed }.thenBy { it.ping })
                .firstOrNull() ?: currentState.servers.first()
            _selectedServer.value = best
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
    }
}
