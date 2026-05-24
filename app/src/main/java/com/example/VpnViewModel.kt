package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class VpnState {
    object Loading : VpnState()
    data class Success(val servers: List<VpnServer>) : VpnState()
    data class Error(val message: String) : VpnState()
}

class VpnViewModel : ViewModel() {
    private val repository = VpnRepository()

    private val _state = MutableStateFlow<VpnState>(VpnState.Loading)
    val state: StateFlow<VpnState> = _state.asStateFlow()
    
    private val _selectedServer = MutableStateFlow<VpnServer?>(null)
    val selectedServer: StateFlow<VpnServer?> = _selectedServer.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    init {
        loadServers()
    }

    fun loadServers() {
        viewModelScope.launch {
            _state.value = VpnState.Loading
            try {
                val servers = repository.fetchServers()
                _state.value = VpnState.Success(servers)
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

    fun setConnectionState(connected: Boolean) {
        _isConnected.value = connected
    }
}
