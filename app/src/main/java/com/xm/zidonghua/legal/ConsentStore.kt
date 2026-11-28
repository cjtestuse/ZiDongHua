package com.xm.zidonghua.legal

import android.content.Context
import androidx.core.content.edit

/** Separate from exported automation data: importing a scene cannot accept these documents. */
internal class ConsentStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun hasAcceptedCurrentVersion(): Boolean =
        preferences.getString(KEY_ACCEPTED_VERSION, null) == CURRENT_VERSION

    fun acceptCurrentVersion() {
        preferences.edit { putString(KEY_ACCEPTED_VERSION, CURRENT_VERSION) }
    }

    companion object {
        const val CURRENT_VERSION = "1.9"
        const val PREFERENCES_NAME = "legal_consent"
        const val KEY_ACCEPTED_VERSION = "accepted_version"
    }
}
