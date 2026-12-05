package com.itamadersomajinc.noracraft.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.itamadersomajinc.noracraft.core.cancelExport

class CancelExportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION) return
        val pending = goAsync()
        Thread({
            try {
                cancelExport()
            } catch (error: Exception) {
                Log.e("NORAcraft", "could not cancel export", error)
            } finally {
                pending.finish()
            }
        }, "noracraft-export-cancel").start()
    }

    companion object {
        const val ACTION = "com.itamadersomajinc.noracraft.CANCEL_EXPORT"
    }
}
