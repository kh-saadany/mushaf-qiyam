package com.mushafqiyam.search

import android.content.Context
import org.json.JSONArray

/**
 * Manages persisted recent search queries (newest-first, deduplicated, capped at 5 entries).
 */
object SearchHistoryManager {

    private const val PREFS_NAME = "mushaf_prefs"
    private const val KEY_RECENT_SEARCHES = "recent_search_queries_v1"
    const val MAX_RECENT_SEARCHES = 5

    fun loadRecentSearches(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        return try {
            val json = JSONArray(raw)
            val result = ArrayList<String>(minOf(json.length(), MAX_RECENT_SEARCHES))
            for (i in 0 until json.length()) {
                val item = json.optString(i, "").trim()
                if (item.isNotBlank() && item !in result) {
                    result.add(item)
                    if (result.size >= MAX_RECENT_SEARCHES) break
                }
            }
            result
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun addSearchQuery(context: Context, rawQuery: String): List<String> {
        val current = loadRecentSearches(context)
        val updated = addQueryToList(current, rawQuery, MAX_RECENT_SEARCHES)
        if (updated != current) {
            saveRecentSearches(context, updated)
        }
        return updated
    }

    fun removeSearchQuery(context: Context, query: String): List<String> {
        val current = loadRecentSearches(context)
        val updated = removeQueryFromList(current, query)
        saveRecentSearches(context, updated)
        return updated
    }

    fun clearAll(context: Context): List<String> {
        saveRecentSearches(context, emptyList())
        return emptyList()
    }

    internal fun addQueryToList(
        current: List<String>,
        rawQuery: String,
        maxItems: Int = MAX_RECENT_SEARCHES
    ): List<String> {
        val trimmed = rawQuery.trim().replace(Regex("\\s+"), " ")
        if (trimmed.length < 2) return current
        val result = ArrayList<String>(maxItems)
        result.add(trimmed)
        for (existing in current) {
            if (existing != trimmed) {
                result.add(existing)
                if (result.size >= maxItems) break
            }
        }
        return result
    }

    internal fun removeQueryFromList(current: List<String>, query: String): List<String> {
        return current.filter { it != query }
    }

    private fun saveRecentSearches(context: Context, items: List<String>) {
        val json = JSONArray()
        items.take(MAX_RECENT_SEARCHES).forEach { json.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECENT_SEARCHES, json.toString())
            .apply()
    }
}
