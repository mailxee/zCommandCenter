package com.example.xcommandcenter.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How many new ideas the Revise tab brings in a day (§2.86). */
class RevisionPrefsRepository(private val context: Context) {
    private val key = intPreferencesKey("revision_new_per_day")

    val newPerDay: Flow<Int> = context.settingsStore.data.map { it[key]?.takeIf { n -> n in CHOICES } ?: DEFAULT }

    suspend fun setNewPerDay(n: Int) {
        context.settingsStore.edit { it[key] = n }
    }

    companion object {
        const val DEFAULT = 5
        val CHOICES = listOf(3, 5, 10, 20, 50)
    }
}
