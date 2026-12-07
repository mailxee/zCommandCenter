package com.example.xcommandcenter.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.example.xcommandcenter.domain.TaskArchive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Archiving tasks (§2.92): after how many days untouched, and whether the Archived chip starts switched off. */
class ArchivePrefsRepository(private val context: Context) {
    private val daysKey = intPreferencesKey("archive_days")
    private val hiddenKey = booleanPreferencesKey("archive_hidden")

    val days: Flow<Int> = context.settingsStore.data.map { it[daysKey]?.takeIf { d -> d in TaskArchive.CHOICES } ?: TaskArchive.DEFAULT_DAYS }

    /** The Tasks tab starts with the Archived tag switched off (crossed out), so archived tasks are hidden. */
    val hiddenByDefault: Flow<Boolean> = context.settingsStore.data.map { it[hiddenKey] ?: true }

    suspend fun setDays(days: Int) {
        context.settingsStore.edit { it[daysKey] = days }
    }

    suspend fun setHiddenByDefault(hidden: Boolean) {
        context.settingsStore.edit { it[hiddenKey] = hidden }
    }
}
