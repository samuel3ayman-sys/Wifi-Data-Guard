package com.samuel.wifidataguard

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** English / Arabic support. The language can be chosen in Settings (or follow the phone). */
object Lang {
    private var systemLocale: Locale = Locale.getDefault()
    private var captured = false

    @Synchronized
    fun init() {
        if (!captured) {
            systemLocale = Locale.getDefault()
            captured = true
        }
    }

    fun locale(): Locale {
        init()
        return when (Store.settings.value.language) {
            1 -> Locale.ENGLISH
            2 -> Locale("ar")
            else -> systemLocale
        }
    }

    fun isArabic(): Boolean = locale().language == "ar"

    /** Context whose resources, layout direction and default locale follow the chosen language. */
    fun wrap(base: Context): Context {
        try {
            Store.init(base)
        } catch (_: Exception) {
        }
        val loc = locale()
        Locale.setDefault(loc)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return base.createConfigurationContext(cfg)
    }
}

/** Pick the English or Arabic text. */
fun tr(en: String, ar: String): String = if (Lang.isArabic()) ar else en
