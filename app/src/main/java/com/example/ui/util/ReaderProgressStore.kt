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
        private const val MAX_TRACKED_DOC_KEYS = 300

        private fun documentKey(filePath: String): String {
            // Normalize path string without synchronous File.canonicalPath disk syscall on Main thread
            val normalized = File(filePath).absolutePath.replace('\\', '/').trimEnd('/')
            val name = normalized.substringAfterLast('/')
            return normalized.hashCode().toUInt().toString(16) + "_" + name
        }
    }

    private val lock = Any()
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLastPageIndex(filePath: String): Int = synchronized(lock) {
        if (filePath.isBlank()) return 0
        prefs.getInt(KEY_PREFIX_PAGE + documentKey(filePath), 0).coerceAtLeast(0)
    }

    fun saveLastPageIndex(filePath: String, pageIndex: Int) = synchronized(lock) {
        if (filePath.isBlank()) return
        val editor = prefs.edit()
        editor.putInt(KEY_PREFIX_PAGE + documentKey(filePath), pageIndex.coerceAtLeast(0))
        pruneIfNeededLocked(editor)
        editor.apply()
    }

    fun getBookmarks(filePath: String): Set<Int> = synchronized(lock) {
        if (filePath.isBlank()) return emptySet()
        val raw = prefs.getStringSet(KEY_PREFIX_BOOKMARKS + documentKey(filePath), null) ?: return emptySet()
        raw.mapNotNull { it.toIntOrNull() }.filter { it >= 0 }.toSortedSet()
    }

    fun toggleBookmark(filePath: String, pageIndex: Int): Set<Int> = synchronized(lock) {
        if (filePath.isBlank() || pageIndex < 0) return emptySet()
        val updated = getBookmarks(filePath).toMutableSet()
        if (!updated.add(pageIndex)) {
            updated.remove(pageIndex)
        }
        val key = KEY_PREFIX_BOOKMARKS + documentKey(filePath)
        val editor = prefs.edit()
        if (updated.isEmpty()) {
            editor.remove(key)
        } else {
            editor.putStringSet(key, updated.map { it.toString() }.toSet())
        }
        editor.apply()
        updated.toSortedSet()
    }

    fun onFileRenamed(oldPath: String, newPath: String) = synchronized(lock) {
        if (oldPath.isBlank() || newPath.isBlank() || oldPath == newPath) return
        val oldKey = documentKey(oldPath)
        val newKey = documentKey(newPath)
        if (oldKey == newKey) return
        val editor = prefs.edit()
        val oldPageKey = KEY_PREFIX_PAGE + oldKey
        if (prefs.contains(oldPageKey)) {
            editor.putInt(KEY_PREFIX_PAGE + newKey, prefs.getInt(oldPageKey, 0))
            editor.remove(oldPageKey)
        }
        val oldBmKey = KEY_PREFIX_BOOKMARKS + oldKey
        val oldBm = prefs.getStringSet(oldBmKey, null)
        if (oldBm != null) {
            editor.putStringSet(KEY_PREFIX_BOOKMARKS + newKey, oldBm.toSet())
            editor.remove(oldBmKey)
        }
        editor.apply()
    }

    fun onFileDeleted(filePath: String) = synchronized(lock) {
        if (filePath.isBlank()) return
        val key = documentKey(filePath)
        prefs.edit()
            .remove(KEY_PREFIX_PAGE + key)
            .remove(KEY_PREFIX_BOOKMARKS + key)
            .apply()
    }

    private fun pruneIfNeededLocked(editor: SharedPreferences.Editor) {
        val pageKeys = prefs.all.keys.filter { it.startsWith(KEY_PREFIX_PAGE) }
        if (pageKeys.size > MAX_TRACKED_DOC_KEYS) {
            val toDrop = pageKeys.take(pageKeys.size - MAX_TRACKED_DOC_KEYS)
            toDrop.forEach { pageKey ->
                editor.remove(pageKey)
                val suffix = pageKey.removePrefix(KEY_PREFIX_PAGE)
                editor.remove(KEY_PREFIX_BOOKMARKS + suffix)
            }
        }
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
