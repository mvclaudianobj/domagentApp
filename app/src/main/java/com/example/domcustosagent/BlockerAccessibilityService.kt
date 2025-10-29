package com.example.domcustosagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.core.content.ContextCompat

class BlockerAccessibilityService : AccessibilityService() {

    companion object {
        const val ACTION_CONFIG_UPDATED = "com.example.domcustosagent.CONFIG_UPDATED"
    }

    private val TAG = "BlockerService"
    private val BLOCKED_APPS_KEY = "blocked_apps"
    private val BLOCKED_SITES_KEY = "blocked_sites"
    private val PREFS_NAME = "AgentConfig"

    private var blockedApps: Set<String> = emptySet()
    private var blockedSites: Set<String> = emptySet()

    override fun onServiceConnected() {
        Log.d(TAG, "Serviço de Acessibilidade Conectado")
        val info = AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        info.notificationTimeout = 100
        this.serviceInfo = info
        
        // Carregar a lista de bloqueios inicial
        loadBlockLists()
        
        // ✅ CORREÇÃO: Registrar o BroadcastReceiver com flag explícita
        val filter = IntentFilter(ACTION_CONFIG_UPDATED)
        ContextCompat.registerReceiver(
            this,
            configUpdateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED  // Não exportado - só recebe broadcasts da própria app
        )
        
        Log.d(TAG, "BroadcastReceiver registrado com RECEIVER_NOT_EXPORTED")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val packageName = event.packageName?.toString() ?: return
            val className = event.className?.toString() ?: return

            // 1. Bloqueio de Aplicativos
            if (blockedApps.contains(packageName)) {
                Log.w(TAG, "Tentativa de abrir app bloqueado: $packageName")
                blockApp(packageName)
                return
            }

            // 2. Bloqueio de Sites (simplificado: monitora a barra de endereços de navegadores comuns)
            if (isBrowser(packageName) && event.text?.isNotEmpty() == true) {
                val url = event.text.joinToString(" ")
                if (isSiteBlocked(url)) {
                    Log.w(TAG, "Tentativa de acessar site bloqueado: $url")
                    blockSite(url)
                    return
                }
            }
        }
    }

    private fun isBrowser(packageName: String): Boolean {
        return packageName.contains("chrome") || packageName.contains("browser") || packageName.contains("firefox")
    }

    private fun isSiteBlocked(url: String): Boolean {
        return blockedSites.any { url.contains(it, ignoreCase = true) }
    }

    private fun blockApp(packageName: String) {
        val intent = Intent(Intent.ACTION_MAIN)
        intent.addCategory(Intent.CATEGORY_HOME)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
        Toast.makeText(applicationContext, "O aplicativo $packageName está bloqueado.", Toast.LENGTH_LONG).show()
    }

    private fun blockSite(url: String) {
        val intent = Intent(Intent.ACTION_MAIN)
        intent.addCategory(Intent.CATEGORY_HOME)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
        Toast.makeText(applicationContext, "O site na URL $url está bloqueado.", Toast.LENGTH_LONG).show()
    }

    private fun loadBlockLists() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        blockedApps = prefs.getStringSet(BLOCKED_APPS_KEY, emptySet()) ?: emptySet()
        blockedSites = prefs.getStringSet(BLOCKED_SITES_KEY, emptySet()) ?: emptySet()
        Log.d(TAG, "Listas de bloqueio carregadas. Apps: ${blockedApps.size}, Sites: ${blockedSites.size}")
    }

    override fun onInterrupt() {
        Log.d(TAG, "Serviço de Acessibilidade Interrompido")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // ✅ CORREÇÃO: Desregistrar o receiver corretamente
        try {
            unregisterReceiver(configUpdateReceiver)
        } catch (e: IllegalArgumentException) {
            // Pode acontecer se já foi desregistrado
            Log.d(TAG, "Receiver já desregistrado")
        }
        return super.onUnbind(intent)
    }

    private val configUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_CONFIG_UPDATED) {
                Log.d(TAG, "Broadcast de atualização de configuração recebido. Recarregando listas.")
                loadBlockLists()
            }
        }
    }
}
