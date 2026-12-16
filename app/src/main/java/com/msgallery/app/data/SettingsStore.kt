package com.msgallery.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "msgallery_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val columns = intPreferencesKey("columns")
        val sort = stringPreferencesKey("sort")
        val albumSort = stringPreferencesKey("album_sort")
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val strip = booleanPreferencesKey("strip_exif_on_share")
        val lock = booleanPreferencesKey("app_lock")
        val showNames = booleanPreferencesKey("show_file_names")
        val hidden = stringSetPreferencesKey("hidden_albums")
    }

    val settings: Flow<Settings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            Settings(
                columns = (p[Keys.columns] ?: 3).coerceIn(2, 6),
                sort = runCatching { SortOrder.valueOf(p[Keys.sort] ?: "") }
                    .getOrDefault(SortOrder.TAKEN_NEWEST),
                albumSort = runCatching { AlbumSortOrder.valueOf(p[Keys.albumSort] ?: "") }
                    .getOrDefault(AlbumSortOrder.NEWEST),
                theme = runCatching { ThemeMode.valueOf(p[Keys.theme] ?: "") }
                    .getOrDefault(ThemeMode.SYSTEM),
                dynamicColor = p[Keys.dynamic] ?: true,
                stripExifOnShare = p[Keys.strip] ?: true,
                appLock = p[Keys.lock] ?: false,
                showNames = p[Keys.showNames] ?: false,
                hiddenAlbums = (p[Keys.hidden] ?: emptySet()).mapNotNull { it.toLongOrNull() }.toSet(),
            )
        }

    suspend fun setColumns(v: Int) { context.dataStore.edit { it[Keys.columns] = v } }
    suspend fun setSort(v: SortOrder) { context.dataStore.edit { it[Keys.sort] = v.name } }
    suspend fun setAlbumSort(v: AlbumSortOrder) { context.dataStore.edit { it[Keys.albumSort] = v.name } }
    suspend fun setTheme(v: ThemeMode) { context.dataStore.edit { it[Keys.theme] = v.name } }
    suspend fun setDynamicColor(v: Boolean) { context.dataStore.edit { it[Keys.dynamic] = v } }
    suspend fun setStripExif(v: Boolean) { context.dataStore.edit { it[Keys.strip] = v } }
    suspend fun setShowNames(v: Boolean) { context.dataStore.edit { it[Keys.showNames] = v } }
    suspend fun setAppLock(v: Boolean) { context.dataStore.edit { it[Keys.lock] = v } }
    suspend fun setHidden(v: Set<Long>) {
        context.dataStore.edit { it[Keys.hidden] = v.map { id -> id.toString() }.toSet() }
    }
}
