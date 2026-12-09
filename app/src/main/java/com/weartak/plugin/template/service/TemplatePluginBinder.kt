package com.weartak.plugin.template.service

import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import com.weartak.plugin.sdk.WearTakPluginContract
import com.weartak.plugin.sdk.aidl.IWearTakHostCallback
import com.weartak.plugin.sdk.aidl.IWearTakPlugin
import com.weartak.plugin.sdk.aidl.IWearTakPluginControl
import com.weartak.plugin.sdk.v2.aidl.IWearTakPluginHostControlV2
import com.weartak.plugin.sdk.binder.PluginBinderErrorReporter
import com.weartak.plugin.sdk.binder.PluginBinderGuard
import com.weartak.plugin.sdk.binder.PluginHostNotifier
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleEvent
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleMachine
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleTransition
import com.weartak.plugin.sdk.model.PluginCapabilitiesParcel
import com.weartak.plugin.sdk.model.MainUiCardParcel
import com.weartak.plugin.sdk.model.MainUiCardTypes
import com.weartak.plugin.sdk.model.PluginErrorCodes
import com.weartak.plugin.sdk.model.PluginInfoParcel
import com.weartak.plugin.sdk.model.PluginInitParcel
import com.weartak.plugin.sdk.model.PluginLifecycleState
import com.weartak.plugin.sdk.model.PluginMainUiSchemaParcel
import com.weartak.plugin.sdk.model.PluginErrorParcel
import com.weartak.plugin.sdk.model.PluginStatusParcel
import com.weartak.plugin.sdk.model.SettingsApplyResultParcel
import com.weartak.plugin.sdk.model.SettingsSchemaParcel
import com.weartak.plugin.sdk.model.SettingsValidationErrorParcel
import com.weartak.plugin.sdk.validation.ContractValidationResult
import com.weartak.plugin.sdk.validation.PluginMetadataValidator
import com.weartak.plugin.appteamplate.BuildConfig

/**
 * Canonical plugin binder reference: contract-first, validation-aware, minimal behavior.
 * Host startup uses [initializePluginV2] only; [initializePlugin] is a legacy no-op stub.
 */
