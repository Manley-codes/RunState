package com.runstate.mobile.settings

import android.content.Context
import android.content.SharedPreferences

/** A presentation preference, resolved once at countdown entry and kept for that run. */
internal enum class RunAppearance {
    // Keep persisted names stable while Settings presents Light and Dark.
    AUTO, DAY, NIGHT;

    fun isDay(hour: Int): Boolean {
        require(hour in 0..23) { "A local hour must be between 0 and 23." }
        return when (this) {
            AUTO -> hour in 7..18
            DAY -> true
            NIGHT -> false
        }
    }
}

/** Temporary, runner-selectable Active Run player treatments. Neither grants music consent. */
internal enum class RunMusicPlayerLayout { HEADPHONES, ALBUM }

/** Static Start artwork only; changing it does not change location or recording behavior. */
internal enum class StartBackground { HERMANN_PARK, HOUSTON_TRAILS }

/** Distances remain mile-based, matching the existing whole-mile pace and time updates. */
internal enum class DistanceAnnouncementCadence(val quarterMiles: Int) {
    QUARTER_MILE(1), HALF_MILE(2), EVERY_MILE(4)
}

internal const val RUNNER_NAME_MAX_LENGTH = 40

/** A local greeting name, never a provider credential or part of a reflection request. */
internal fun normalizeRunnerName(value: String): String = value
    .replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim()
    .let { cleaned ->
        val end = cleaned.offsetByCodePoints(0,
            cleaned.codePointCount(0, cleaned.length).coerceAtMost(RUNNER_NAME_MAX_LENGTH))
        cleaned.substring(0, end)
    }

/** Choices made by the runner, separate from Android permission grants and individual runs. */
internal data class RunPreferences(
    val observeMusic: Boolean = false,
    val shareMusicInReflection: Boolean = false,
    val musicSetupComplete: Boolean = false,
    val captureWeather: Boolean = false,
    val findSongSnippets: Boolean = false,
    val distanceAnnouncements: Boolean = true,
    val appearance: RunAppearance = RunAppearance.NIGHT,
    val musicPlayerLayout: RunMusicPlayerLayout = RunMusicPlayerLayout.HEADPHONES,
    val cloudReflectionsEnabled: Boolean = true,
    val startBackground: StartBackground = StartBackground.HERMANN_PARK,
    /** null means never set; empty means the runner deliberately chose no name. */
    val runnerName: String? = null,
    val distanceAnnouncementCadence: DistanceAnnouncementCadence = DistanceAnnouncementCadence.EVERY_MILE
) {
    init {
        require(!shareMusicInReflection || observeMusic) {
            "Music sharing requires music observation."
        }
        require(!findSongSnippets || shareMusicInReflection) {
            "Song timing lookup requires music reflection sharing."
        }
    }
}

/** Call on an I/O dispatcher. A failed read or commit must not be presented as saved consent. */
internal interface RunPreferencesStore {
    fun load(): RunPreferences
    fun save(preferences: RunPreferences)
}

/** Small storage boundary keeps defaults, validation and failure behavior testable without Android. */
internal interface RunPreferenceValues {
    fun readBoolean(key: String): Boolean?
    fun readString(key: String): String?
    fun commit(values: Map<String, Boolean>, strings: Map<String, String?>): Boolean
}

