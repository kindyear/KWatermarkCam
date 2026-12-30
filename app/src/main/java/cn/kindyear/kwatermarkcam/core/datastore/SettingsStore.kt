package cn.kindyear.kwatermarkcam.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import cn.kindyear.kwatermarkcam.domain.model.AppSettings
import cn.kindyear.kwatermarkcam.domain.model.LocationDisplay
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal fun locationDisplayFor(stored: String?): LocationDisplay =
    if (stored == null) LocationDisplay.COORDINATES
    else LocationDisplay.entries.firstOrNull { it.name == stored } ?: LocationDisplay.NEARBY_NAME

private val Context.appDataStore by preferencesDataStore("settings")

/** Single DataStore instance. Edit individual keys to avoid concurrent lost updates. */
@Singleton
class SettingsStore @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.appDataStore
    val settings: Flow<AppSettings> =
        store.data.map { p ->
            AppSettings(
                initialPermissionsHandled =
                    p[booleanPreferencesKey("initial_permissions")] ?: false,
                theme =
                    p[stringPreferencesKey("theme")]?.takeIf {
                        it in listOf("light", "dark", "system")
                    } ?: "system",
                dynamicColor = p[booleanPreferencesKey("dynamic")] ?: false,
                accent = p[intPreferencesKey("accent")] ?: 0,
                frontCamera = p[booleanPreferencesKey("front")] ?: false,
                wideAspect = p[booleanPreferencesKey("wide")] ?: false,
                flash =
                    p[stringPreferencesKey("flash")]?.takeIf { it in listOf("off", "on", "auto") }
                        ?: "off",
                grid = p[booleanPreferencesKey("grid")] ?: false,
                watermark = p[booleanPreferencesKey("watermark")] ?: true,
                location = p[booleanPreferencesKey("location")] ?: false,
                templateId = p[stringPreferencesKey("template")] ?: "construction-default",
                presetId = p[stringPreferencesKey("preset")] ?: "",
                locationDisplay = locationDisplayFor(p[stringPreferencesKey("location_display")]),
            )
        }

    suspend fun appearance(theme: String?, dynamic: Boolean?, accent: Int?) =
        store.edit {
            if (theme != null) it[stringPreferencesKey("theme")] = theme
            if (dynamic != null) it[booleanPreferencesKey("dynamic")] = dynamic
            if (accent != null) it[intPreferencesKey("accent")] = accent
        }

    suspend fun boolean(key: String, value: Boolean) {
        store.edit { it[booleanPreferencesKey(key)] = value }
    }

    suspend fun text(key: String, value: String) {
        store.edit { it[stringPreferencesKey(key)] = value }
    }

    suspend fun select(templateId: String, presetId: String, show: Boolean? = null) {
        store.edit {
            if (show != null) it[booleanPreferencesKey("watermark")] = show
            it[stringPreferencesKey("template")] = templateId
            it[stringPreferencesKey("preset")] = presetId
        }
    }
}
