package app.enervue.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.enervue.domain.SiteConfig
import app.enervue.domain.UserPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "enervue")

data class AppState(
    val sites: List<SiteConfig>,
    val activeSno: String?,
    val prefs: UserPrefs,
) {
    val activeSite: SiteConfig? get() = sites.firstOrNull { it.sno == activeSno } ?: sites.firstOrNull()
}

/** Persists the sites configured during setup plus user preferences. */
class SiteStore(context: Context) {
    private val store = context.applicationContext.dataStore
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val sitesSerializer = ListSerializer(SiteConfig.serializer())

    private object Keys {
        val sites = stringPreferencesKey("sites")
        val active = stringPreferencesKey("active_sno")
        val prefs = stringPreferencesKey("prefs")
    }

    val state: Flow<AppState> = store.data.map { p ->
        AppState(
            sites = p[Keys.sites]?.let { runCatching { json.decodeFromString(sitesSerializer, it) }.getOrNull() }.orEmpty(),
            activeSno = p[Keys.active],
            prefs = p[Keys.prefs]?.let { runCatching { json.decodeFromString(UserPrefs.serializer(), it) }.getOrNull() } ?: UserPrefs(),
        )
    }.distinctUntilChanged()

    suspend fun current(): AppState = state.first()

    /** Adds or replaces the site with the same serial number and makes it active. */
    suspend fun upsert(site: SiteConfig) = store.edit { p ->
        val existing = p[Keys.sites]?.let { runCatching { json.decodeFromString(sitesSerializer, it) }.getOrNull() }.orEmpty()
        val updated = existing.filterNot { it.sno == site.sno } + site
        p[Keys.sites] = json.encodeToString(sitesSerializer, updated)
        p[Keys.active] = site.sno
    }

    suspend fun remove(sno: String) = store.edit { p ->
        val existing = p[Keys.sites]?.let { runCatching { json.decodeFromString(sitesSerializer, it) }.getOrNull() }.orEmpty()
        val updated = existing.filterNot { it.sno == sno }
        p[Keys.sites] = json.encodeToString(sitesSerializer, updated)
        if (p[Keys.active] == sno) {
            updated.firstOrNull()?.let { p[Keys.active] = it.sno } ?: p.remove(Keys.active)
        }
    }

    suspend fun setActive(sno: String) = store.edit { it[Keys.active] = sno }

    suspend fun updatePrefs(transform: (UserPrefs) -> UserPrefs) = store.edit { p ->
        val current = p[Keys.prefs]?.let { runCatching { json.decodeFromString(UserPrefs.serializer(), it) }.getOrNull() } ?: UserPrefs()
        p[Keys.prefs] = json.encodeToString(UserPrefs.serializer(), transform(current))
    }
}
