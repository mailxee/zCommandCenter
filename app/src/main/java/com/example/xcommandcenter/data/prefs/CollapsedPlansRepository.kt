package com.example.xcommandcenter.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Persists which plans are collapsed in the Plans tab (or, under [IDEAS_KEY], which ideas in the
 * Ideas tab). Ids of deleted items may linger; they match nothing, so they are harmless.
 */
class CollapsedPlansRepository(private val context: Context, name: String = KEY) {
    private val key = stringSetPreferencesKey(name)

    val collapsed: Flow<Set<Long>> = context.settingsStore.data.map { prefs ->
        prefs[key].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    suspend fun setCollapsed(planId: Long, collapsed: Boolean) {
        context.settingsStore.edit { prefs ->
            val current = prefs[key].orEmpty()
            prefs[key] = if (collapsed) current + planId.toString() else current - planId.toString()
        }
    }

    /** Collapses or expands all of [ids] at once. */
    suspend fun setAll(ids: Set<Long>, collapsed: Boolean) {
        val names = ids.map { it.toString() }.toSet()
        context.settingsStore.edit { prefs ->
            val current = prefs[key].orEmpty()
            prefs[key] = if (collapsed) current + names else current - names
        }
    }

    companion object {
        const val KEY = "collapsed_plans"
        const val IDEAS_KEY = "collapsed_ideas"
    }
}
