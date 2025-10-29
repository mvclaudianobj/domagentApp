package com.example.domcustosagent

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class AdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        Log.d("AdminReceiver", "Admin habilitado")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Log.d("AdminReceiver", "Admin desabilitado")
    }
}
