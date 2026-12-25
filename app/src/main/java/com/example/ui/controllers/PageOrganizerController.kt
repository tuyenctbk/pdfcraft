package com.example.ui.controllers

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import com.example.R
import com.example.data.local.PdfRepository
import com.example.data.pdf.BlankPageStyle
import com.example.data.pdf.OrganizerPageItem
import com.example.data.pdf.PdfEngine
import com.example.data.remote.FirebaseConfigManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Modularized controller managing the Visual Page Organizer Studio state,
 * thumbnail caching, undo history, multi-PDF appending, and export execution.
 */
class PageOrganizerController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val repository: PdfRepository,
    private val setProcessing: (Boolean, String) -> Unit,
    private val showMessage: (String) -> Unit,
    private val recordRecentFile: (File, Int) -> Unit,
    private val publishCompletedOutput: suspend (File, String, String) -> Unit
) {
    private val _sourceFile = MutableStateFlow<File?>(null)
    val sourceFile: StateFlow<File?> = _sourceFile.asStateFlow()

    private val _pages = MutableStateFlow<List<OrganizerPageItem>>(emptyList())
    val pages: StateFlow<List<OrganizerPageItem>> = _pages.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedIds: StateFlow<Set<String>> = _selectedIds.asStateFlow()

    // Thumbnail cache keyed by "${file.absolutePath}#${pageIndex}" so duplicates share the same bitmap!
    private val _thumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val thumbnails: StateFlow<Map<String, Bitmap>> = _thumbnails.asStateFlow()

    private val _isLoadingThumbnails = MutableStateFlow(false)
    val isLoadingThumbnails: StateFlow<Boolean> = _isLoadingThumbnails.asStateFlow()

    private val _outputName = MutableStateFlow("PDFCraft_Organized.pdf")
    val outputName: StateFlow<String> = _outputName.asStateFlow()

    private val undoStack = ArrayDeque<List<OrganizerPageItem>>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private var thumbnailJob: Job? = null
    private var loadJob: Job? = null
    private var executeJob: Job? = null

    private fun str(resId: Int, vararg args: Any): String = application.getString(resId, *args)

    fun thumbnailKey(file: File, pageIndex: Int): String = "${file.absolutePath}#$pageIndex"

    private fun pushUndoSnapshot() {
        val current = _pages.value
        if (current.isEmpty()) return
        undoStack.addLast(current)
        while (undoStack.size > 20) {
            undoStack.removeFirst()
        }
        _canUndo.value = undoStack.isNotEmpty()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val previous = undoStack.removeLast()
        _pages.value = previous
        _selectedIds.value = _selectedIds.value.intersect(previous.map { it.id }.toSet())
        _canUndo.value = undoStack.isNotEmpty()
    }

    fun setOutputName(name: String) {
        _outputName.value = name
    }

    fun loadPdf(uri: Uri) {
        loadJob?.cancel()
        thumbnailJob?.cancel()
        loadJob = scope.launch {
            setProcessing(true, str(R.string.vm_reading_pdf))
            try {
                val file = PdfEngine.convertAnyFileToPdf(application, uri)
                val pageCount = PdfEngine.getPageCount(file).coerceAtLeast(0)
                if (pageCount == 0) {
                    showMessage(str(R.string.vm_error_load_pdf, "0 pages"))
                    return@launch
                }
                undoStack.clear()
                _canUndo.value = false
                _thumbnails.value = emptyMap()
                _sourceFile.value = file
                _selectedIds.value = emptySet()
                val label = file.nameWithoutExtension.ifBlank { "Document" }
                _outputName.value = "${label}_Organized.pdf"
                recordRecentFile(file, pageCount)

                val initialPages = (0 until pageCount).map { idx ->
                    OrganizerPageItem(
                        sourceFile = file,
                        sourcePageIndex = idx,
                        rotationDegrees = 0,
                        isBlankPage = false,
                        sourceLabel = file.name
                    )
                }
                _pages.value = initialPages
                loadThumbnailsForFile(file, pageCount)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_load_pdf, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    fun appendPdf(uri: Uri) {
        scope.launch {
            setProcessing(true, str(R.string.vm_reading_pdf))
            try {
                val file = PdfEngine.convertAnyFileToPdf(application, uri)
                val pageCount = PdfEngine.getPageCount(file).coerceAtLeast(0)
                if (pageCount == 0) {
                    showMessage(str(R.string.vm_error_load_pdf, "0 pages"))
                    return@launch
                }
                pushUndoSnapshot()
                if (_sourceFile.value == null) {
                    _sourceFile.value = file
                    val label = file.nameWithoutExtension.ifBlank { "Document" }
                    _outputName.value = "${label}_Organized.pdf"
                }
                recordRecentFile(file, pageCount)

                val appended = (0 until pageCount).map { idx ->
                    OrganizerPageItem(
                        sourceFile = file,
                        sourcePageIndex = idx,
                        rotationDegrees = 0,
                        isBlankPage = false,
                        sourceLabel = file.name
                    )
                }
                _pages.value = _pages.value + appended
                showMessage(str(R.string.organizer_appended_pages_msg, pageCount, file.name))
                loadThumbnailsForFile(file, pageCount)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_load_pdf, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    private fun loadThumbnailsForFile(file: File, pageCount: Int) {
        val prevJob = thumbnailJob
        thumbnailJob = scope.launch {
            prevJob?.join()
            _isLoadingThumbnails.value = true
            try {
                val maxToRender = pageCount.coerceAtMost(80)
                val rendered = PdfEngine.renderPageThumbnailsBatch(
                    context = application,
                    file = file,
                    maxPages = maxToRender,
                    targetWidthDp = 180
                )
                if (rendered.isNotEmpty()) {
                    val mapped = rendered.entries.associate { (idx, bmp) ->
                        thumbnailKey(file, idx) to bmp
                    }
                    _thumbnails.value = _thumbnails.value + mapped
                }
            } finally {
                _isLoadingThumbnails.value = false
            }
        }
    }

    fun toggleSelection(itemId: String) {
        val current = _selectedIds.value
        _selectedIds.value = if (current.contains(itemId)) current - itemId else current + itemId
    }

    fun selectAll() {
        _selectedIds.value = _pages.value.map { it.id }.toSet()
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    fun movePage(fromIndex: Int, toIndex: Int) {
        val list = _pages.value
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        pushUndoSnapshot()
        val mutable = list.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        _pages.value = mutable
    }

    fun rotatePage(itemId: String, deltaDegrees: Int = 90) {
        pushUndoSnapshot()
        _pages.value = _pages.value.map { item ->
            if (item.id == itemId) {
                item.copy(rotationDegrees = ((item.rotationDegrees + deltaDegrees) % 360 + 360) % 360)
            } else item
        }
    }

    fun rotateSelected(deltaDegrees: Int = 90) {
        val sel = _selectedIds.value
        if (sel.isEmpty()) return
        pushUndoSnapshot()
        _pages.value = _pages.value.map { item ->
            if (sel.contains(item.id)) {
                item.copy(rotationDegrees = ((item.rotationDegrees + deltaDegrees) % 360 + 360) % 360)
            } else item
        }
    }

    fun duplicatePage(itemId: String) {
        val list = _pages.value
        val index = list.indexOfFirst { it.id == itemId }
        if (index == -1) return
        pushUndoSnapshot()
        val original = list[index]
        val clone = original.copy(id = UUID.randomUUID().toString())
        val mutable = list.toMutableList()
        mutable.add(index + 1, clone)
        _pages.value = mutable
    }

    fun duplicateSelected() {
        val sel = _selectedIds.value
        if (sel.isEmpty()) return
        pushUndoSnapshot()
        val result = mutableListOf<OrganizerPageItem>()
        _pages.value.forEach { item ->
            result.add(item)
            if (sel.contains(item.id)) {
                result.add(item.copy(id = UUID.randomUUID().toString()))
            }
        }
        _pages.value = result
    }

    fun deletePage(itemId: String) {
        val list = _pages.value
        if (list.size <= 1) {
            showMessage(str(R.string.organizer_cannot_delete_last))
            return
        }
        pushUndoSnapshot()
        _pages.value = list.filterNot { it.id == itemId }
        _selectedIds.value = _selectedIds.value - itemId
    }

    fun deleteSelected() {
        val sel = _selectedIds.value
        if (sel.isEmpty()) return
        val remaining = _pages.value.filterNot { sel.contains(it.id) }
        if (remaining.isEmpty()) {
            showMessage(str(R.string.organizer_cannot_delete_last))
            return
        }
        pushUndoSnapshot()
        _pages.value = remaining
        _selectedIds.value = emptySet()
    }

    fun insertBlankPage(style: BlankPageStyle = BlankPageStyle.BLANK, afterIndex: Int? = null) {
        pushUndoSnapshot()
        val list = _pages.value.toMutableList()
        val blankItem = OrganizerPageItem(
            sourceFile = null,
            sourcePageIndex = -1,
            rotationDegrees = 0,
            isBlankPage = true,
            blankStyle = style,
            sourceLabel = style.name
        )
        val insertPos = when {
            afterIndex != null && afterIndex in list.indices -> afterIndex + 1
            _selectedIds.value.size == 1 -> {
                val selIdx = list.indexOfFirst { it.id == _selectedIds.value.first() }
                if (selIdx >= 0) selIdx + 1 else list.size
            }
            else -> list.size
        }
        list.add(insertPos.coerceIn(0, list.size), blankItem)
        _pages.value = list
    }

    fun reverseOrder() {
        if (_pages.value.size < 2) return
        pushUndoSnapshot()
        _pages.value = _pages.value.reversed()
    }

    fun clearWorkspace() {
        loadJob?.cancel()
        thumbnailJob?.cancel()
        _isLoadingThumbnails.value = false
        undoStack.clear()
        _canUndo.value = false
        _sourceFile.value = null
        _pages.value = emptyList()
        _selectedIds.value = emptySet()
        _thumbnails.value = emptyMap()
    }

    fun onCleared() {
        loadJob?.cancel()
        thumbnailJob?.cancel()
        executeJob?.cancel()
        _thumbnails.value = emptyMap()
    }

    fun executeOrganize() {
        if (executeJob?.isActive == true) return
        val currentPages = _pages.value
        if (currentPages.isEmpty()) {
            showMessage(str(R.string.vm_select_pdf_first))
            return
        }

        executeJob = scope.launch {
            setProcessing(true, str(R.string.vm_organizing_pages, currentPages.size))
            try {
                val originalBytes = currentPages
                    .mapNotNull { it.sourceFile }
                    .distinctBy { it.absolutePath }
                    .sumOf { it.length() }
                    .coerceAtLeast(1L)

                val outputFile = repository.organizePages(
                    context = application,
                    items = currentPages,
                    outputName = _outputName.value,
                    originalSizeBytes = originalBytes
                )
                publishCompletedOutput(
                    outputFile,
                    "organize_pages",
                    str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
                FirebaseConfigManager.logAnalyticsEvent(
                    "pdf_organize_pages_success",
                    mapOf("pages" to currentPages.size, "blanks" to currentPages.count { it.isBlankPage })
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_operation_failed, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }
}
