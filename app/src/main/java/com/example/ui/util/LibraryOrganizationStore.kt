package com.example.ui.util

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class LibraryFolder(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colorHex: Long = 0xFF10B981L,
    val createdAt: Long = System.currentTimeMillis()
)

data class LibraryTag(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colorHex: Long = 0xFF3B82F6L
)

/**
 * Persists custom Library Folders, Color Tags, and per-file folder/tag assignments locally
 * via SharedPreferences + JSON with reactive StateFlows for Compose UI.
 */
class LibraryOrganizationStore private constructor(context: Context) {

    private val lock = Any()
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _folders = MutableStateFlow(loadFolders())
    val folders: StateFlow<List<LibraryFolder>> = _folders.asStateFlow()

    private val _tags = MutableStateFlow(loadTags())
    val tags: StateFlow<List<LibraryTag>> = _tags.asStateFlow()

    // Map<filePath, folderId>
    private val _fileFolderMap = MutableStateFlow(loadFileFolderMap())
    val fileFolderMap: StateFlow<Map<String, String>> = _fileFolderMap.asStateFlow()

    // Map<filePath, Set<tagId>>
    private val _fileTagsMap = MutableStateFlow(loadFileTagsMap())
    val fileTagsMap: StateFlow<Map<String, Set<String>>> = _fileTagsMap.asStateFlow()

    // --- FOLDERS ---

    fun createFolder(name: String, colorHex: Long = FOLDER_COLOR_PALETTE.first()): LibraryFolder? = synchronized(lock) {
        val cleanName = name.trim().take(32).trim()
        if (cleanName.isEmpty()) return null
        val duplicate = _folders.value.any { it.name.equals(cleanName, ignoreCase = true) }
        if (duplicate) return null
        val folder = LibraryFolder(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            colorHex = colorHex,
            createdAt = System.currentTimeMillis()
        )
        val updated = _folders.value + folder
        saveFolders(updated)
        folder
    }

    fun renameFolder(folderId: String, newName: String, newColorHex: Long? = null): Boolean = synchronized(lock) {
        val cleanName = newName.trim().take(32).trim()
        if (cleanName.isEmpty()) return false
        val current = _folders.value
        if (current.none { it.id == folderId }) return false
        if (current.any { it.id != folderId && it.name.equals(cleanName, ignoreCase = true) }) return false
        val updated = current.map { folder ->
            if (folder.id == folderId) {
                folder.copy(name = cleanName, colorHex = newColorHex ?: folder.colorHex)
            } else folder
        }
        saveFolders(updated)
        true
    }

    fun deleteFolder(folderId: String) = synchronized(lock) {
        val updatedFolders = _folders.value.filterNot { it.id == folderId }
        saveFolders(updatedFolders)

        val cleanedMap = _fileFolderMap.value.filterValues { it != folderId }
        if (cleanedMap.size != _fileFolderMap.value.size) {
            saveFileFolderMap(cleanedMap)
        }
    }

    fun assignFileToFolder(filePath: String, folderId: String?) = synchronized(lock) {
        if (filePath.isBlank()) return
        val current = _fileFolderMap.value.toMutableMap()
        if (folderId.isNullOrBlank()) {
            current.remove(filePath)
        } else {
            if (_folders.value.none { it.id == folderId }) return
            current[filePath] = folderId
        }
        saveFileFolderMap(current)
    }

    fun assignFilesToFolder(filePaths: Collection<String>, folderId: String?) = synchronized(lock) {
        if (filePaths.isEmpty()) return
        if (!folderId.isNullOrBlank() && _folders.value.none { it.id == folderId }) return
        val current = _fileFolderMap.value.toMutableMap()
        filePaths.forEach { path ->
            if (path.isNotBlank()) {
                if (folderId.isNullOrBlank()) current.remove(path) else current[path] = folderId
            }
        }
        saveFileFolderMap(current)
    }

    // --- COLOR TAGS ---

