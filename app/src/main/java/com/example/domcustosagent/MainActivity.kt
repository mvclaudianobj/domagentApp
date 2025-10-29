package com.example.domcustosagent

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.admin.DevicePolicyManager
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.domcustosagent.databinding.ActivityMainBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val PREFS_NAME = "DomCustosAgent_Permanent"
    private val AGENT_TOKEN_KEY = "agent_token"
    private val ACTIVATION_CODE_KEY = "activation_code"
    private val IS_ACTIVATED_KEY = "is_activated"
    private val AGENT_ID_KEY = "agent_id"

    private lateinit var devicePolicyManager: DevicePolicyManager
    private lateinit var adminComponent: ComponentName

    private var isActivated = false
    private var showInput = false

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Log.d("MainActivity", "🚀 APP INICIANDO...")

            super.onCreate(savedInstanceState)
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)

            devicePolicyManager = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            adminComponent = ComponentName(this, AdminReceiver::class.java)

            // ✅ INICIA O SERVIÇO AO ABRIR O APP
            startBackgroundService()

            // Teste de rede inicial
            if (isNetworkAvailable()) {
                binding.statusText.text = "📶 Conectado - Pronto para ativar"
            } else {
                binding.statusText.text = "❌ Sem conexão de rede"
                showToast("Conecte-se à internet para ativar")
            }

            // ✅ VERIFICA SE JÁ ESTÁ ATIVADO NO CACHE
            checkActivationStatus()

            setupButtons()

            // ✅ DEBUG - Verificar dados salvos
            debugStorageStatus()

            testServiceSafely()

        } catch (e: Exception) {
            Log.e("MainActivity", "💥 CRASH NO APP: ${e.message}", e)
            throw e // Re-lança para ver o stacktrace completo
        }

    }

    private fun startBackgroundService() {
        try {
            Log.d("MainActivity", "🚀 Iniciando serviço de background...")
            BackgroundHeartbeatService.startService(this)

            // Verifica se está rodando após 2 segundos
            lifecycleScope.launch {
                delay(2000)
                checkIfServiceIsRunning()
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "❌ Erro ao iniciar serviço: ${e.message}")
        }
    }

    private fun checkIfServiceIsRunning() {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val runningServices = manager.getRunningServices(Integer.MAX_VALUE)

        val isRunning = runningServices.any {
            it.service.className == BackgroundHeartbeatService::class.java.name
        }

        Log.d("MainActivity", "📊 Serviço está rodando: $isRunning")
    }

    override fun onDestroy() {
        // ❌ NÃO para o serviço aqui - ele deve continuar rodando
        super.onDestroy()
    }

    private fun checkActivationStatus() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isActivated = prefs.getBoolean(IS_ACTIVATED_KEY, false)

        if (isActivated) {
            val savedCode = prefs.getString(ACTIVATION_CODE_KEY, null)
            val savedAgentId = prefs.getString(AGENT_ID_KEY, null)

            binding.activationCodeInput.visibility = View.GONE
            binding.activateButton.text = "REATIVAR AGENTE"

            // ✅ SÓ PRECISA DO CÓDIGO DE ATIVAÇÃO
            if (!savedCode.isNullOrEmpty()) {
                binding.statusText.text = "✅ Agente ativado - Código: ${savedCode.take(8)}..."
                Log.d("Activation", "🔍 Agente já ativado - Código: ${savedCode.take(8)}...")

                // Se tiver agentID, envia heartbeat
                if (!savedAgentId.isNullOrEmpty()) {
                    lifecycleScope.launch {
                        NetworkUtils.sendHeartbeat(savedAgentId)
                    }
                } else {
                    Log.w("Activation", "⚠️ AgentID não encontrado, apenas código de ativação")
                }
            } else {
                // Dados corrompidos - reset
                Log.e("Activation", "❌ Código de ativação vazio após reboot")
                clearActivationData()
                binding.statusText.text = "⚠️ Dados incompletos - Reative o agente"
            }
        } else {
            binding.activationCodeInput.visibility = View.VISIBLE
            binding.activateButton.text = "ATIVAR AGENTE"
            binding.statusText.text = "⏳ Aguardando ativação"
        }
    }

    private fun testServiceSafely() {
        try {
            Log.d("MainActivity", "🔧 Testando serviço...")

            // Teste básico do serviço
            val intent = Intent(this, BackgroundHeartbeatService::class.java)
            startService(intent)

            Log.d("MainActivity", "✅ Serviço iniciado com sucesso")

        } catch (e: Exception) {
            Log.e("MainActivity", "💥 ERRO no serviço: ${e.message}", e)
            showToast("Erro no serviço: ${e.message}")
        }
    }

    private fun setupButtons() {
        // ✅ BOTÃO PRINCIPAL INTELIGENTE
        binding.activateButton.setOnClickListener {
            if (isActivated && !showInput) {
                // Modo reativação - mostra input
                showInput = true
                binding.activationCodeInput.visibility = View.VISIBLE
                binding.activationCodeInput.setText("") // Limpa campo
                binding.activateButton.text = "CONFIRMAR REATIVAÇÃO"
                binding.statusText.text = "📝 Digite o novo código de ativação"
                return@setOnClickListener
            }

            val code = binding.activationCodeInput.text.toString().trim()

            if (code.isEmpty()) {
                showToast("Digite o código de ativação")
                return@setOnClickListener
            }

            if (code.length < 4) {
                showToast("Código muito curto")
                return@setOnClickListener
            }

            // Inicia ativação
            activateAgent(code)
        }

        // Botões extras
        binding.configureDNSButton.setOnClickListener {
            if (isRooted()) {
                setDNS("95.217.137.145")
                showToast("DNS configurado")
            } else {
                showToast("Dispositivo não está rootado")
            }
        }

        binding.accessibilityButton.setOnClickListener {
            requestAccessibilityPermission()
        }

        binding.blockAppButton.setOnClickListener {
            if (devicePolicyManager.isAdminActive(adminComponent) && isAccessibilityServiceEnabled()) {
                showToast("Serviço de bloqueio ativo")
            } else {
                requestAdminPermission()
                requestAccessibilityPermission()
            }
        }
    }

    // ✅ SALVAR DE FORMA PERSISTENTE
    private fun saveActivationData(code: String, agentId: String, token: String) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putString(ACTIVATION_CODE_KEY, code)
            putString(AGENT_ID_KEY, agentId)
            putString(AGENT_TOKEN_KEY, token)
            putBoolean(IS_ACTIVATED_KEY, true)
            apply()
        }
        Log.d("Storage", "✅ Dados salvos - AgentID: ${agentId.take(8)}..., Code: ${code.take(8)}...")
    }

    // ✅ LIMPAR DADOS (apenas se necessário)
    private fun clearActivationData() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        Log.d("Storage", "🗑️ Todos os dados de ativação foram removidos")
    }

    private fun isNetworkAvailable(): Boolean {
        val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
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

    private fun activateAgent(activationCode: String) {
        binding.activateButton.isEnabled = false
        binding.statusText.text = "🔄 Ativando agente..."

        val agentID = "android_" + System.currentTimeMillis()

        val data = """
            {
                "activation_code": "$activationCode",
                "agent_id": "$agentID",
                "os_type": "android",
                "version": "1.0.0"
            }
        """.trimIndent()

        applicationScope.launch {
            try {
                val url = URL("https://domcustos.com.br/api/agent/activate")
                val connection = url.openConnection() as HttpURLConnection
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
                    val jsonResponse = JSONObject(responseBody)

                    val agentToken = jsonResponse.optString("agent_token")
                    val message = jsonResponse.optString("message")

                    // ✅ VERIFICAÇÃO SIMPLES - só precisa de sucesso HTTP 200
                    val activationSuccess = responseCode == HttpURLConnection.HTTP_OK

                    if (activationSuccess) {
                        // ✅ SALVA AGENT ID TAMBÉM (usado no heartbeat)
                        saveActivationData(activationCode, agentID, agentToken)
                        scheduleConfigSync()

                        // ✅ VERIFICAÇÃO DE SALVAMENTO
                        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        val savedAgentId = prefs.getString(AGENT_ID_KEY, null)
                        Log.d("Activation", "🔍 AgentID salvo no SharedPreferences: $savedAgentId")

                        runOnUiThread {
                            isActivated = true
                            showInput = false
                            binding.activationCodeInput.visibility = View.GONE
                            binding.activateButton.text = "REATIVAR AGENTE"
                            binding.activateButton.isEnabled = true
                            binding.statusText.text = "✅ Agente ativado com sucesso!"
                            showToast("Ativado! Sincronizando configurações...")
                        }
                    } else {
                        runOnUiThread {
                            binding.activateButton.isEnabled = true
                            val errorMsg = message.ifEmpty { "Token não recebido do servidor" }
                            binding.statusText.text = "❌ Falha: $errorMsg"
                            showToast("Falha: $errorMsg")

                            Log.e("Activation", "❌ Falha na ativação: $errorMsg")
                        }
                    }
                } else {
                    val errorBody = try {
                        connection.errorStream.bufferedReader().use { it.readText() }
                    } catch (e: Exception) {
                        "Sem detalhes do erro"
                    }

                    runOnUiThread {
                        binding.activateButton.isEnabled = true
                        binding.statusText.text = "❌ Erro HTTP: $responseCode"
                        showToast("Erro do servidor: $responseCode")

                        Log.e("Activation", "❌ HTTP $responseCode - Response: $errorBody")
                    }
                }

                connection.disconnect()
            } catch (e: Exception) {
                runOnUiThread {
                    binding.activateButton.isEnabled = true
                    binding.statusText.text = "❌ Erro: ${e.message}"
                    showToast("Erro de conexão")
                }
            }
        }
    }

    private fun debugStorageStatus() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isActivated = prefs.getBoolean(IS_ACTIVATED_KEY, false)
        val savedCode = prefs.getString(ACTIVATION_CODE_KEY, "null")
        val savedToken = prefs.getString(AGENT_TOKEN_KEY, "null")

        Log.d("StorageDebug", "=== STATUS ARMAZENAMENTO ===")
        Log.d("StorageDebug", "Ativado: $isActivated")
        Log.d("StorageDebug", "Código: ${savedCode?.take(8)}...")
        Log.d("StorageDebug", "AgentID: ${prefs.getString(AGENT_ID_KEY, "NULO")}")
        Log.d("StorageDebug", "Token: ${savedToken?.take(10)}...")
        Log.d("StorageDebug", "===========================")
    }

    private fun scheduleConfigSync() {
        val syncRequest = PeriodicWorkRequestBuilder<ConfigSyncWorker>(
            30, TimeUnit.MINUTES // ✅ Aumentado para 30 minutos
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()

        WorkManager.getInstance(applicationContext).apply {
            cancelUniqueWork("config_sync")
            enqueueUniquePeriodicWork(
                "config_sync",
                ExistingPeriodicWorkPolicy.KEEP,
                syncRequest
            )
        }

        Log.d("MainActivity", "⚙️ Sincronização de configuração agendada a cada 30 minutos")
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun requestAdminPermission() {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Precisamos de permissão para bloquear apps")
        }
        startActivity(intent)
    }

    private fun blockApp(packageName: String) {
        showToast("Bloqueio de $packageName será gerenciado pelo Serviço de Acessibilidade.")
    }

    private fun setDNS(dnsIP: String) {
        showToast("DNS configurado para $dnsIP")
    }

    private fun isRooted(): Boolean {
        return false
    }

    private fun requestAccessibilityPermission() {
        if (!isAccessibilityServiceEnabled()) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
            showToast("Ative o serviço de acessibilidade para o DomCustosAgent.")
        } else {
            showToast("Serviço de acessibilidade já está ativo.")
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedServiceName = packageName + "/" + BlockerAccessibilityService::class.java.canonicalName
        val settingValue = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return settingValue?.split(':')?.any { it.contains(expectedServiceName) } == true
    }
}