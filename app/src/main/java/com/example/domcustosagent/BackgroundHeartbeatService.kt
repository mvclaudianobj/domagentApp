package com.example.domcustosagent

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.net.HttpURLConnection
import java.net.URL

class BackgroundHeartbeatService : Service() {
    private val TAG = "BackgroundHeartbeat"
    private val PREFS_NAME = "DomCustosAgent_Permanent"
    private val AGENT_ID_KEY = "agent_id"
    
    private val NOTIFICATION_ID = 1
    private val CHANNEL_ID = "heartbeat_service_channel"
    
    private var serviceJob: Job? = null
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "🟢 Serviço de background criado")
        
        try {
            startForegroundService()
            startHeartbeatLoop()
        } catch (e: Exception) {
            Log.e(TAG, "❌ Erro no onCreate do serviço: ${e.message}", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "🟢 Serviço iniciado com comando")
        return START_STICKY
    }

    override fun onDestroy() {
        Log.d(TAG, "🔴 Serviço sendo destruído")
        serviceJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundService() {
        try {
            createNotificationChannel()
            
            val notificationIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                this, 0, notificationIntent, 
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // ✅ USE UM ÍCONE VÁLIDO - mude para o padrão se necessário
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("DomCustos Agent")
                .setContentText("Monitorando dispositivo")
                .setSmallIcon(android.R.drawable.ic_dialog_info) // ✅ ÍCONE SEGURO
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .build()

            startForeground(NOTIFICATION_ID, notification)
            Log.d(TAG, "📲 Serviço em foreground iniciado")
        } catch (e: Exception) {
            Log.e(TAG, "❌ Erro ao iniciar foreground: ${e.message}", e)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Serviço do Agente",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Serviço de monitoramento"
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                    setSound(null, null)
                }
                
                val notificationManager = getSystemService(NotificationManager::class.java)
                notificationManager.createNotificationChannel(channel)
                Log.d(TAG, "✅ Canal de notificação criado")
            } catch (e: Exception) {
                Log.e(TAG, "❌ Erro ao criar canal: ${e.message}")
            }
        }
    }

    private fun startHeartbeatLoop() {
        serviceJob?.cancel()
        
        serviceJob = serviceScope.launch {
            Log.d(TAG, "💓 Iniciando loop de heartbeat")
            
            while (isActive) {
                try {
                    sendHeartbeat()
                    delay(60000) // 60 segundos
                } catch (e: CancellationException) {
                    Log.d(TAG, "🟡 Heartbeat loop cancelado")
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "❌ Erro no heartbeat loop: ${e.message}")
                    delay(30000) // Espera 30s em caso de erro
                }
            }
        }
    }

    private suspend fun sendHeartbeat() {
        val agentId = getAgentId() ?: run {
            Log.w(TAG, "⚠️ AgentID não encontrado, pulando heartbeat")
            return
        }

        try {
            Log.d(TAG, "💓 Enviando heartbeat para: ${agentId.take(10)}...")

            // ✅ USA NETWORKUTILS PARA HEARTBEAT
            val success = NetworkUtils.sendHeartbeat(agentId)

            if (success) {
                Log.d(TAG, "💓✅ Heartbeat enviado com sucesso!")
            } else {
                Log.w(TAG, "💓⚠️ Heartbeat falhou")
            }

        } catch (e: Exception) {
            Log.e(TAG, "💓❌ Erro no heartbeat: ${e.message}")
        }
    }

    private fun getAgentId(): String? {
        return try {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.getString(AGENT_ID_KEY, null)
        } catch (e: Exception) {
            Log.e(TAG, "❌ Erro ao ler AgentID: ${e.message}")
            null
        }
    }

    companion object {
        fun startService(context: Context) {
            try {
                Log.d("BackgroundHeartbeat", "🚀 Iniciando serviço...")
                val intent = Intent(context, BackgroundHeartbeatService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.e("BackgroundHeartbeat", "❌ Erro ao iniciar serviço: ${e.message}")
            }
        }
    }
}
