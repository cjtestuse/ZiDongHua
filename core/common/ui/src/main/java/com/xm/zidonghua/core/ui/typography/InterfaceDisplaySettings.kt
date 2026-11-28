package com.xm.zidonghua.core.ui.typography

import com.xm.zidonghua.core.base.diagnostics.*
import android.content.Context
import android.content.res.Configuration

/** UI-only preferences: never change the application/service's display density or coordinates. */
enum class InterfaceTextSize(val scale: Float) {
    SMALL(0.875f), STANDARD(1f), LARGE(1.125f);

    companion object {
        fun fromStored(value: String?, fallback: InterfaceTextSize): InterfaceTextSize =
            entries.firstOrNull { it.name == value } ?: fallback
    }
}

data class InterfaceTextSizes(
    val portrait: InterfaceTextSize = InterfaceTextSize.STANDARD,
    val landscape: InterfaceTextSize = InterfaceTextSize.SMALL,
) {
    fun forOrientation(orientation: Int): InterfaceTextSize =
        if (orientation == Configuration.ORIENTATION_LANDSCAPE) landscape else portrait
}

class InterfaceDisplaySettings(context: Context) {
    private val application = context.applicationContext
    private val preferences = application.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(): InterfaceTextSizes = InterfaceTextSizes(
        InterfaceTextSize.fromStored(preferences.getString(PORTRAIT, null), InterfaceTextSize.STANDARD),
        InterfaceTextSize.fromStored(preferences.getString(LANDSCAPE, null), InterfaceTextSize.SMALL),
    )

    fun write(sizes: InterfaceTextSizes) = DiagnosticLog.traceSync(DiagnosticOperation.SETTINGS_CHANGE, mapOf(DiagnosticMetric.MODE to 1L), sampled = false) { diagnostic ->
        preferences.edit().putString(PORTRAIT, sizes.portrait.name)
            .putString(LANDSCAPE, sizes.landscape.name).apply()

        Unit
}

    fun observe(onChanged: () -> Unit): () -> Unit {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PORTRAIT || key == LANDSCAPE) onChanged()
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        val configurationListener = object : android.content.ComponentCallbacks {
            private var fontScale = application.resources.configuration.fontScale
            override fun onConfigurationChanged(newConfig: Configuration) {
                if (newConfig.fontScale != fontScale) {
                    fontScale = newConfig.fontScale
                    onChanged()
                }
            }
            override fun onLowMemory() = Unit
        }
        application.registerComponentCallbacks(configurationListener)
        return {
            preferences.unregisterOnSharedPreferenceChangeListener(listener)
            application.unregisterComponentCallbacks(configurationListener)
        }
    }

    companion object {
        internal const val FILE = "interface_display"
        private const val PORTRAIT = "portrait_text_size"
        private const val LANDSCAPE = "landscape_text_size"
    }
}

/** Always use the system font scale as the base, so nested dialogs cannot compound the app's scale. */
fun interfaceDisplayConfiguration(
    context: Context,
    orientation: Int = context.resources.configuration.orientation,
    sizes: InterfaceTextSizes = InterfaceDisplaySettings(context).read(),
): Configuration = Configuration(context.resources.configuration).apply {
    this.orientation = orientation
    fontScale = context.applicationContext.resources.configuration.fontScale * sizes.forOrientation(orientation).scale
}

fun Context.withInterfaceTextSize(
    orientation: Int = resources.configuration.orientation,
    sizes: InterfaceTextSizes = InterfaceDisplaySettings(this).read(),
): Context = createConfigurationContext(interfaceDisplayConfiguration(this, orientation, sizes))
