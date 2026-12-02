package org.stypox.dicio.gar.web

import android.content.Context

/** Values a routine types but does not keep in its steps (passwords), in the app's own storage. */
class WebSecrets(context: Context) {
    private val prefs = context.getSharedPreferences("gar_web_secrets", Context.MODE_PRIVATE)
    operator fun get(key: String): String? = prefs.getString(key, null)
    operator fun set(key: String, value: String) = prefs.edit().putString(key, value).apply()
}
