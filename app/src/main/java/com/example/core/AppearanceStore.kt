package com.example.core

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class AppAppearance(val displayLabel: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System"),
}

private val Context.omniAppearanceStore by preferencesDataStore(name = "omni_appearance_prefs")
private val APPEARANCE_KEY = stringPreferencesKey("appearance_mode")

class AppearanceStore(private val appContext: Context) {
    val appearanceFlow: Flow<AppAppearance> = appContext.omniAppearanceStore.data.map { prefs ->
        val stored = prefs[APPEARANCE_KEY]
        AppAppearance.entries.firstOrNull { it.name == stored } ?: AppAppearance.DARK
    }

    suspend fun saveAppearance(mode: AppAppearance) {
        appContext.omniAppearanceStore.edit { prefs ->
            prefs[APPEARANCE_KEY] = mode.name
        }
    }
}
