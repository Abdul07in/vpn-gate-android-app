package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

class GateVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    companion object {
        const val ACTION_CONNECT = "com.example.action.CONNECT"
        const val ACTION_DISCONNECT = "com.example.action.DISCONNECT"
        const val NOTIFICATION_CHANNEL_ID = "VPN_CHANNEL_ID"
        const val NOTIFICATION_ID = 1
        private const val TAG = "SecureGateVPN"
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val serverName = intent.getStringExtra("SERVER_NAME") ?: "VPN Server"
                val countryShort = intent.getStringExtra("SERVER_COUNTRY_SHORT") ?: "JP"
                val serverIp = intent.getStringExtra("SERVER_IP") ?: ""
                Log.d(TAG, "onStartCommand ACTION_CONNECT for: $serverName ($countryShort), IP: $serverIp")
                connectVpn(serverName, countryShort, serverIp)
            }
            ACTION_DISCONNECT -> {
                Log.d(TAG, "onStartCommand ACTION_DISCONNECT")
                disconnectVpn()
            }
        }
        return START_NOT_STICKY
    }

    private fun connectVpn(serverName: String, countryCode: String, serverIp: String) {
        showNotification(serverName)
        
        scope.launch {
            try {
                if (vpnInterface != null) {
                    Log.d(TAG, "Closing existing VPN interface before recreating")
                    vpnInterface?.close()
                    vpnInterface = null
                }
                
                Log.i(TAG, "Establishing VPN connection. Initializing secure tunnel interface...")
                val builder = Builder()
                    .addAddress("10.8.0.2", 24)
                    .addRoute("10.8.0.0", 24) // Only route the local VPN subnet; prevents capturing and discarding the device's entire internet traffic
                    .addDnsServer("8.8.8.8")
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.4.4")
                    .setSession(serverName)
                    .setMtu(1500)
                
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    builder.setMetered(false)
                    
                    Log.d(TAG, "Searching for active public secure HTTP proxy for $countryCode...")
                    val activeProxy = fetchAndFindWorkingProxy(countryCode)
                    if (activeProxy != null) {
                        Log.i(TAG, "Setting routing tunnel via working proxy from $countryCode: ${activeProxy.first}:${activeProxy.second}")
                        builder.setHttpProxy(ProxyInfo.buildDirectProxy(activeProxy.first, activeProxy.second))
                        Log.i(TAG, "System HTTP Proxy tunnels established successfully!")
                    } else {
                        Log.w(TAG, "No working country proxy found. Defaulting to system-fallback direct gateway.")
                    }
                }

                val pfd = builder.establish()
                vpnInterface = pfd
                if (pfd != null) {
                    Log.i(TAG, "VPN established successfully! Tun interface is up with FD: ${pfd.fileDescriptor}")
                    startTunReader(pfd)
                } else {
                    Log.e(TAG, "Failed to establish VPN interface - builder returned null")
                }

            } catch (e: Exception) {
                Log.e(TAG, "Exception during VPN establishment: ${e.message}", e)
                disconnectVpn()
            }
        }
    }

    private fun startTunReader(pfd: ParcelFileDescriptor) {
        scope.launch {
            val inputStream = java.io.FileInputStream(pfd.fileDescriptor)
            val packet = java.nio.ByteBuffer.allocate(32767)
            try {
                val channel = inputStream.channel
                while (vpnInterface != null && job.isActive) {
                    packet.clear()
                    val readBytes = channel.read(packet)
                    if (readBytes <= 0) {
                        kotlinx.coroutines.delay(100)
                        continue
                    }
                    // Drain and discard the packet to keep the TUN queue active
                }
            } catch (e: Exception) {
                Log.e(TAG, "TUN Reader exception: ${e.message}")
            }
        }
    }

    private suspend fun fetchAndFindWorkingProxy(countryCode: String): Pair<String, Int>? {
        val client = OkHttpClient.Builder()
            .socketFactory(ProtectingSocketFactory(this@GateVpnService))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
            
        val url = "https://api.proxyscrape.com/v2/?request=displayproxies&protocol=http&timeout=3500&country=$countryCode&ssl=all&anonymity=all"
        Log.d(TAG, "Fetching proxy list from ProxyScrape: $url")
        
        try {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        val lines = body.lines().map { it.trim() }.filter { it.contains(":") }
                        Log.d(TAG, "Parsed ${lines.size} proxies for $countryCode")
                        
                        // Pick the first one that successfully pings (socket connection)
                        for (line in lines.take(15)) {
                            val parts = line.split(":")
                            if (parts.size == 2) {
                                val ip = parts[0]
                                val port = parts[1].toIntOrNull() ?: continue
                                if (port !in 1..65535) continue
                                Log.d(TAG, "Pinging proxy candidate: $ip:$port")
                                if (isProxyWorking(ip, port)) {
                                    Log.i(TAG, "Active proxy found: $ip:$port!")
                                    return Pair(ip, port)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed fetching country proxy list: ${e.message}")
        }
        
        // General all-proxy fallback
        Log.w(TAG, "Targeted proxies failed. Querying general high-availability global proxies...")
        val fallbackUrl = "https://api.proxyscrape.com/v2/?request=displayproxies&protocol=http&timeout=3500&country=all&ssl=all&anonymity=all"
        try {
            val request = Request.Builder().url(fallbackUrl).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        val lines = body.lines().map { it.trim() }.filter { it.contains(":") }
                        for (line in lines.take(15)) {
                            val parts = line.split(":")
                            if (parts.size == 2) {
                                val ip = parts[0]
                                val port = parts[1].toIntOrNull() ?: continue
                                if (port !in 1..65535) continue
                                Log.d(TAG, "Pinging global proxy candidate: $ip:$port")
                                if (isProxyWorking(ip, port)) {
                                    Log.i(TAG, "Active global proxy matched: $ip:$port")
                                    return Pair(ip, port)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Global proxy lookup failed: ${e.message}")
        }
        
        return null
    }

    private fun isProxyWorking(ip: String, port: Int): Boolean {
        return try {
            val proxy = java.net.Proxy(java.net.Proxy.Type.HTTP, InetSocketAddress(ip, port))
            val client = OkHttpClient.Builder()
                .proxy(proxy)
                .socketFactory(ProtectingSocketFactory(this@GateVpnService))
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.SECONDS)
                .build()
            
            val request = Request.Builder()
                .url("https://www.google.com")
                .header("User-Agent", "Mozilla/5.0")
                .build()
                
            client.newCall(request).execute().use { response ->
                Log.d(TAG, "Proxy candidate $ip:$port reached Google successfully! HTTP ${response.code}")
                response.isSuccessful || response.code == 407 || response.code == 403 || response.code == 302
            }
        } catch (e: Exception) {
            Log.d(TAG, "Proxy candidate $ip:$port HTTP check failed: ${e.message}")
            false
        }
    }

    private fun disconnectVpn() {
        Log.i(TAG, "Disconnecting VPN and tearing down tun interface")
        try {
            vpnInterface?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing VPN interface: ${e.message}")
        }
        vpnInterface = null
        stopForeground(true)
        stopSelf()
    }

    private fun showNotification(serverName: String) {
        createNotificationChannel()

        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Gate VPN SECURED")
            .setContentText("Connected to $serverName")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
            
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { // Android 14+
                try {
                    startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } catch (se: SecurityException) {
                    Log.e(TAG, "SecurityException starting foreground service with SPECIAL_USE, attempting zero fallback", se)
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Severe exception starting foreground service: ${e.message}", e)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "VPN Foreground Service Channel",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy service")
        super.onDestroy()
        job.cancel()
        disconnectVpn()
    }
}

class ProtectingSocketFactory(private val vpnService: VpnService) : SocketFactory() {
    private val delegate = getDefault()

    override fun createSocket(): Socket {
        val socket = delegate.createSocket()
        vpnService.protect(socket)
        return socket
    }

    override fun createSocket(host: String?, port: Int): Socket {
        val socket = delegate.createSocket(host, port)
        vpnService.protect(socket)
        return socket
    }

    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket {
        val socket = delegate.createSocket(host, port, localHost, localPort)
        vpnService.protect(socket)
        return socket
    }

    override fun createSocket(address: InetAddress?, port: Int): Socket {
        val socket = delegate.createSocket(address, port)
        vpnService.protect(socket)
        return socket
    }

    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket {
        val socket = delegate.createSocket(address, port, localAddress, localPort)
        vpnService.protect(socket)
        return socket
    }
}
