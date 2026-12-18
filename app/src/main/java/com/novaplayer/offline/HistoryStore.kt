package com.novaplayer.offline

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

internal data class PlaybackBookmark(
    val positionMs: Long,
    val durationMs: Long
)

internal class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("nova_player_preferences", Context.MODE_PRIVATE)

    fun add(uri: Uri) {
        val key = uri.toString()
        val history = historyUris().toMutableList()
        history.remove(key)
        history.add(key)
        while (history.size > 100) history.removeAt(0)
        val json = JSONArray()
        history.forEach { json.put(it) }
        prefs.edit().putString(KEY_HISTORY, json.toString()).apply()
    }

    fun historyUris(): List<String> {
        val raw = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val value = array.optString(index)
                    if (value.isNotBlank()) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun favorites(): MutableSet<String> =
        prefs.getStringSet(KEY_FAVORITES, emptySet())?.toMutableSet() ?: mutableSetOf()

    fun toggleFavorite(uri: Uri): Boolean {
        val favorites = favorites()
        val key = uri.toString()
        val isFavorite = if (favorites.contains(key)) {
            favorites.remove(key)
            false
        } else {
            favorites.add(key)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITES, favorites).apply()
        return isFavorite
    }

    fun savePlaybackPosition(uri: Uri, positionMs: Long, durationMs: Long) {
        val positions = readPositions()
        positions.put(uri.toString(), JSONObject().apply {
            put("position", positionMs.coerceAtLeast(0L))
            put("duration", durationMs.coerceAtLeast(0L))
        })
        prefs.edit().putString(KEY_POSITIONS, positions.toString()).apply()
    }

    fun playbackBookmark(uri: Uri): PlaybackBookmark? {
        val item = readPositions().optJSONObject(uri.toString()) ?: return null
        val position = item.optLong("position", 0L)
        val duration = item.optLong("duration", 0L)
        if (position < 15_000L) return null
        if (duration > 0L && duration - position < 15_000L) return null
        return PlaybackBookmark(position, duration)
    }

    fun clearPlaybackPosition(uri: Uri) {
        val positions = readPositions()
        positions.remove(uri.toString())
        prefs.edit().putString(KEY_POSITIONS, positions.toString()).apply()
    }

    private fun readPositions(): JSONObject {
        val raw = prefs.getString(KEY_POSITIONS, "{}") ?: "{}"
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    companion object {
        private const val KEY_HISTORY = "history_uris_json"
        private const val KEY_FAVORITES = "favorite_uris"
        private const val KEY_POSITIONS = "playback_positions"
    }
}
