package com.maysk.gallery.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "maysk_settings")

object Keys {
    val PRESET = stringPreferencesKey("preset")
    val COLUMNS = intPreferencesKey("columns")
    val CORNER = intPreferencesKey("corner")
    val GLASS = floatPreferencesKey("glass")
    val SHADOW = intPreferencesKey("shadow")
    val ANIM = stringPreferencesKey("anim")
    val ALBUM_VIEW = stringPreferencesKey("album_view")
    val NAV_TOP = booleanPreferencesKey("nav_top")
    val FONT = floatPreferencesKey("font")
    val DOCK_STYLE = stringPreferencesKey("dock_style")
    val DOCK_COLOR = intPreferencesKey("dock_color")
    val DOCK_LABELS = booleanPreferencesKey("dock_labels")
    val DOCK_HEIGHT = intPreferencesKey("dock_height")
    val AUTO_UPDATE = booleanPreferencesKey("auto_update")
    val FAVORITES = stringSetPreferencesKey("favorites")
    val ACCENT = intPreferencesKey("accent")
    val BG_IMAGE = stringPreferencesKey("bg_image")
    val TEXT_COLOR = intPreferencesKey("text_color")
    val FROST = floatPreferencesKey("frost")
    val COVERS = List(5) { stringPreferencesKey("cover$it") }

    val SHOW_DATES = booleanPreferencesKey("show_dates")
    val GROUP_BY_DATE = booleanPreferencesKey("group_by_date")
    val CONFIRM_DELETE = booleanPreferencesKey("confirm_delete")
    val LOCK_ON_BACKGROUND = booleanPreferencesKey("lock_on_background")
    val BIOMETRIC_UNLOCK = booleanPreferencesKey("biometric_unlock")
    val HIDE_NOTIFICATION_CONTENT = booleanPreferencesKey("hide_notification_content")
    val TRASH_RETENTION = intPreferencesKey("trash_retention_days")
    val MEMORIES_ENABLED = booleanPreferencesKey("memories_enabled")
    val MEMORIES_NOTIFICATIONS = booleanPreferencesKey("memories_notifications")
    val WIDGET_RANDOM = booleanPreferencesKey("widget_random")
    val WIDGET_BLUR = booleanPreferencesKey("widget_blur")
    val SLIDESHOW_SECONDS = intPreferencesKey("slideshow_seconds")
    val DUPLICATE_SCAN = booleanPreferencesKey("duplicate_scan_enabled")
    val AUTO_BACKUP = booleanPreferencesKey("auto_backup_enabled")
    val LANGUAGE = stringPreferencesKey("language")
    val DATE_FORMAT = stringPreferencesKey("date_format")
}

class SettingsRepository(private val context: Context) {

