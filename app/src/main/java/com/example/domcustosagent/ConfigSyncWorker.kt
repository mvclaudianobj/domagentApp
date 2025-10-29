package com.example.domcustosagent

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import android.content.Intent
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class ConfigSyncWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {

    private val TAG = "ConfigSyncWorker"
    private val PREFS_NAME = "DomCustosAgent_Permanent"
    private val AGENT_TOKEN_KEY = "agent_token"
    private val BLOCKED_APPS_KEY = "blocked_apps"
    private val BLOCKED_SITES_KEY = "blocked_sites"

    companion object {
        private const val CONNECT_TIMEOUT = 30L
        private const val READ_TIMEOUT = 30L
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "🔄 Iniciando sincronização de configurações")
        return syncConfigurations()
    }

    private suspend fun syncConfigurations(): Result {
        val agentToken = getAgentToken()
        if (agentToken.isNullOrEmpty()) {
            Log.e(TAG, "❌ Token do agente não encontrado. Pulando sincronização de configurações.")
            return Result.success() // ✅ NÃO FALHA, APENAS PULA CONFIG
        }

        var connection: HttpURLConnection? = null
        return try {
            val url = URL("https://domcustos.com.br/api/agent/config")
            connection = url.openConnection() as HttpURLConnection
            connection.apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $agentToken")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "DomCustosAgent/1.0.0")
                connectTimeout = TimeUnit.SECONDS.toMillis(CONNECT_TIMEOUT).toInt()
                readTimeout = TimeUnit.SECONDS.toMillis(READ_TIMEOUT).toInt()
                useCaches = false
            }

            val responseCode = connection.responseCode
            Log.d(TAG, "📡 Código de resposta da API de configuração: $responseCode")

            when (responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val responseBody = connection.inputStream.bufferedReader().use { it.readText() }
                    Log.d(TAG, "✅ Resposta da API recebida: ${responseBody.take(200)}...")

                    val configResponse = parseConfigResponse(responseBody)
                    if (configResponse != null && configResponse.status == "success") {
                        updateBlockLists(configResponse.config.block_apps, configResponse.config.block_sites)
                        Log.d(TAG, "✅ Sincronização de configuração concluída")
                        Result.success()
                    } else {
                        Log.e(TAG, "❌ Resposta da API inválida ou não é sucesso")
                        Result.success() // ✅ NÃO FALHA, APENAS REGISTRA ERRO
                    }
                }
                HttpURLConnection.HTTP_UNAUTHORIZED -> {
                    Log.e(TAG, "❌ Token inválido ou expirado")
                    Result.success() // ✅ NÃO FALHA PARA EVITAR PARADA DO WORKER
                }
                else -> {
                    Log.e(TAG, "❌ Falha na sincronização. Código: $responseCode")
                    Result.success() // ✅ NÃO FALHA, TENTA NOVAMENTE NA PRÓXIMA VEZ
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "❌ Erro durante a sincronização de configuração", e)
            Result.success() // ✅ NÃO FALHA, TENTA NOVAMENTE NA PRÓXIMA VEZ
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseConfigResponse(json: String): ConfigResponse? {
        return try {
            Gson().fromJson(json, ConfigResponse::class.java)
        } catch (e: JsonSyntaxException) {
            Log.e(TAG, "❌ Erro no parsing do JSON: ${e.message}")
            null
        } catch (e: Exception) {
            Log.e(TAG, "❌ Erro inesperado no parsing: ${e.message}")
            null
        }
    }

    private fun getAgentToken(): String? {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(AGENT_TOKEN_KEY, null)
    }

    private fun updateBlockLists(blockedApps: List<String>?, blockedSites: List<String>?) {
        val safeApps = blockedApps ?: emptyList()
        val safeSites = blockedSites ?: emptyList()

        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        with(prefs.edit()) {
            putStringSet(BLOCKED_APPS_KEY, safeApps.toSet())
            putStringSet(BLOCKED_SITES_KEY, safeSites.toSet())
            apply()
        }
        Log.d(TAG, "📋 Listas de bloqueio atualizadas. Apps: ${safeApps.size}, Sites: ${safeSites.size}")

        // ✅ ENVIA BROADCAST PARA ATUALIZAR O SERVIÇO DE ACESSIBILIDADE
        try {
            val intent = Intent(BlockerAccessibilityService.ACTION_CONFIG_UPDATED).apply {
                setPackage(applicationContext.packageName)
            }
            applicationContext.sendBroadcast(intent)
            Log.d(TAG, "📢 Broadcast enviado para atualizar acessibilidade")
        } catch (e: Exception) {
            Log.e(TAG, "❌ Erro ao enviar broadcast: ${e.message}")
        }
    }
}

// Data classes mantidas iguais
data class ConfigResponse(val status: String, val message: String, val config: Config)
data class Config(val block_sites: List<String>, val block_apps: List<String>, val schedule: Schedule)
data class Schedule(val active: Boolean, val start_time: String, val end_time: String)