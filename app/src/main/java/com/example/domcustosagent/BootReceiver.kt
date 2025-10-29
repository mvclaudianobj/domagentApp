package com.example.domcustosagent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.QUICKBOOT_POWERON" -> {
                Log.d("BootReceiver", "🔄 Dispositivo reiniciado - Iniciando serviço")
                // Inicia o serviço automaticamente ao ligar o dispositivo
                BackgroundHeartbeatService.startService(context)
            }
        }
    }
}
