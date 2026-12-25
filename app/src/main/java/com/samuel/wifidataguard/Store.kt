package com.samuel.wifidataguard

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val METHOD_NONE = 0      // alert only
const val METHOD_DIRECT = 1    // switch Wi-Fi off by itself ("Wi-Fi control")
// 2 was "Accessibility". It was removed (see migration in Store.init).
const val METHOD_VPN = 3       // local VPN that drops all traffic
const val METHOD_OPEN = 4      // open the Wi-Fi panel so the user switches it off

data class AppSettings(
    val warnMB: Int = 500,
    val maxMB: Int = 1000,
    val monitoring: Boolean = true,
    val warnEnabled: Boolean = true,
    val maxEnabled: Boolean = true,
    val popupEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    /** null = built-in sound, "" = silent, otherwise a sound URI */
    val warnSound: String? = null,
    val maxSound: String? = null,
    /** 0 = alarm volume, 1 = media volume, 2 = notification volume */
    val soundStream: Int = 0,
    val repeatSound: Boolean = false,
    val stopMethod: Int = METHOD_DIRECT,
    val fallback: Boolean = true,
    val graceSeconds: Int = 5,
    /** re-apply every N minutes if Wi-Fi is switched on again (0 = never) */
    val repeatMinutes: Int = 5,
    val startOnBoot: Boolean = true,
    /** 0 = follow system, 1 = light, 2 = dark */
    val themeMode: Int = 0,
    /** 0 = follow system, 1 = English, 2 = Arabic */
    val language: Int = 0,
)

data class UsageState(
    val day: String = "",
    val bytes: Long = 0L,
    /** previous days (date, bytes), oldest first */
    val history: List<Pair<String, Long>> = emptyList(),
)

/**
 * Single source of truth for settings and usage. The UI, the background service
 * and the alert screens all read from here, so numbers can never go out of sync.
 */
object Store {
    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(AppSettings())
    private val _usage = MutableStateFlow(UsageState())
    private val _direct = MutableStateFlow(0)
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val usage: StateFlow<UsageState> = _usage.asStateFlow()

    /** result of the last REAL attempt to switch Wi-Fi off by itself: 0 = not tried, 1 = worked, -1 = refused */
    val direct: StateFlow<Int> = _direct.asStateFlow()
    private var ready = false

    @Synchronized
    fun init(context: Context) {
        if (ready) return
        prefs = context.applicationContext.getSharedPreferences("wifi_guard", Context.MODE_PRIVATE)
        val d = AppSettings()
        _settings.value = AppSettings(
            warnMB = prefs.getInt("warnMB", d.warnMB),
            maxMB = prefs.getInt("maxMB", d.maxMB),
            monitoring = prefs.getBoolean("monitoring", d.monitoring),
            warnEnabled = prefs.getBoolean("warnEnabled", d.warnEnabled),
            maxEnabled = prefs.getBoolean("maxEnabled", d.maxEnabled),
            popupEnabled = prefs.getBoolean("popupEnabled", d.popupEnabled),
            soundEnabled = prefs.getBoolean("soundEnabled", d.soundEnabled),
            warnSound = prefs.getString("warnSound", null),
            maxSound = prefs.getString("maxSound", null),
            soundStream = prefs.getInt("soundStream", d.soundStream),
            repeatSound = prefs.getBoolean("repeatSound", d.repeatSound),
            // old installs may still hold the removed Accessibility method (2)
            stopMethod = prefs.getInt("stopMethod", d.stopMethod).let { if (it == 2) METHOD_OPEN else it },
            fallback = prefs.getBoolean("fallback", d.fallback),
            graceSeconds = prefs.getInt("graceSeconds", d.graceSeconds),
            repeatMinutes = prefs.getInt("repeatMinutes", d.repeatMinutes),
            startOnBoot = prefs.getBoolean("startOnBoot", d.startOnBoot),
            themeMode = prefs.getInt("themeMode", d.themeMode),
            language = prefs.getInt("language", d.language),
        )
        val history = (prefs.getString("history", "") ?: "")
            .split(';')
            .mapNotNull { item ->
                val i = item.lastIndexOf(':')
                if (i <= 0) null else item.substring(i + 1).toLongOrNull()?.let { item.substring(0, i) to it }
            }
        _usage.value = UsageState(
            day = prefs.getString("day", "") ?: "",
            bytes = prefs.getLong("bytes", 0L),
            history = history,
        )
        _direct.value = prefs.getInt("directState", 0)
        ready = true
    }

