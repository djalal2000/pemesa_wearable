package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Persist the controlling phone's last language, independently of the watch system locale. */
internal object WatchLanguage {
    private const val PREFS = "pemesa_presentation"
    private const val KEY = "language"
    private var cachedLanguage: String? = null
    private var cachedContext: Context? = null

    fun get(context: Context): String =
        validPresentationLanguage(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "en").orEmpty()) ?: "en"

    fun set(context: Context, requested: String): Boolean {
        val language = validPresentationLanguage(requested) ?: return false
        if (get(context) == language) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language).apply()
        return true
    }

    @Synchronized
    fun text(context: Context, id: Int, vararg args: Any): String {
        val language = get(context)
        val localized = cachedContext?.takeIf { cachedLanguage == language } ?: run {
            val app = context.applicationContext
            val config = Configuration(app.resources.configuration)
            config.setLocale(Locale.forLanguageTag(language))
            app.createConfigurationContext(config).also {
                cachedContext = it
                cachedLanguage = language
            }
        }
        return if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    }

    fun notification(context: Context, message: String): String = when (message) {
        "Preparing collection" -> text(context, R.string.notice_preparing)
        "Collection paused" -> text(context, R.string.notice_paused)
        "Collection in progress" -> text(context, R.string.notice_running)
        "Sending remaining data to InfluxDB" -> text(context, R.string.notice_sending)
        "Ready for collection" -> text(context, R.string.notice_ready)
        else -> message
    }
}