    fun createTag(name: String, colorHex: Long = TAG_COLOR_PALETTE.first()): LibraryTag? = synchronized(lock) {
        val cleanName = name.trim().take(24).trim()
        if (cleanName.isEmpty()) return null
        val duplicate = _tags.value.any { it.name.equals(cleanName, ignoreCase = true) }
        if (duplicate) return null
        val tag = LibraryTag(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            colorHex = colorHex
        )
        val updated = _tags.value + tag
        saveTags(updated)
        tag
    }

    fun deleteTag(tagId: String) = synchronized(lock) {
        val updatedTags = _tags.value.filterNot { it.id == tagId }
        saveTags(updatedTags)

        val updatedMap = _fileTagsMap.value
            .mapValues { (_, tagIds) -> tagIds - tagId }
            .filterValues { it.isNotEmpty() }
        saveFileTagsMap(updatedMap)
    }

    fun toggleTagForFile(filePath: String, tagId: String): Boolean = synchronized(lock) {
        if (filePath.isBlank() || _tags.value.none { it.id == tagId }) return false
        val current = _fileTagsMap.value.toMutableMap()
        val existing = current[filePath].orEmpty().toMutableSet()
        val added = if (existing.contains(tagId)) {
            existing.remove(tagId)
            false
        } else {
            existing.add(tagId)
            true
        }
        if (existing.isEmpty()) current.remove(filePath) else current[filePath] = existing.toSet()
        saveFileTagsMap(current)
        added
    }

    fun addTagToFiles(filePaths: Collection<String>, tagId: String) = synchronized(lock) {
        if (filePaths.isEmpty() || _tags.value.none { it.id == tagId }) return
        val current = _fileTagsMap.value.toMutableMap()
        filePaths.forEach { path ->
            if (path.isNotBlank()) {
                current[path] = current[path].orEmpty() + tagId
            }
        }
        saveFileTagsMap(current)
    }

    // --- FILE LIFECYCLE SYNC ---

    fun onFileRenamed(oldPath: String, newPath: String) = synchronized(lock) {
        if (oldPath.isBlank() || newPath.isBlank() || oldPath == newPath) return
        val fMap = _fileFolderMap.value
        if (fMap.containsKey(oldPath)) {
            val updated = fMap.toMutableMap()
            val folderId = updated.remove(oldPath)
            if (folderId != null) updated[newPath] = folderId
            saveFileFolderMap(updated)
        }
        val tMap = _fileTagsMap.value
        if (tMap.containsKey(oldPath)) {
            val updated = tMap.toMutableMap()
            val tagIds = updated.remove(oldPath)
            if (!tagIds.isNullOrEmpty()) updated[newPath] = tagIds
            saveFileTagsMap(updated)
        }
    }

    fun onFileDeleted(filePath: String) = synchronized(lock) {
        if (filePath.isBlank()) return
        if (_fileFolderMap.value.containsKey(filePath)) {
            saveFileFolderMap(_fileFolderMap.value - filePath)
        }
        if (_fileTagsMap.value.containsKey(filePath)) {
            saveFileTagsMap(_fileTagsMap.value - filePath)
        }
    }

    fun clearAllFileAssignments() = synchronized(lock) {
        if (_fileFolderMap.value.isNotEmpty()) saveFileFolderMap(emptyMap())
        if (_fileTagsMap.value.isNotEmpty()) saveFileTagsMap(emptyMap())
    }

    fun clearAllForTest() {
        prefs.edit().clear().commit()
        _folders.value = loadFolders()
        _tags.value = loadTags()
        _fileFolderMap.value = emptyMap()
        _fileTagsMap.value = emptyMap()
    }

    // --- SERIALIZATION ---

