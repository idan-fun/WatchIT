package com.epgtoday.tv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.epgtoday.tv.model.EpgSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.epgDataStore: DataStore<Preferences> by preferencesDataStore(name = "epg_today_tv_prefs")

class PreferencesStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val sourcesFlow: Flow<List<EpgSource>> = context.epgDataStore.data.map { prefs ->
        val raw = prefs[KEY_EPG_SOURCES]
        if (raw.isNullOrBlank()) {
            defaultSources()
        } else {
            try {
                json.decodeFromString<List<EpgSource>>(raw)
            } catch (_: Exception) {
                defaultSources()
            }
        }
    }

    val bookmarksFlow: Flow<Set<String>> = context.epgDataStore.data.map { prefs ->
        prefs[KEY_BOOKMARKS] ?: emptySet()
    }

    val preferredGenresFlow: Flow<Set<String>> = context.epgDataStore.data.map { prefs ->
        prefs[KEY_PREFERRED_GENRES] ?: emptySet()
    }

    val omdbApiKeyFlow: Flow<String> = context.epgDataStore.data.map { prefs ->
        prefs[KEY_OMDB_API_KEY].orEmpty()
    }

    val selectedChannelsFlow: Flow<Set<String>> = context.epgDataStore.data.map { prefs ->
        prefs[KEY_SELECTED_CHANNELS] ?: emptySet()
    }

    suspend fun saveSources(sources: List<EpgSource>) {
        context.epgDataStore.edit { prefs ->
            prefs[KEY_EPG_SOURCES] = json.encodeToString(sources)
        }
    }

    suspend fun toggleBookmark(programId: String) {
        context.epgDataStore.edit { prefs ->
            val current = prefs[KEY_BOOKMARKS] ?: emptySet()
            prefs[KEY_BOOKMARKS] = if (programId in current) current - programId else current + programId
        }
    }

    suspend fun toggleBookmarkGroup(primaryId: String, groupIds: Set<String>) {
        context.epgDataStore.edit { prefs ->
            val current = prefs[KEY_BOOKMARKS] ?: emptySet()
            val anySaved = primaryId in current || groupIds.any { it in current }
            prefs[KEY_BOOKMARKS] = if (anySaved) {
                current - groupIds - primaryId
            } else {
                current + primaryId
            }
        }
    }

    suspend fun updatePreferredGenres(genres: Set<String>) {
        context.epgDataStore.edit { prefs ->
            prefs[KEY_PREFERRED_GENRES] = genres
        }
    }

    suspend fun saveSelectedChannels(channelKeys: Set<String>) {
        context.epgDataStore.edit { prefs ->
            prefs[KEY_SELECTED_CHANNELS] = channelKeys
        }
    }

    suspend fun saveOmdbApiKey(apiKey: String) {
        context.epgDataStore.edit { prefs ->
            val clean = apiKey.trim()
            if (clean.isEmpty()) {
                prefs.remove(KEY_OMDB_API_KEY)
            } else {
                prefs[KEY_OMDB_API_KEY] = clean
            }
        }
    }

    companion object {
        private val KEY_EPG_SOURCES = stringPreferencesKey("epg_sources_json")
        private val KEY_BOOKMARKS = stringSetPreferencesKey("bookmarked_program_ids")
        private val KEY_PREFERRED_GENRES = stringSetPreferencesKey("preferred_genres")
        private val KEY_SELECTED_CHANNELS = stringSetPreferencesKey("selected_channel_keys")
        private val KEY_OMDB_API_KEY = stringPreferencesKey("omdb_api_key")

        const val BUILTIN_SAMPLE_URL = "sample://builtin-today-epg"

        fun defaultSources(): List<EpgSource> = listOf(
            EpgSource(
                id = "builtin-sample",
                name = "Built-in Demo EPG (Today's Global Guide)",
                url = BUILTIN_SAMPLE_URL,
                enabled = true,
                isBuiltInSample = true
            )
        )
    }
}