    @Synchronized
    fun updateSettings(block: (AppSettings) -> AppSettings) {
        val old = _settings.value
        val new = block(old)
        prefs.edit()
            .putInt("warnMB", new.warnMB)
            .putInt("maxMB", new.maxMB)
            .putBoolean("monitoring", new.monitoring)
            .putBoolean("warnEnabled", new.warnEnabled)
            .putBoolean("maxEnabled", new.maxEnabled)
            .putBoolean("popupEnabled", new.popupEnabled)
            .putBoolean("soundEnabled", new.soundEnabled)
            .putString("warnSound", new.warnSound)
            .putString("maxSound", new.maxSound)
            .putInt("soundStream", new.soundStream)
            .putBoolean("repeatSound", new.repeatSound)
            .putInt("stopMethod", new.stopMethod)
            .putBoolean("fallback", new.fallback)
            .putInt("graceSeconds", new.graceSeconds)
            .putInt("repeatMinutes", new.repeatMinutes)
            .putBoolean("startOnBoot", new.startOnBoot)
            .putInt("themeMode", new.themeMode)
            .putInt("language", new.language)
            .apply()
        // When monitoring is switched off, forget the baseline so that traffic
        // used while paused is not added to today's counter later.
        if (old.monitoring && !new.monitoring) { lastTotal = -1L; lastMobile = -1L }
        _settings.value = new
    }

    @Synchronized
    fun setUsage(u: UsageState) {
        prefs.edit()
            .putString("day", u.day)
            .putLong("bytes", u.bytes)
            .putString("history", u.history.joinToString(";") { "${it.first}:${it.second}" })
            .apply()
        _usage.value = u
    }

    fun setDirect(v: Int) {
        prefs.edit().putInt("directState", v).apply()
        _direct.value = v
    }

    // ---- engine internals (not shown in the UI) ----
    var lastTotal: Long
        get() = prefs.getLong("lastTotal", -1L)
        set(v) { prefs.edit().putLong("lastTotal", v).apply() }

    var lastMobile: Long
        get() = prefs.getLong("lastMobile", -1L)
        set(v) { prefs.edit().putLong("lastMobile", v).apply() }

    /** SystemClock.elapsedRealtime() of the previous counter reading (restarts at 0 on reboot) */
    var lastTickElapsed: Long
        get() = prefs.getLong("lastTickElapsed", 0L)
        set(v) { prefs.edit().putLong("lastTickElapsed", v).apply() }

    var historyKey: String
        get() = prefs.getString("historyKey", "") ?: ""
        set(v) { prefs.edit().putString("historyKey", v).apply() }

    /** when Wi-Fi came back on after being stopped (0 = not connected / not counting) */
    var wifiBackAt: Long
        get() = prefs.getLong("wifiBackAt", 0L)
        set(v) { prefs.edit().putLong("wifiBackAt", v).apply() }

    var warnAlerted: Boolean
        get() = prefs.getBoolean("warnAlerted", false)
        set(v) { prefs.edit().putBoolean("warnAlerted", v).apply() }

    var lastMaxAlertAt: Long
        get() = prefs.getLong("lastMaxAlertAt", 0L)
        set(v) { prefs.edit().putLong("lastMaxAlertAt", v).apply() }
}
