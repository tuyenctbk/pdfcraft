package com.example.ui.util

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/**
 * Persists per-document reading position, page bookmarks, and reader layout/theme preferences
 * offline in SharedPreferences without altering the Room database schema.
 */
class ReaderProgressStore private constructor(context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: ReaderProgressStore? = null

        fun getInstance(context: Context): ReaderProgressStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ReaderProgressStore(context.applicationContext).also { INSTANCE = it }
            }
        }

        private const val PREFS_NAME = "pdfcraft_reader_progress_prefs"
        private const val KEY_PREFIX_PAGE = "last_page_"
        private const val KEY_PREFIX_BOOKMARKS = "bookmarks_"
        private const val KEY_READING_MODE = "reader_reading_mode"
        private const val KEY_VERTICAL_SCROLL = "reader_vertical_scroll"
        private const val KEY_DUAL_PAGE_MODE = "reader_dual_page_mode"
        private const val KEY_AUTO_SCROLL_SPEED = "reader_auto_scroll_speed_index"

        private fun documentKey(filePath: String): String {
            val file = File(filePath)
            val canonical = try {
                file.canonicalPath
            } catch (_: Throwable) {
                file.absolutePath
            }
            return canonical.hashCode().toUInt().toString(16) + "_" + file.name
        }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLastPageIndex(filePath: String): Int {
        if (filePath.isBlank()) return 0
        return prefs.getInt(KEY_PREFIX_PAGE + documentKey(filePath), 0).coerceAtLeast(0)
    }

    fun saveLastPageIndex(filePath: String, pageIndex: Int) {
        if (filePath.isBlank()) return
        prefs.edit().putInt(KEY_PREFIX_PAGE + documentKey(filePath), pageIndex.coerceAtLeast(0)).apply()
    }

    fun getBookmarks(filePath: String): Set<Int> {
        if (filePath.isBlank()) return emptySet()
        val raw = prefs.getStringSet(KEY_PREFIX_BOOKMARKS + documentKey(filePath), null) ?: return emptySet()
        return raw.mapNotNull { it.toIntOrNull() }.filter { it >= 0 }.toSortedSet()
    }

    fun toggleBookmark(filePath: String, pageIndex: Int): Set<Int> {
        if (filePath.isBlank() || pageIndex < 0) return emptySet()
        val updated = getBookmarks(filePath).toMutableSet()
        if (!updated.add(pageIndex)) {
            updated.remove(pageIndex)
        }
        prefs.edit()
            .putStringSet(
                KEY_PREFIX_BOOKMARKS + documentKey(filePath),
                updated.map { it.toString() }.toSet()
            )
            .apply()
        return updated.toSortedSet()
    }

    fun getSavedReadingModeName(): String? = prefs.getString(KEY_READING_MODE, null)

    fun saveReadingModeName(modeName: String) {
        prefs.edit().putString(KEY_READING_MODE, modeName).apply()
    }

    fun isVerticalScrollMode(): Boolean = prefs.getBoolean(KEY_VERTICAL_SCROLL, false)

    fun setVerticalScrollMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VERTICAL_SCROLL, enabled).apply()
    }

    fun isDualPageMode(): Boolean = prefs.getBoolean(KEY_DUAL_PAGE_MODE, false)

    fun setDualPageMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DUAL_PAGE_MODE, enabled).apply()
    }

    /**
     * Auto-scroll speed preset index: 0 = Slow, 1 = Medium, 2 = Fast.
     */
    fun getAutoScrollSpeedIndex(): Int = prefs.getInt(KEY_AUTO_SCROLL_SPEED, 1).coerceIn(0, 2)

    fun setAutoScrollSpeedIndex(index: Int) {
        prefs.edit().putInt(KEY_AUTO_SCROLL_SPEED, index.coerceIn(0, 2)).apply()
    }
}
