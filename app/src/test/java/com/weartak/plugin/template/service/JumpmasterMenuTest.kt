package com.weartak.plugin.template.service

import android.content.ComponentName
import android.os.Bundle
import com.weartak.plugin.appteamplate.BuildConfig
import com.weartak.plugin.appteamplate.R
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleEvent
import com.weartak.plugin.sdk.lifecycle.PluginLifecycleMachine
import com.weartak.plugin.sdk.model.PluginInitParcel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JumpmasterMenuTest {
    private val preferences
        get() = RuntimeEnvironment.getApplication().getSharedPreferences("jumpmaster-test", 0)

    @Before
    fun clearPreferences() {
        preferences.edit().clear().commit()
    }

    private fun binder(inlineSubtitle: Boolean? = null): TemplatePluginBinder {
        val lifecycle = PluginLifecycleMachine()
        lifecycle.dispatch(PluginLifecycleEvent.BIND_ATTACHED)
        return TemplatePluginBinder(
            lifecycle, preferences, RuntimeEnvironment.getApplication().getString(R.string.app_name),
        ).also {
            val init = inlineSubtitle?.let { supported ->
                PluginInitParcel(
                    "com.weartak.wearos.dev", 1, TemplatePluginBinder.DECLARED_PLUGIN_ID,
                    Bundle().apply {
                        putBoolean("com.weartak.hostedUi.inlineActionSubtitle", supported)
                    },
                )
            }
            it.initializePluginV2(init, null, null)
            it.startPlugin()
        }
    }

    @Test
    fun pluginIdentityMatchesVariantAppLabel() {
        val label = if (BuildConfig.DEBUG) "Jumpmaster Dev" else "Jumpmaster"
        val packageName = if (BuildConfig.DEBUG) {
            "com.weartak.plugin.jumpmaster.dev"
        } else {
            "com.weartak.plugin.jumpmaster"
        }
        val permission = if (BuildConfig.DEBUG) {
            "com.weartak.wearos.dev.permission.BIND_PLUGIN"
        } else {
            "com.weartak.plugin.permission.BIND_PLUGIN"
        }
        val app = RuntimeEnvironment.getApplication()
        val service = app.packageManager.getServiceInfo(
            ComponentName(app, WearTakPluginTemplateService::class.java), 0,
        )
        val pluginInfo = binder().pluginInfo
        assertEquals(label, app.getString(R.string.app_name))
        assertEquals(label, pluginInfo.displayName)
        assertEquals(packageName, app.packageName)
        assertEquals(packageName, pluginInfo.packageName)
        assertEquals(packageName, pluginInfo.pluginId)
        assertEquals(packageName, service.packageName)
        assertEquals(permission, service.permission)
        assertTrue(service.exported)
    }

    @Test
    fun selectedAircraftSubtitleUsesInlinePresentationOnlyWhenSupported() {
        for (supported in listOf(null, false, true)) {
            val plugin = binder(supported)
            plugin.invokeMainUiAction("open.settings", Bundle())
            plugin.invokeMainUiAction("open.aircraft", Bundle())
            plugin.invokeMainUiAction("aircraft.1", Bundle())
            plugin.invokeMainUiAction("navigation.back", Bundle())
            val aircraft = plugin.mainUiSchema.cards.first { it.cardId == "open.aircraft" }
            assertEquals("C130", aircraft.subtitle)
            assertEquals(supported == true, aircraft.content.containsKey("inlineSubtitle"))
            if (supported == true) assertTrue(aircraft.content.getBoolean("inlineSubtitle"))
            assertFalse(plugin.mainUiSchema.cards.first { it.cardId == "open.wind" }
                .content.containsKey("inlineSubtitle"))
            plugin.invokeMainUiAction("navigation.back", Bundle())
            plugin.invokeMainUiAction("open.jump", Bundle())
            plugin.invokeMainUiAction("type.HALO", Bundle())
            plugin.invokeMainUiAction("navigation.back", Bundle())
            plugin.invokeMainUiAction("navigation.back", Bundle())
            val jump = plugin.mainUiSchema.cards.first { it.cardId == "open.jump" }
            assertEquals("HALO", jump.subtitle)
            assertEquals(supported == true, jump.content.containsKey("inlineSubtitle"))
        }
    }

    @Test
    fun allJumpTypesOpenTheSameAlphabeticalUnavailableMenu() {
        val plugin = binder()
        assertEquals(listOf("Jump", "Settings"), plugin.mainUiSchema.cards.map { it.title })
        plugin.invokeMainUiAction("open.jump", Bundle())
        assertEquals(listOf("HAHO", "HALO", "STATIC", "Back"), plugin.mainUiSchema.cards.map { it.title })
        val expected = listOf(
            "Auto to DIP", "Constant", "Crs. to HARP", "DIP",
            "Drop Alt.", "Forward Throw", "Go to HARP", "Wind",
        )
        for (type in listOf("HAHO", "HALO", "STATIC")) {
            plugin.invokeMainUiAction("type.$type", Bundle())
            val cards = plugin.mainUiSchema.cards
            assertEquals(type, cards.first().title)
            assertEquals("", cards.first().subtitle)
            assertEquals(expected, cards.drop(1).dropLast(1).map { it.title })
            assertFalse(cards[1].content.getBoolean("enabled"))
            assertEquals(type, plugin.mainUiState.getString("jumpType"))
            plugin.invokeMainUiAction("navigation.back", Bundle())
            assertEquals(listOf("HAHO", "HALO", "STATIC", "Back"), plugin.mainUiSchema.cards.map { it.title })
        }
        plugin.invokeMainUiAction("navigation.back", Bundle())
        assertEquals("STATIC", plugin.mainUiSchema.cards.first().subtitle)
    }

    @Test
    fun unknownActionsAndArgumentsDoNotSelectAType() {
        val plugin = binder()
        plugin.invokeMainUiAction("open.jump", Bundle())
        plugin.invokeMainUiAction("type.HAHO", Bundle().apply { putString("unexpected", "value") })
        plugin.invokeMainUiAction("jump.menu.0", Bundle())
        assertEquals(listOf("HAHO", "HALO", "STATIC", "Back"), plugin.mainUiSchema.cards.map { it.title })
    }

    @Test
    fun templateSettingsAndActionsAreNotExposed() {
        val plugin = binder()
        assertFalse(plugin.capabilities.hostedSettingsUi)
        assertEquals(0, plugin.settingsSchema.fields.size)
        assertFalse(plugin.applySettingsWithResult(Bundle(), 0).success)
        plugin.invokeMainUiAction("alert.run", Bundle())
        assertEquals(listOf("Jump", "Settings"), plugin.mainUiSchema.cards.map { it.title })
    }

    @Test
    fun settingsPersistUnverifiedAircraftAndWindSelections() {
        val plugin = binder()
        plugin.invokeMainUiAction("open.settings", Bundle())
        assertEquals(listOf("Aircraft", "Wind source", "Back"), plugin.mainUiSchema.cards.map { it.title })
        plugin.invokeMainUiAction("open.aircraft", Bundle())
        assertEquals(
            listOf("Aircraft", "C127", "C130", "C147", "C17", "CASA 212 or 220", "Dash 8", "Back"),
            plugin.mainUiSchema.cards.map { it.title },
        )
        assertEquals("", plugin.mainUiSchema.cards.first().subtitle)
        plugin.invokeMainUiAction("aircraft.1", Bundle())
        assertEquals("C130", plugin.mainUiSchema.cards.first().title)
        assertEquals("", plugin.mainUiSchema.cards.first().subtitle)
        plugin.invokeMainUiAction("navigation.back", Bundle())
        assertEquals("C130", plugin.mainUiSchema.cards.first().subtitle)
        plugin.invokeMainUiAction("open.wind", Bundle())
        assertEquals(
            listOf(
                "Wind source", "NOAA observations (not connected)",
                "Open-Meteo forecast (not connected)", "Back",
            ),
            plugin.mainUiSchema.cards.map { it.title },
        )
        plugin.invokeMainUiAction("wind.1", Bundle())
        assertEquals("Open-Meteo forecast", plugin.mainUiSchema.cards.first().title)
        assertEquals("", plugin.mainUiSchema.cards.first().subtitle)
        val restored = binder()
        restored.invokeMainUiAction("open.settings", Bundle())
        assertEquals(
            "Open-Meteo forecast (not connected)",
            restored.mainUiSchema.cards.first { it.cardId == "open.wind" }.subtitle,
        )
        restored.invokeMainUiAction("open.aircraft", Bundle())
        assertEquals("C130", restored.mainUiSchema.cards.first().title)
        restored.invokeMainUiAction("navigation.back", Bundle())
        restored.invokeMainUiAction("open.wind", Bundle())
        assertEquals("Open-Meteo forecast", restored.mainUiSchema.cards.first().title)
    }

    @Test
    fun windSubtitleTracksSelectionAndIgnoresRemovedManualSource() {
        preferences.edit().putString("wind_source", "Manual entry").commit()
        val plugin = binder()
        plugin.invokeMainUiAction("open.settings", Bundle())
        assertEquals(null, plugin.mainUiSchema.cards.first { it.cardId == "open.wind" }.subtitle)
        plugin.invokeMainUiAction("open.wind", Bundle())
        plugin.invokeMainUiAction("wind.0", Bundle())
        plugin.invokeMainUiAction("navigation.back", Bundle())
        assertEquals(
            "NOAA observations (not connected)",
            plugin.mainUiSchema.cards.first { it.cardId == "open.wind" }.subtitle,
        )
    }
}