    private fun loadFolders(): List<LibraryFolder> {
        val raw = prefs.getString(KEY_FOLDERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    if (id.isNotBlank() && name.isNotBlank()) {
                        add(
                            LibraryFolder(
                                id = id,
                                name = name,
                                colorHex = obj.optLong("colorHex", FOLDER_COLOR_PALETTE.first()),
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveFolders(list: List<LibraryFolder>) {
        val arr = JSONArray()
        list.forEach { folder ->
            arr.put(
                JSONObject().apply {
                    put("id", folder.id)
                    put("name", folder.name)
                    put("colorHex", folder.colorHex)
                    put("createdAt", folder.createdAt)
                }
            )
        }
        prefs.edit().putString(KEY_FOLDERS, arr.toString()).apply()
        _folders.value = list
    }

    private fun loadTags(): List<LibraryTag> {
        val raw = prefs.getString(KEY_TAGS, null)
        if (raw == null) {
            return DEFAULT_STARTER_TAGS
        }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    if (id.isNotBlank() && name.isNotBlank()) {
                        add(
                            LibraryTag(
                                id = id,
                                name = name,
                                colorHex = obj.optLong("colorHex", TAG_COLOR_PALETTE.first())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(DEFAULT_STARTER_TAGS)
    }

    private fun saveTags(list: List<LibraryTag>) {
        val arr = JSONArray()
        list.forEach { tag ->
            arr.put(
                JSONObject().apply {
                    put("id", tag.id)
                    put("name", tag.name)
                    put("colorHex", tag.colorHex)
                }
            )
        }
        prefs.edit().putString(KEY_TAGS, arr.toString()).apply()
        _tags.value = list
    }

    private fun loadFileFolderMap(): Map<String, String> {
        val raw = prefs.getString(KEY_FILE_FOLDERS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optString(key)
                    if (key.isNotBlank() && value.isNotBlank()) put(key, value)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveFileFolderMap(map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_FILE_FOLDERS, obj.toString()).apply()
        _fileFolderMap.value = map
    }

    private fun loadFileTagsMap(): Map<String, Set<String>> {
        val raw = prefs.getString(KEY_FILE_TAGS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = obj.optJSONArray(key) ?: continue
                    val set = mutableSetOf<String>()
                    for (i in 0 until arr.length()) {
                        val id = arr.optString(i)
                        if (id.isNotBlank()) set.add(id)
                    }
                    if (key.isNotBlank() && set.isNotEmpty()) put(key, set.toSet())
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveFileTagsMap(map: Map<String, Set<String>>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (v.isNotEmpty()) {
                val arr = JSONArray()
                v.forEach { arr.put(it) }
                obj.put(k, arr)
            }
        }
        prefs.edit().putString(KEY_FILE_TAGS, obj.toString()).apply()
        _fileTagsMap.value = map
    }

    companion object {
        private const val PREFS_NAME = "pdfcraft_library_organization"
        private const val KEY_FOLDERS = "custom_folders_json"
        private const val KEY_TAGS = "custom_tags_json"
        private const val KEY_FILE_FOLDERS = "file_folder_map_json"
        private const val KEY_FILE_TAGS = "file_tags_map_json"

        val FOLDER_COLOR_PALETTE: List<Long> = listOf(
            0xFF10B981L, // Emerald
            0xFF3B82F6L, // Blue
            0xFFF59E0BL, // Amber
            0xFFEF4444L, // Rose Red
            0xFF8B5CF6L, // Violet
            0xFF14B8A6L, // Teal
            0xFFEC4899L, // Pink
            0xFF64748BL  // Slate
        )

        val TAG_COLOR_PALETTE: List<Long> = listOf(
            0xFF3B82F6L, // Blue
            0xFF10B981L, // Emerald
            0xFFF59E0BL, // Amber
            0xFFEF4444L, // Red
            0xFF8B5CF6L, // Violet
            0xFF06B6D4L, // Cyan
            0xFFEC4899L, // Pink
            0xFF6366F1L  // Indigo
        )

        val DEFAULT_STARTER_TAGS: List<LibraryTag> = listOf(
            LibraryTag(id = "tag_work", name = "Work", colorHex = 0xFF3B82F6L),
            LibraryTag(id = "tag_personal", name = "Personal", colorHex = 0xFF10B981L),
            LibraryTag(id = "tag_receipts", name = "Receipts", colorHex = 0xFFF59E0BL),
            LibraryTag(id = "tag_important", name = "Important", colorHex = 0xFFEF4444L)
        )

        @Volatile
        private var INSTANCE: LibraryOrganizationStore? = null

        fun getInstance(context: Context): LibraryOrganizationStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LibraryOrganizationStore(context.applicationContext).also { INSTANCE = it }
            }
        }

        internal fun createForTest(context: Context): LibraryOrganizationStore =
            LibraryOrganizationStore(context)
    }
}
