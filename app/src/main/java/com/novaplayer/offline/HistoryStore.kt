package com.novaplayer.offline

import android.content.Context
import android.net.Uri
import org.json.JSONArray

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

    companion object {
        private const val KEY_HISTORY = "history_uris_json"
        private const val KEY_FAVORITES = "favorite_uris"
    }
}