    val flow: Flow<UiSettings> = context.dataStore.data.map { p ->
        val d = UiSettings()
        UiSettings(
            preset = enumOr(p[Keys.PRESET], d.preset),
            columns = (p[Keys.COLUMNS] ?: d.columns).coerceIn(2, 8),
            cornerPercent = (p[Keys.CORNER] ?: d.cornerPercent).coerceIn(0, 80),
            glassAlpha = (p[Keys.GLASS] ?: d.glassAlpha).coerceIn(0.2f, 1f),
            shadow = (p[Keys.SHADOW] ?: d.shadow).coerceIn(0, 3),
            animation = enumOr(p[Keys.ANIM], d.animation),
            albumView = enumOr(p[Keys.ALBUM_VIEW], d.albumView),
            navTop = p[Keys.NAV_TOP] ?: d.navTop,
            fontScale = (p[Keys.FONT] ?: d.fontScale).coerceIn(0.8f, 1.6f),
            dockStyle = enumOr(p[Keys.DOCK_STYLE], d.dockStyle),
            dockColor = p[Keys.DOCK_COLOR] ?: d.dockColor,
            dockShowLabels = p[Keys.DOCK_LABELS] ?: d.dockShowLabels,
            dockHeight = (p[Keys.DOCK_HEIGHT] ?: d.dockHeight).coerceIn(60, 140),
            autoUpdate = p[Keys.AUTO_UPDATE] ?: d.autoUpdate,
            favorites = p[Keys.FAVORITES] ?: d.favorites,
            covers = Keys.COVERS.map { p[it] ?: "" },
            accent = p[Keys.ACCENT] ?: d.accent,
            bgImage = p[Keys.BG_IMAGE] ?: d.bgImage,
            textColor = p[Keys.TEXT_COLOR] ?: d.textColor,
            frost = (p[Keys.FROST] ?: d.frost).coerceIn(0f, 1f),

            showDates = p[Keys.SHOW_DATES] ?: d.showDates,
            groupByDate = p[Keys.GROUP_BY_DATE] ?: d.groupByDate,
            confirmDelete = p[Keys.CONFIRM_DELETE] ?: d.confirmDelete,
            lockOnBackground = p[Keys.LOCK_ON_BACKGROUND] ?: d.lockOnBackground,
            biometricUnlock = p[Keys.BIOMETRIC_UNLOCK] ?: d.biometricUnlock,
            hideNotificationContent = p[Keys.HIDE_NOTIFICATION_CONTENT] ?: d.hideNotificationContent,
            trashRetentionDays = (p[Keys.TRASH_RETENTION] ?: d.trashRetentionDays).coerceIn(7, 90),
            memoriesEnabled = p[Keys.MEMORIES_ENABLED] ?: d.memoriesEnabled,
            memoriesNotifications = p[Keys.MEMORIES_NOTIFICATIONS] ?: d.memoriesNotifications,
            widgetRandom = p[Keys.WIDGET_RANDOM] ?: d.widgetRandom,
            widgetBlur = p[Keys.WIDGET_BLUR] ?: d.widgetBlur,
            slideshowSeconds = (p[Keys.SLIDESHOW_SECONDS] ?: d.slideshowSeconds).coerceIn(2, 15),
            duplicateScanEnabled = p[Keys.DUPLICATE_SCAN] ?: d.duplicateScanEnabled,
            autoBackupEnabled = p[Keys.AUTO_BACKUP] ?: d.autoBackupEnabled,
            language = p[Keys.LANGUAGE] ?: d.language,
            dateFormat = p[Keys.DATE_FORMAT] ?: d.dateFormat,
        )
    }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }

    /** «Сбросить до оригинала»: внешний вид и свои картинки; избранное и автообновление остаются. */
    suspend fun resetLook() {
        context.dataStore.edit { p ->
            listOf(Keys.PRESET, Keys.COLUMNS, Keys.CORNER, Keys.GLASS, Keys.SHADOW, Keys.ANIM,
                Keys.ALBUM_VIEW, Keys.NAV_TOP, Keys.FONT, Keys.ACCENT, Keys.BG_IMAGE, Keys.TEXT_COLOR, Keys.FROST,
                Keys.DOCK_STYLE, Keys.DOCK_COLOR, Keys.DOCK_LABELS, Keys.DOCK_HEIGHT).forEach { p.remove(it) }
            Keys.COVERS.forEach { p.remove(it) }

        }
    }

    suspend fun toggleFavorite(key: String) {
        context.dataStore.edit { p ->
            val cur = p[Keys.FAVORITES] ?: emptySet()
            p[Keys.FAVORITES] = if (key in cur) cur - key else cur + key
        }
    }

    /** Массово добавить/убрать из избранного одной записью, без переключения туда-обратно. */
    suspend fun setFavorites(keys: Collection<String>, favorite: Boolean) {
        if (keys.isEmpty()) return
        context.dataStore.edit { p ->
            val cur = p[Keys.FAVORITES] ?: emptySet()
            p[Keys.FAVORITES] = if (favorite) cur + keys else cur - keys.toSet()
        }
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default
}