class TemplatePluginBinder(
    private val lifecycle: PluginLifecycleMachine,
    private val preferences: SharedPreferences,
) : IWearTakPlugin.Stub() {

    private val pluginDisplayName = "Jumpmaster"
    private val selectionLock = Any()
    private var screen = Screen.ROOT
    private var selectedJumpType: String? = null
    private var inlineActionSubtitle = false
    private var selectedAircraft: String? =
        preferences.getString(PREF_AIRCRAFT, null)?.takeIf { it in AIRCRAFT }
    private var selectedWindSource: String? =
        preferences.getString(PREF_WIND, null)?.takeIf { it in WIND_SOURCES }

    private var hostCallback: IWearTakHostCallback? = null
    private var control: IWearTakPluginControl? = null
    private var controlV2: IWearTakPluginHostControlV2? = null
    private val guard by lazy { PluginBinderGuard(TAG, lifecycle) }

    init {
        TemplatePluginRuntime.configurePlugin(DECLARED_PLUGIN_ID, pluginDisplayName)
    }

    override fun getPluginInfo(): PluginInfoParcel {
        log("getPluginInfo")
        return TemplatePluginRuntime.getPluginInfo(pluginDisplayName, BuildConfig.VERSION_NAME, BuildConfig.APPLICATION_ID)
    }

    override fun getCapabilities(): PluginCapabilitiesParcel {
        log("getCapabilities")
        return PluginCapabilitiesParcel(
            hostedSettingsUi = false,
            hostedMainUi = true,
            externalSettingsActivity = false,
            externalMainActivity = false,
            cotReadyEvents = false,
            mapLayers = false,
            deviceIntegration = false,
            sharedMemory = false,
        )
    }

    override fun getApiVersion(): Int {
        log("getApiVersion")
        return WearTakPluginContract.CONTRACT_API_VERSION
    }

    override fun getStatus(): PluginStatusParcel {
        log("getStatus")
        return guard.query(
            operation = "getStatus",
            fallback = PluginStatusParcel(lifecycle.snapshot(), message = "shutdown"),
        ) { PluginStatusParcel(lifecycle.snapshot()) }
    }

    override fun initializePlugin(init: PluginInitParcel?, pluginControl: IWearTakPluginControl?) {
        // Legacy compatibility only — host uses initializePluginV2; see IWearTakPlugin.aidl.
    }

    override fun initializePluginV2(
        init: PluginInitParcel?,
        pluginControl: IWearTakPluginControl?,
        pluginControlV2: IWearTakPluginHostControlV2?,
    ) {
        log("initializePluginV2 host=${init?.hostPackageName} uid=${init?.hostUid}")
        guard.command(
            operation = "initializePluginV2",
            onShutdown = { emitIllegalState("initializePluginV2") },
        ) {
            if (init != null) {
                when (
                    val v = PluginMetadataValidator.validateInitAgainstPlugin(
                        init,
                        declaredPluginId = DECLARED_PLUGIN_ID,
                    )
                ) {
                    is ContractValidationResult.Err -> Log.w(TAG, "init validation: ${v.issues}")
                    is ContractValidationResult.Ok -> Unit
                }
            }
            control = pluginControl
            controlV2 = pluginControlV2
            synchronized(selectionLock) {
                inlineActionSubtitle = init?.hostExtras?.getBoolean(HOST_INLINE_SUBTITLE) == true
            }
            TemplatePluginRuntime.attachHost(init, pluginControl, pluginControlV2, hostCallback)
            logTransition(lifecycle.dispatch(PluginLifecycleEvent.INITIALIZED))
            TemplatePluginRuntime.updateLifecycle(lifecycle.snapshot())
        }
    }

    override fun startPlugin() {
        log("startPlugin")
        guard.command(
            operation = "startPlugin",
            onShutdown = { emitIllegalState("startPlugin") },
        ) {
            logTransition(lifecycle.dispatch(PluginLifecycleEvent.HOST_STARTED))
            TemplatePluginRuntime.updateLifecycle(lifecycle.snapshot())
        }
    }

    override fun stopPlugin() {
        log("stopPlugin")
        guard.command(
            operation = "stopPlugin",
            onShutdown = { emitIllegalState("stopPlugin") },
        ) {
            logTransition(lifecycle.dispatch(PluginLifecycleEvent.HOST_STOPPED))
            TemplatePluginRuntime.updateLifecycle(lifecycle.snapshot())
        }
    }

    override fun shutdownPlugin() {
        log("shutdownPlugin")
        guard.command(
            operation = "shutdownPlugin",
            onShutdown = { emitIllegalState("shutdownPlugin") },
        ) {
            logTransition(lifecycle.dispatch(PluginLifecycleEvent.HOST_SHUTDOWN))
            hostCallback = null
            control = null
            controlV2 = null
            synchronized(selectionLock) {
                screen = Screen.ROOT
                selectedJumpType = null
                inlineActionSubtitle = false
            }
            TemplatePluginRuntime.detachHost()
            TemplatePluginRuntime.updateLifecycle(lifecycle.snapshot())
        }
    }

    override fun registerHostCallback(callback: IWearTakHostCallback?) {
        log("registerHostCallback")
        guard.command(
            operation = "registerHostCallback",
            onShutdown = { emitIllegalState("registerHostCallback") },
        ) {
            hostCallback = callback
            TemplatePluginRuntime.setHostCallback(callback)
            logTransition(lifecycle.dispatch(PluginLifecycleEvent.HOST_CALLBACK_REGISTERED))
        }
    }

    override fun unregisterHostCallback(callback: IWearTakHostCallback?) {
        log("unregisterHostCallback")
        guard.command(
            operation = "unregisterHostCallback",
            onShutdown = { emitIllegalState("unregisterHostCallback") },
        ) {
            if (hostCallback === callback) {
                hostCallback = null
                TemplatePluginRuntime.setHostCallback(null)
            }
        }
    }

    override fun getSettingsSchema(): SettingsSchemaParcel = SettingsSchemaParcel()

    override fun getSettingsValues(): Bundle = Bundle()

    override fun onHostSettingsChanged(hostSettings: com.weartak.plugin.sdk.model.HostSettingsParcel?) {
        TemplatePluginRuntime.onHostSettingsChanged(hostSettings)
    }

    override fun applySettingsWithResult(
        values: Bundle?,
        applyMode: Int,
    ): SettingsApplyResultParcel = SettingsApplyResultParcel(
        success = false,
        errors = listOf(SettingsValidationErrorParcel(
            code = "settings.unavailable",
            message = "Use the Jumpmaster settings menu",
        )),
    )

    override fun applySettings(values: Bundle?) {
        Log.w(TAG, "Settings update rejected; use the Jumpmaster settings menu")
    }

    override fun getMainUiSchema(): PluginMainUiSchemaParcel {
        log("getMainUiSchema")
        val cards = synchronized(selectionLock) {
            when (screen) {
                Screen.ROOT -> listOf(
                    actionCard("open.jump", "Jump", subtitle = selectedJumpType),
                    actionCard("open.settings", "Settings"),
                )
                Screen.JUMP_TYPES -> JUMP_TYPES.map { actionCard("type.$it", it) } + backCard()
                Screen.JUMP_MENU -> listOf(
                    statusCard(selectedJumpType ?: "Jump", ""),
                ) + MENU_ITEMS.mapIndexed { index, label ->
                    actionCard("jump.menu.$index", label, enabled = false)
                } + backCard()
                Screen.SETTINGS -> listOf(
                    actionCard("open.aircraft", "Aircraft", subtitle = selectedAircraft),
                    actionCard("open.wind", "Wind source", subtitle = selectedWindSource?.let { "$it (not connected)" }),
                    backCard(),
                )
                Screen.AIRCRAFT -> listOf(
                    statusCard(selectedAircraft ?: "Aircraft", ""),
                ) + AIRCRAFT.mapIndexed { index, label ->
                    actionCard("aircraft.$index", label)
                } + backCard()
                Screen.WIND -> listOf(
                    statusCard(selectedWindSource ?: "Wind source", ""),
                ) + WIND_SOURCES.mapIndexed { index, label ->
                    actionCard("wind.$index", "$label (not connected)")
                } + backCard()
            }
        }
        return PluginMainUiSchemaParcel(cards = cards)
    }

    override fun getMainUiState(): Bundle = Bundle().apply {
        putString("jumpType", synchronized(selectionLock) { selectedJumpType })
    }

    override fun invokeMainUiAction(actionId: String?, args: Bundle?) {
        log("invokeMainUiAction id=$actionId")
        guard.command(
            operation = "invokeMainUiAction",
            onShutdown = { emitIllegalState("invokeMainUiAction") },
        ) {
            if (args != null && !args.isEmpty) {
                Log.w(TAG, "Rejected jump type action with arguments")
                return@command
            }
            synchronized(selectionLock) {
                val handled = when (screen) {
                    Screen.ROOT -> when (actionId) {
                        "open.jump" -> { screen = Screen.JUMP_TYPES; true }
                        "open.settings" -> { screen = Screen.SETTINGS; true }
                        else -> false
                    }
                    Screen.JUMP_TYPES -> when {
                        actionId == ACTION_BACK -> { screen = Screen.ROOT; true }
                        actionId?.startsWith("type.") == true &&
                            actionId.removePrefix("type.") in JUMP_TYPES -> {
                            selectedJumpType = actionId.removePrefix("type.")
                            screen = Screen.JUMP_MENU
                            true
                        }
                        else -> false
                    }
                    Screen.JUMP_MENU -> if (actionId == ACTION_BACK) {
                        screen = Screen.JUMP_TYPES
                        true
                    } else false
                    Screen.SETTINGS -> when (actionId) {
                        "open.aircraft" -> { screen = Screen.AIRCRAFT; true }
                        "open.wind" -> { screen = Screen.WIND; true }
                        ACTION_BACK -> { screen = Screen.ROOT; true }
                        else -> false
                    }
                    Screen.AIRCRAFT -> when {
                        actionId == ACTION_BACK -> { screen = Screen.SETTINGS; true }
                        actionId?.startsWith("aircraft.") == true -> {
                            val index = actionId.removePrefix("aircraft.").toIntOrNull()
                            val aircraft = index?.let { AIRCRAFT.getOrNull(it) }
                            if (aircraft == null) false else {
                                selectedAircraft = aircraft
                                preferences.edit().putString(PREF_AIRCRAFT, aircraft).apply()
                                true
                            }
                        }
                        else -> false
                    }
                    Screen.WIND -> when {
                        actionId == ACTION_BACK -> { screen = Screen.SETTINGS; true }
                        actionId?.startsWith("wind.") == true -> {
                            val index = actionId.removePrefix("wind.").toIntOrNull()
                            val source = index?.let { WIND_SOURCES.getOrNull(it) }
                            if (source == null) false else {
                                selectedWindSource = source
                                preferences.edit().putString(PREF_WIND, source).apply()
                                true
                            }
                        }
                        else -> false
                    }
                }
                if (!handled) {
                    Log.w(TAG, "Rejected unavailable action")
                    return@command
                }
            }
            PluginHostNotifier.mainUiStateChanged(TAG, hostCallback)
        }
    }

    private fun actionCard(
        id: String,
        label: String,
        enabled: Boolean = true,
        subtitle: String? = null,
    ) = MainUiCardParcel(
        cardType = "ACTION",
        cardId = id,
        title = label,
        subtitle = subtitle,
        content = Bundle().apply {
            putString("actionId", id)
            putString("actionLabel", label)
            putBoolean("enabled", enabled)
            putBoolean("showTitle", false)
            putString("actionArgsJson", "{}")
            if (inlineActionSubtitle && !subtitle.isNullOrBlank() &&
                (id == "open.jump" || id == "open.aircraft")
            ) {
                putBoolean("inlineSubtitle", true)
            }
        },
    )

    private fun statusCard(title: String, subtitle: String) = MainUiCardParcel(
        cardType = MainUiCardTypes.STATUS,
        cardId = "status",
        title = title,
        subtitle = subtitle,
    )

    private fun backCard() = actionCard(ACTION_BACK, "Back")

    private enum class Screen { ROOT, JUMP_TYPES, JUMP_MENU, SETTINGS, AIRCRAFT, WIND }

    private fun logTransition(t: PluginLifecycleTransition) {
        when (t) {
            is PluginLifecycleTransition.Moved -> Log.d(TAG, "lifecycle ${t.previous} -> ${t.state}")
            is PluginLifecycleTransition.Rejected -> Log.w(TAG, "lifecycle rejected: ${t.reason}")
            is PluginLifecycleTransition.Unchanged -> Unit
        }
    }

    private fun log(msg: String) {
        Log.d(TAG, msg)
    }

    private fun emitIllegalState(operation: String) {
        PluginBinderErrorReporter.report(
            tag = TAG,
            operation = operation,
            error = PluginErrorParcel(
                code = PluginErrorCodes.ILLEGAL_STATE,
                message = "$operation ignored after shutdown",
                fatal = false,
            ),
            callback = hostCallback,
        )
    }

    companion object {
        private const val TAG = "WearTakTemplatePlugin"
        private const val ACTION_BACK = "navigation.back"
        private const val HOST_INLINE_SUBTITLE = "com.weartak.hostedUi.inlineActionSubtitle"
        private const val PREF_AIRCRAFT = "aircraft"
        private const val PREF_WIND = "wind_source"
        private val JUMP_TYPES = listOf("HAHO", "HALO", "STATIC")
        private val AIRCRAFT = listOf("C127", "C130", "C147", "C17", "CASA 212 or 220", "Dash 8")
        private val WIND_SOURCES = listOf("NOAA observations", "Open-Meteo forecast")
        private val MENU_ITEMS = listOf(
            "Auto to DIP",
            "Constant",
            "Crs. to HARP",
            "DIP",
            "Drop Alt.",
            "Forward Throw",
            "Go to HARP",
            "Wind",
        )
        val DECLARED_PLUGIN_ID: String = BuildConfig.APPLICATION_ID
    }
}
