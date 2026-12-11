package com.weartak.plugin.template.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.weartak.plugin.appteamplate.R
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleEvent
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleMachine
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleTransition

/**
 * Exported entry point for host binding. Action and permission: [com.weartak.plugin.sdk.WearTakPluginContract].
 */
class WearTakPluginTemplateService : Service() {

    private val lifecycle = PluginLifecycleMachine()
    private val binder by lazy {
        TemplatePluginBinder(lifecycle, getSharedPreferences("jumpmaster", MODE_PRIVATE), getString(R.string.plugin_name))
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.d(TAG, "onBind action=${intent?.action}")
        logTransition(lifecycle.dispatch(PluginLifecycleEvent.BIND_ATTACHED))
        return binder
    }

    override fun onDestroy() {
        TemplatePluginRuntime.setCepRulesJson(null)
        logTransition(lifecycle.dispatch(PluginLifecycleEvent.RESET))
        super.onDestroy()
    }

    private fun logTransition(t: PluginLifecycleTransition) {
        when (t) {
            is PluginLifecycleTransition.Moved -> Log.d(TAG, "service lifecycle ${t.previous} -> ${t.state}")
            is PluginLifecycleTransition.Rejected -> Log.w(TAG, "service lifecycle rejected: ${t.reason}")
            is PluginLifecycleTransition.Unchanged -> Unit
        }
    }

    companion object {
        private const val TAG = "WearTakTemplateSvc"
    }
}
