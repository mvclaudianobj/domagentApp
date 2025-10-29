package com.example.domcustosagent

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object NetworkUtils {
    
    private const val TAG = "NetworkUtils"
    
    // ✅ FUNÇÃO ÚNICA para verificar rede
    fun isNetworkAvailable(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = connectivityManager.activeNetwork ?: return false
            val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            val networkInfo = connectivityManager.activeNetworkInfo
            networkInfo != null && networkInfo.isConnected
        }
    }
    
    // ✅ FUNÇÃO ÚNICA para enviar heartbeat
    suspend fun sendHeartbeat(agentId: String): Boolean {
        return try {
            val url = URL("https://domcustos.com.br/api/agent/heartbeat/$agentId")
            val connection = withContext(Dispatchers.IO) {
                url.openConnection() as HttpURLConnection
            }
            
            connection.apply {
                requestMethod = "POST"
                setRequestProperty("User-Agent", "DomCustosAgent/1.0.0")
                connectTimeout = 10000
                readTimeout = 10000
                useCaches = false
            }

            val responseCode = connection.responseCode
            val success = responseCode == HttpURLConnection.HTTP_OK
            
            if (success) {
                Log.d(TAG, "💓✅ Heartbeat enviado com sucesso para: ${agentId.take(10)}...")
            } else {
                Log.w(TAG, "💓⚠️ Heartbeat falhou: $responseCode")
            }
            
            connection.disconnect()
            success
            
        } catch (e: Exception) {
            Log.e(TAG, "💓❌ Erro no heartbeat: ${e.message}")
            false
        }
    }
    
    // ✅ FUNÇÃO ÚNICA para ativar agente
    suspend fun activateAgent(activationCode: String, agentId: String): Pair<Boolean, String?> {
        return try {
            val data = """
                {
                    "activation_code": "$activationCode",
                    "agent_id": "$agentId",
                    "os_type": "android",
                    "version": "1.0.0"
                }
            """.trimIndent()

            val url = URL("https://domcustos.com.br/api/agent/activate")
            val connection = withContext(Dispatchers.IO) {
                url.openConnection() as HttpURLConnection
            }
            
            connection.apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("User-Agent", "DomCustosAgent/1.0.0")
                connectTimeout = 30000
                readTimeout = 30000
                doOutput = true
                doInput = true
            }

            val outputStream = connection.outputStream
            outputStream.write(data.toByteArray(Charsets.UTF_8))
            outputStream.flush()
            outputStream.close()

            val responseCode = connection.responseCode
            
            if (responseCode == HttpURLConnection.HTTP_OK) {
                val responseBody = connection.inputStream.bufferedReader().use { it.readText() }
                val jsonResponse = org.json.JSONObject(responseBody)
                val agentToken = jsonResponse.optString("agent_token")
                
                Log.d(TAG, "✅ Ativação bem-sucedida - AgentID: ${agentId.take(10)}...")
                Pair(true, agentToken)
            } else {
                Log.w(TAG, "❌ Ativação falhou: $responseCode")
                Pair(false, null)
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "❌ Erro na ativação: ${e.message}")
            Pair(false, null)
        }
    }
}
