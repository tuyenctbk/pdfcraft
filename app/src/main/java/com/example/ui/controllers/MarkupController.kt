package com.example.ui.controllers

import android.app.Application
import android.net.Uri
import com.example.R
import com.example.data.local.PdfRepository
import com.example.data.pdf.MarkupStroke
import com.example.data.pdf.MarkupTool
import com.example.data.pdf.PdfEngine
import com.example.data.remote.FirebaseConfigManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Modularized controller managing Freehand Draw, Highlight, and Markup Studio state,
 * undo/redo history, and PDF vector baking.
 */
class MarkupController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val repository: PdfRepository,
    private val setProcessing: (Boolean, String) -> Unit,
    private val showMessage: (String) -> Unit,
    private val recordRecentFile: (File, Int) -> Unit,
    private val publishCompletedOutput: suspend (File, String, String) -> Unit
) {
    private fun str(resId: Int, vararg args: Any): String = application.getString(resId, *args)

    private val _sourceUri = MutableStateFlow<Uri?>(null)
    val sourceUri: StateFlow<Uri?> = _sourceUri.asStateFlow()

    private val _sourceFile = MutableStateFlow<File?>(null)
    val sourceFile: StateFlow<File?> = _sourceFile.asStateFlow()

    private val _pageCount = MutableStateFlow(0)
    val pageCount: StateFlow<Int> = _pageCount.asStateFlow()

    private val _strokes = MutableStateFlow<List<MarkupStroke>>(emptyList())
    val strokes: StateFlow<List<MarkupStroke>> = _strokes.asStateFlow()

    private val _activeTool = MutableStateFlow(MarkupTool.PEN)
    val activeTool: StateFlow<MarkupTool> = _activeTool.asStateFlow()

    private val _outputName = MutableStateFlow("PDFCraft_Markup.pdf")
    val outputName: StateFlow<String> = _outputName.asStateFlow()

    private val undoStack = ArrayDeque<List<MarkupStroke>>()
    private val redoStack = ArrayDeque<List<MarkupStroke>>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private fun pushHistory() {
        undoStack.addLast(_strokes.value)
        while (undoStack.size > MAX_HISTORY) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        syncHistoryFlags()
    }

    private fun syncHistoryFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    fun setActiveMarkupTool(tool: MarkupTool) {
        _activeTool.value = tool
    }

    fun setOutputName(name: String) {
        _outputName.value = name
    }

    fun addStroke(stroke: MarkupStroke) {
        if (stroke.points.isEmpty()) return
        pushHistory()
        _strokes.value = _strokes.value + stroke
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(_strokes.value)
        _strokes.value = undoStack.removeLast()
        syncHistoryFlags()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(_strokes.value)
        _strokes.value = redoStack.removeLast()
        syncHistoryFlags()
    }

    fun clearPage(pageIndex: Int) {
        val current = _strokes.value
        if (current.none { it.pageIndex == pageIndex }) return
        pushHistory()
        _strokes.value = current.filterNot { it.pageIndex == pageIndex }
    }

    fun clearAll() {
        if (_strokes.value.isEmpty()) return
        pushHistory()
        _strokes.value = emptyList()
    }

    private var loadJob: Job? = null
    private var executeJob: Job? = null

    fun loadPdf(uri: Uri) {
        loadJob?.cancel()
        loadJob = scope.launch {
            setProcessing(true, str(R.string.vm_reading_pdf))
            try {
                val file = PdfEngine.convertAnyFileToPdf(application, uri)
                val count = PdfEngine.getPageCount(file)
                if (count <= 0) {
                    showMessage(str(R.string.vm_error_load_pdf, "0 pages"))
                    return@launch
                }
                _sourceUri.value = Uri.fromFile(file)
                _sourceFile.value = file
                _pageCount.value = count
                _strokes.value = emptyList()
                undoStack.clear()
                redoStack.clear()
                syncHistoryFlags()
                recordRecentFile(file, count)

                val baseName = file.nameWithoutExtension.ifBlank { "Document" }
                _outputName.value = "${baseName}_Markup.pdf"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_load_pdf, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    fun executeMarkup() {
        if (executeJob?.isActive == true) return
        val uri = _sourceUri.value ?: run {
            showMessage(str(R.string.vm_select_pdf_first))
            return
        }
        val file = _sourceFile.value ?: return
        val currentStrokes = _strokes.value
        if (currentStrokes.isEmpty()) {
            showMessage(str(R.string.markup_add_stroke_first))
            return
        }

        executeJob = scope.launch {
            setProcessing(true, str(R.string.vm_saving_markup, currentStrokes.size))
            try {
                val outputFile = repository.applyMarkups(
                    context = application,
                    sourceUri = uri,
                    strokes = currentStrokes,
                    outputName = _outputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedOutput(
                    outputFile,
                    "markup_pdf",
                    str(
                        R.string.vm_export_saved_summary,
                        outputFile.name,
                        PdfEngine.formatFileSize(outputFile.length())
                    )
                )
                FirebaseConfigManager.logAnalyticsEvent(
                    "pdf_markup_success",
                    mapOf("strokes" to currentStrokes.size)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_operation_failed, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    companion object {
        private const val MAX_HISTORY = 40
    }
}
