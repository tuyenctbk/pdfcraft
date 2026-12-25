package com.example.ui.util

import android.content.Context
import android.content.SharedPreferences
import com.example.data.local.PdfOperationType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists user-starred favorite files and user-pinned Hub Quick Action tools locally
 * using SharedPreferences and exposes reactive StateFlows for Compose UI.
 */
class FavoritesStore private constructor(context: Context) {

    private val lock = Any()
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _favoriteFilePaths = MutableStateFlow(loadFavoriteFiles())
    val favoriteFilePaths: StateFlow<Set<String>> = _favoriteFilePaths.asStateFlow()

    private val _pinnedTools = MutableStateFlow(loadPinnedTools())
    val pinnedTools: StateFlow<List<PdfOperationType>> = _pinnedTools.asStateFlow()

    private fun loadFavoriteFiles(): Set<String> {
        return prefs.getStringSet(KEY_FAVORITE_FILES, emptySet())
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()
    }

    private fun loadPinnedTools(): List<PdfOperationType> {
        val raw = prefs.getString(KEY_PINNED_TOOLS, null)
        if (raw.isNullOrBlank()) return DEFAULT_PINNED_TOOLS
        val parsed = raw.split(",")
            .mapNotNull { token ->
                val trimmed = token.trim()
                if (trimmed.isEmpty()) null
                else runCatching { PdfOperationType.valueOf(trimmed) }.getOrNull()
            }
            .filter { it != PdfOperationType.EXTRACT }
            .distinct()
        return if (parsed.size >= MIN_PINNED_TOOLS) {
            parsed.take(MAX_PINNED_TOOLS)
        } else {
            DEFAULT_PINNED_TOOLS
        }
    }

    fun isFavoriteFile(path: String): Boolean = _favoriteFilePaths.value.contains(path)

    /**
     * Toggles favorite state for a file path. Returns true if now starred, false if unstarred.
     */
    fun toggleFavoriteFile(path: String): Boolean = synchronized(lock) {
        if (path.isBlank()) return false
        val current = _favoriteFilePaths.value.toMutableSet()
        val nowFavorite = if (current.contains(path)) {
            current.remove(path)
            false
        } else {
            current.add(path)
            true
        }
        val snapshot = current.toSet()
        prefs.edit().putStringSet(KEY_FAVORITE_FILES, snapshot).apply()
        _favoriteFilePaths.value = snapshot
        nowFavorite
    }

    fun setFavoriteFile(path: String, isFavorite: Boolean) = synchronized(lock) {
        if (path.isBlank()) return
        val current = _favoriteFilePaths.value
        val updated = if (isFavorite) current + path else current - path
        if (updated == current) return
        prefs.edit().putStringSet(KEY_FAVORITE_FILES, updated).apply()
        _favoriteFilePaths.value = updated
    }

    fun removeFavoriteFile(path: String) = synchronized(lock) {
        val current = _favoriteFilePaths.value
        if (!current.contains(path)) return
        val updated = current - path
        prefs.edit().putStringSet(KEY_FAVORITE_FILES, updated).apply()
        _favoriteFilePaths.value = updated
    }

    fun onFileRenamed(oldPath: String, newPath: String) = synchronized(lock) {
        if (oldPath.isBlank() || newPath.isBlank() || oldPath == newPath) return
        val current = _favoriteFilePaths.value
        if (!current.contains(oldPath)) return
        val updated = (current - oldPath) + newPath
        prefs.edit().putStringSet(KEY_FAVORITE_FILES, updated).apply()
        _favoriteFilePaths.value = updated
    }

    fun clearFavoriteFiles() = synchronized(lock) {
        if (_favoriteFilePaths.value.isEmpty()) return
        prefs.edit().putStringSet(KEY_FAVORITE_FILES, emptySet()).apply()
        _favoriteFilePaths.value = emptySet()
    }

    /**
     * Toggles a tool in the Hub Quick Actions bar. Enforces MIN_PINNED_TOOLS..MAX_PINNED_TOOLS bounds.
     * Returns true if the list changed, false if blocked by min/max limits.
     */
    fun togglePinnedTool(tool: PdfOperationType): Boolean = synchronized(lock) {
        val current = _pinnedTools.value.toMutableList()
        if (current.contains(tool)) {
            if (current.size <= MIN_PINNED_TOOLS) return false
            current.remove(tool)
        } else {
            if (current.size >= MAX_PINNED_TOOLS) return false
            current.add(tool)
        }
        savePinnedTools(current)
        true
    }

    fun resetPinnedTools() = synchronized(lock) {
        savePinnedTools(DEFAULT_PINNED_TOOLS)
    }

    private fun savePinnedTools(tools: List<PdfOperationType>) {
        val sanitized = tools.distinct().take(MAX_PINNED_TOOLS)
        prefs.edit().putString(KEY_PINNED_TOOLS, sanitized.joinToString(",") { it.name }).apply()
        _pinnedTools.value = sanitized
    }

    companion object {
        private const val PREFS_NAME = "pdfcraft_favorites_store"
        private const val KEY_FAVORITE_FILES = "favorite_file_paths"
        private const val KEY_PINNED_TOOLS = "pinned_hub_tools"

        const val MIN_PINNED_TOOLS = 2
        const val MAX_PINNED_TOOLS = 8

        val DEFAULT_PINNED_TOOLS: List<PdfOperationType> = listOf(
            PdfOperationType.MARKUP,
            PdfOperationType.ORGANIZE_PAGES,
            PdfOperationType.REDACT,
            PdfOperationType.CROP,
            PdfOperationType.FILL_FORM,
            PdfOperationType.SIGN
        )

        @Volatile
        private var INSTANCE: FavoritesStore? = null

        fun getInstance(context: Context): FavoritesStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: FavoritesStore(context.applicationContext).also { INSTANCE = it }
            }
        }

        internal fun createForTest(context: Context): FavoritesStore = FavoritesStore(context)
    }
}
