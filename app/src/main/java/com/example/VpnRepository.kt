package com.example

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class VpnRepository {
    private val client = OkHttpClient()

    suspend fun fetchServers(): List<VpnServer> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://www.vpngate.net/api/iphone/")
            .build()
            
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) throw IOException("Unexpected code $response")
        
        val csv = response.body?.string() ?: throw IOException("Empty response body")
        parseCsv(csv)
    }

    private fun parseCsv(csvData: String): List<VpnServer> {
        val servers = mutableListOf<VpnServer>()
        val lines = csvData.lines()
        
        for (i in 2 until lines.size) { // Skip first two lines (*vpn_servers and header)
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("*")) continue
            if (line.startsWith("#")) continue
            
            val columns = line.split(",")
            if (columns.size >= 15) {
                try {
                    servers.add(
                        VpnServer(
                            hostName = columns[0],
                            ip = columns[1],
                            score = columns[2].toIntOrNull() ?: 0,
                            ping = columns[3].toIntOrNull() ?: 0,
                            speed = columns[4].toLongOrNull() ?: 0L,
                            countryLong = columns[5],
                            countryShort = columns[6],
                            numVpnSessions = columns[7].toIntOrNull() ?: 0,
                            uptime = columns[8].toLongOrNull() ?: 0L,
                            totalUsers = columns[9].toLongOrNull() ?: 0L,
                            totalTraffic = columns[10].toLongOrNull() ?: 0L,
                            logType = columns[11],
                            operator = columns[12],
                            message = columns[13],
                            openVpnConfigDataBase64 = columns[14]
                        )
                    )
                } catch (e: Exception) {
                    // Skip malformed lines
                }
            }
        }
        // Return sorted by score descending
        return servers.sortedByDescending { it.score }
    }
}
