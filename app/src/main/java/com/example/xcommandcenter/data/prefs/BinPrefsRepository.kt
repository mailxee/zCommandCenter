package com.example.xcommandcenter.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How many days the recycle bin keeps what was deleted (§2.83). */
class BinPrefsRepository(private val context: Context) {
    private val daysKey = intPreferencesKey("bin_days")

    val days: Flow<Int> = context.settingsStore.data.map { prefs -> prefs[daysKey]?.takeIf { it in CHOICES } ?: DEFAULT_DAYS }

    suspend fun setDays(days: Int) {
        context.settingsStore.edit { it[daysKey] = days }
    }

    companion object {
        const val DEFAULT_DAYS = 30

        /** The lengths offered in Settings. */
        val CHOICES = listOf(7, 14, 30, 60, 90, 180, 365)
    }
}
