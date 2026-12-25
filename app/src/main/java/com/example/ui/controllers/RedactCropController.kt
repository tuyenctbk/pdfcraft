package com.example.ui.controllers

import android.app.Application
import android.net.Uri
import com.example.R
import com.example.data.local.PdfRepository
import com.example.data.pdf.PdfCropMargins
import com.example.data.pdf.PdfEngine
import com.example.data.pdf.PdfRedactionBox
import com.example.data.remote.FirebaseConfigManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Modularized controller managing Privacy Redaction and Visual Page Cropping workflows,
 * extracted from MainViewModel to keep screen controllers cohesive and testable.
 */
class RedactCropController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val repository: PdfRepository,
    private val setProcessing: (Boolean, String) -> Unit,
    private val showMessage: (String) -> Unit,
    private val recordRecentFile: (File, Int) -> Unit,
    private val publishCompletedOutput: suspend (File, String, String) -> Unit
) {
    private fun str(resId: Int, vararg args: Any): String = application.getString(resId, *args)

    private var redactLoadJob: Job? = null
    private var redactExecuteJob: Job? = null
    private var cropLoadJob: Job? = null
    private var cropExecuteJob: Job? = null

    // --- PRIVACY REDACTION STATE ---
    private val _redactSourceUri = MutableStateFlow<Uri?>(null)
    val redactSourceUri: StateFlow<Uri?> = _redactSourceUri.asStateFlow()

    private val _redactSourceFile = MutableStateFlow<File?>(null)
    val redactSourceFile: StateFlow<File?> = _redactSourceFile.asStateFlow()

    private val _redactPageCount = MutableStateFlow(0)
    val redactPageCount: StateFlow<Int> = _redactPageCount.asStateFlow()

    private val _redactBoxes = MutableStateFlow<List<PdfRedactionBox>>(emptyList())
    val redactBoxes: StateFlow<List<PdfRedactionBox>> = _redactBoxes.asStateFlow()

    private val _redactOutputName = MutableStateFlow("PDFCraft_Redacted.pdf")
    val redactOutputName: StateFlow<String> = _redactOutputName.asStateFlow()

    fun setRedactOutputName(name: String) {
        _redactOutputName.value = name
    }

    fun addRedactionBox(box: PdfRedactionBox) {
        _redactBoxes.value = _redactBoxes.value + box.normalized()
    }

    fun updateRedactionBox(updated: PdfRedactionBox) {
        val safe = updated.normalized()
        _redactBoxes.update { list -> list.map { if (it.id == safe.id) safe else it } }
    }

    fun translateRedactionBox(id: String, deltaNormX: Float, deltaNormY: Float) {
        if (!deltaNormX.isFinite() || !deltaNormY.isFinite()) return
        _redactBoxes.update { list ->
            list.map { box ->
                if (box.id != id) {
                    box
                } else {
                    val w = box.right - box.left
                    val h = box.bottom - box.top
                    val newLeft = (box.left + deltaNormX).coerceIn(0f, (1f - w).coerceAtLeast(0f))
                    val newTop = (box.top + deltaNormY).coerceIn(0f, (1f - h).coerceAtLeast(0f))
                    box.copy(left = newLeft, top = newTop, right = newLeft + w, bottom = newTop + h).normalized()
                }
            }
        }
    }

    fun removeRedactionBox(id: String) {
        _redactBoxes.value = _redactBoxes.value.filterNot { it.id == id }
    }

    fun clearRedactionBoxes() {
        _redactBoxes.value = emptyList()
    }

    fun loadPdfForRedact(uri: Uri) {
        redactLoadJob?.cancel()
        redactLoadJob = scope.launch {
            setProcessing(true, str(R.string.vm_reading_pdf))
            try {
                val file = PdfEngine.convertAnyFileToPdf(application, uri)
                val pageCount = PdfEngine.getPageCount(file)
                if (pageCount <= 0) {
                    showMessage(str(R.string.vm_error_load_pdf, "0 pages"))
                    return@launch
                }
                _redactSourceUri.value = Uri.fromFile(file)
                _redactSourceFile.value = file
                _redactPageCount.value = pageCount
                _redactBoxes.value = emptyList()
                recordRecentFile(file, pageCount)

                val baseName = file.nameWithoutExtension.ifBlank { "Document" }
                _redactOutputName.value = "${baseName}_Redacted.pdf"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_load_pdf, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    fun executeRedact() {
        if (redactExecuteJob?.isActive == true) return
        val uri = _redactSourceUri.value ?: run {
            showMessage(str(R.string.vm_select_pdf_first))
            return
        }
        val file = _redactSourceFile.value ?: return
        val boxes = _redactBoxes.value
        if (boxes.isEmpty()) {
            showMessage(str(R.string.vm_add_redaction_first))
            return
        }

        redactExecuteJob = scope.launch {
            setProcessing(true, str(R.string.vm_applying_redactions, boxes.size))
            try {
                val outputFile = repository.redactPdf(
                    context = application,
                    sourceUri = uri,
                    boxes = boxes,
                    outputName = _redactOutputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedOutput(
                    outputFile,
                    "redact_pdf",
                    str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
                FirebaseConfigManager.logAnalyticsEvent("pdf_redact_success", mapOf("boxes" to boxes.size))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_operation_failed, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    // --- VISUAL PAGE CROP STATE ---
    private val _cropSourceUri = MutableStateFlow<Uri?>(null)
    val cropSourceUri: StateFlow<Uri?> = _cropSourceUri.asStateFlow()

    private val _cropSourceFile = MutableStateFlow<File?>(null)
    val cropSourceFile: StateFlow<File?> = _cropSourceFile.asStateFlow()

    private val _cropPageCount = MutableStateFlow(0)
    val cropPageCount: StateFlow<Int> = _cropPageCount.asStateFlow()

    private val _cropMargins = MutableStateFlow(PdfCropMargins(0.05f, 0.05f, 0.05f, 0.05f))
    val cropMargins: StateFlow<PdfCropMargins> = _cropMargins.asStateFlow()

    private val _cropApplyToAllPages = MutableStateFlow(true)
    val cropApplyToAllPages: StateFlow<Boolean> = _cropApplyToAllPages.asStateFlow()

    private val _cropOutputName = MutableStateFlow("PDFCraft_Cropped.pdf")
    val cropOutputName: StateFlow<String> = _cropOutputName.asStateFlow()

    fun updateCropMargins(margins: PdfCropMargins) {
        _cropMargins.value = margins.clamped()
    }

    fun setCropApplyToAllPages(allPages: Boolean) {
        _cropApplyToAllPages.value = allPages
    }

    fun setCropOutputName(name: String) {
        _cropOutputName.value = name
    }

    fun loadPdfForCrop(uri: Uri) {
        cropLoadJob?.cancel()
        cropLoadJob = scope.launch {
            setProcessing(true, str(R.string.vm_reading_pdf))
            try {
                val file = PdfEngine.convertAnyFileToPdf(application, uri)
                val pageCount = PdfEngine.getPageCount(file)
                if (pageCount <= 0) {
                    showMessage(str(R.string.vm_error_load_pdf, "0 pages"))
                    return@launch
                }
                _cropSourceUri.value = Uri.fromFile(file)
                _cropSourceFile.value = file
                _cropPageCount.value = pageCount
                _cropMargins.value = PdfCropMargins(0.05f, 0.05f, 0.05f, 0.05f)
                recordRecentFile(file, pageCount)

                val baseName = file.nameWithoutExtension.ifBlank { "Document" }
                _cropOutputName.value = "${baseName}_Cropped.pdf"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_load_pdf, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    fun executeCrop(currentPageIndex: Int) {
        if (cropExecuteJob?.isActive == true) return
        val uri = _cropSourceUri.value ?: run {
            showMessage(str(R.string.vm_select_pdf_first))
            return
        }
        val file = _cropSourceFile.value ?: return
        val margins = _cropMargins.value.clamped()
        if (margins.isEmpty()) {
            showMessage(str(R.string.vm_adjust_crop_margins_first))
            return
        }

        cropExecuteJob = scope.launch {
            setProcessing(true, str(R.string.vm_cropping_pdf))
            try {
                val outputFile = repository.cropPdf(
                    context = application,
                    sourceUri = uri,
                    pageIndex = currentPageIndex,
                    applyToAllPages = _cropApplyToAllPages.value,
                    margins = margins,
                    outputName = _cropOutputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedOutput(
                    outputFile,
                    "crop_pdf",
                    str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
                FirebaseConfigManager.logAnalyticsEvent(
                    "pdf_crop_success",
                    mapOf("all_pages" to _cropApplyToAllPages.value)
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
}