internal class StoredRunPreferences(
    private val values: RunPreferenceValues
) : RunPreferencesStore {
    override fun load(): RunPreferences = storageOperation {
        val observeMusic = values.readBoolean(OBSERVE_MUSIC) ?: false
        RunPreferences(
            observeMusic = observeMusic,
            // An inconsistent old/corrupted combination never grants sharing by itself.
            shareMusicInReflection = observeMusic &&
                (values.readBoolean(SHARE_MUSIC_IN_REFLECTION) ?: false),
            musicSetupComplete = values.readBoolean(MUSIC_SETUP_COMPLETE) ?: false,
            captureWeather = values.readBoolean(CAPTURE_WEATHER) ?: false,
            findSongSnippets = observeMusic && (values.readBoolean(SHARE_MUSIC_IN_REFLECTION) ?: false) &&
                (values.readBoolean(FIND_SONG_SNIPPETS) ?: false),
            distanceAnnouncements = values.readBoolean(DISTANCE_ANNOUNCEMENTS) ?: true,
            distanceAnnouncementCadence = values.readString(DISTANCE_ANNOUNCEMENT_CADENCE)?.let { stored ->
                DistanceAnnouncementCadence.entries.firstOrNull { it.name == stored }
            } ?: DistanceAnnouncementCadence.EVERY_MILE,
            appearance = values.readString(RUN_APPEARANCE)?.let { stored ->
                RunAppearance.entries.firstOrNull { it.name == stored }
            } ?: RunAppearance.NIGHT,
            musicPlayerLayout = values.readString(MUSIC_PLAYER_LAYOUT)?.let { stored ->
                RunMusicPlayerLayout.entries.firstOrNull { it.name == stored }
            } ?: RunMusicPlayerLayout.HEADPHONES,
            cloudReflectionsEnabled = values.readBoolean(CLOUD_REFLECTIONS) ?: true,
            startBackground = values.readString(START_BACKGROUND)?.let { stored ->
                StartBackground.entries.firstOrNull { it.name == stored }
            } ?: StartBackground.HERMANN_PARK,
            runnerName = values.readString(RUNNER_NAME)?.let(::normalizeRunnerName)
        )
    }

    override fun save(preferences: RunPreferences) = storageOperation {
        check(values.commit(mapOf(
            OBSERVE_MUSIC to preferences.observeMusic,
            SHARE_MUSIC_IN_REFLECTION to preferences.shareMusicInReflection,
            MUSIC_SETUP_COMPLETE to preferences.musicSetupComplete,
            CAPTURE_WEATHER to preferences.captureWeather,
            FIND_SONG_SNIPPETS to preferences.findSongSnippets,
            DISTANCE_ANNOUNCEMENTS to preferences.distanceAnnouncements,
            CLOUD_REFLECTIONS to preferences.cloudReflectionsEnabled
        ), mapOf(RUN_APPEARANCE to preferences.appearance.name,
            DISTANCE_ANNOUNCEMENT_CADENCE to preferences.distanceAnnouncementCadence.name,
            MUSIC_PLAYER_LAYOUT to preferences.musicPlayerLayout.name,
            START_BACKGROUND to preferences.startBackground.name,
            RUNNER_NAME to preferences.runnerName?.let(::normalizeRunnerName))))
    }

    private inline fun <T> storageOperation(operation: () -> T): T = try {
        operation()
    } catch (failure: Exception) {
        throw IllegalStateException("Run preferences could not be read or saved.")
    }

    private companion object {
        const val OBSERVE_MUSIC = "observe_music"
        const val SHARE_MUSIC_IN_REFLECTION = "share_music_in_reflection"
        const val MUSIC_SETUP_COMPLETE = "music_setup_complete"
        const val CAPTURE_WEATHER = "capture_weather"
        const val FIND_SONG_SNIPPETS = "find_song_snippets"
        const val DISTANCE_ANNOUNCEMENTS = "distance_announcements"
        const val DISTANCE_ANNOUNCEMENT_CADENCE = "distance_announcement_cadence"
        const val CLOUD_REFLECTIONS = "cloud_reflections_enabled"
        const val RUN_APPEARANCE = "run_appearance"
        const val MUSIC_PLAYER_LAYOUT = "music_player_layout"
        const val START_BACKGROUND = "start_background"
        const val RUNNER_NAME = "runner_name"
    }
}

/** Contains nonsecret choices only. Sample/demo mode intentionally has no persistent preference. */
internal class AndroidRunPreferencesStore(
    context: Context,
    /** Override only in isolated tests; production always uses the default file. */
    preferencesName: String = "run_preferences"
) : RunPreferencesStore by
    StoredRunPreferences(AndroidRunPreferenceValues(
        context.applicationContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    ))

private class AndroidRunPreferenceValues(
    private val preferences: SharedPreferences
) : RunPreferenceValues {
    override fun readBoolean(key: String): Boolean? =
        if (preferences.contains(key)) preferences.getBoolean(key, false) else null

    override fun readString(key: String): String? =
        if (preferences.contains(key)) preferences.getString(key, null) else null

    override fun commit(values: Map<String, Boolean>, strings: Map<String, String?>): Boolean {
        val editor = preferences.edit()
        values.forEach { (key, value) -> editor.putBoolean(key, value) }
        strings.forEach { (key, value) ->
            if (value == null) editor.remove(key) else editor.putString(key, value)
        }
        return editor.commit()
    }
}
