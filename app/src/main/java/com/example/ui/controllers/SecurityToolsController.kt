package com.example.ui.controllers

import android.app.Application
import android.net.Uri
import com.example.R
import com.example.data.local.PdfRepository
import com.example.data.pdf.PdfEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Modularized controller managing Encrypt PDF and Unlock PDF workflows,
 * extracted from MainViewModel to keep responsibilities focused and maintainable.
 */
class SecurityToolsController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val repository: PdfRepository,
    private val setProcessing: (Boolean, String) -> Unit,
    private val showMessage: (String) -> Unit,
    private val recordRecentFile: (File, Int) -> Unit,
    private val publishCompletedOutput: suspend (File, String, String) -> Unit
) {
    private fun str(resId: Int, vararg args: Any): String = application.getString(resId, *args)

    private var encryptLoadJob: Job? = null
    private var encryptExecuteJob: Job? = null
    private var unlockLoadJob: Job? = null
    private var unlockExecuteJob: Job? = null

    // --- ENCRYPT STATE ---
    private val _encryptSourceUri = MutableStateFlow<Uri?>(null)
    val encryptSourceUri: StateFlow<Uri?> = _encryptSourceUri.asStateFlow()

    private val _encryptSourceFile = MutableStateFlow<File?>(null)
    val encryptSourceFile: StateFlow<File?> = _encryptSourceFile.asStateFlow()

    private val _encryptPageCount = MutableStateFlow(0)
    val encryptPageCount: StateFlow<Int> = _encryptPageCount.asStateFlow()

    private val _encryptUserPassword = MutableStateFlow("")
    val encryptUserPassword: StateFlow<String> = _encryptUserPassword.asStateFlow()

    private val _encryptOwnerPassword = MutableStateFlow("")
    val encryptOwnerPassword: StateFlow<String> = _encryptOwnerPassword.asStateFlow()

    private val _encryptOutputName = MutableStateFlow("PDFCraft_Secure.pdf")
    val encryptOutputName: StateFlow<String> = _encryptOutputName.asStateFlow()

    fun setEncryptUserPassword(pw: String) {
        _encryptUserPassword.value = pw
    }

    fun setEncryptOwnerPassword(pw: String) {
        _encryptOwnerPassword.value = pw
    }

    fun setEncryptOutputName(name: String) {
        _encryptOutputName.value = name
    }

    fun loadPdfForEncrypt(uri: Uri) {
        encryptLoadJob?.cancel()
        encryptLoadJob = scope.launch {
            setProcessing(true, str(R.string.vm_reading_pdf))
            _encryptUserPassword.value = ""
            _encryptOwnerPassword.value = ""
            try {
                val file = PdfEngine.convertAnyFileToPdf(application, uri)
                val pageCount = PdfEngine.getPageCount(file)
                if (pageCount <= 0) {
                    showMessage(str(R.string.vm_error_load_pdf, "0 pages"))
                    return@launch
                }
                _encryptSourceUri.value = Uri.fromFile(file)
                _encryptSourceFile.value = file
                _encryptPageCount.value = pageCount
                recordRecentFile(file, pageCount)

                _encryptOutputName.value = "Secure_${file.name}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_load_pdf, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    fun executeEncrypt() {
        if (encryptExecuteJob?.isActive == true) return
        val uri = _encryptSourceUri.value ?: run {
            showMessage(str(R.string.vm_select_pdf_first))
            return
        }
        val file = _encryptSourceFile.value ?: return
        val userPw = _encryptUserPassword.value
        if (userPw.isBlank()) {
            showMessage(str(R.string.vm_enter_password_first))
            return
        }
        val ownerPw = _encryptOwnerPassword.value.takeIf { it.isNotBlank() } ?: userPw

        encryptExecuteJob = scope.launch {
            setProcessing(true, str(R.string.vm_encrypting_pdf))
            try {
                val outputFile = repository.encryptPdf(
                    context = application,
                    sourceUri = uri,
                    userPassword = userPw,
                    ownerPassword = ownerPw,
                    outputName = _encryptOutputName.value,
                    originalSizeBytes = file.length()
                )
                // Clear sensitive plaintext passwords from memory after encryption completes
                _encryptUserPassword.value = ""
                _encryptOwnerPassword.value = ""
                publishCompletedOutput(
                    outputFile,
                    "encrypt",
                    str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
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

    // --- UNLOCK STATE ---
    private val _unlockSourceUri = MutableStateFlow<Uri?>(null)
    val unlockSourceUri: StateFlow<Uri?> = _unlockSourceUri.asStateFlow()

    private val _unlockSourceFile = MutableStateFlow<File?>(null)
    val unlockSourceFile: StateFlow<File?> = _unlockSourceFile.asStateFlow()

    private val _unlockPageCount = MutableStateFlow(0)
    val unlockPageCount: StateFlow<Int> = _unlockPageCount.asStateFlow()

    private val _unlockLockStatus = MutableStateFlow(PdfEngine.PdfLockStatus.UNLOCKED)
    val unlockLockStatus: StateFlow<PdfEngine.PdfLockStatus> = _unlockLockStatus.asStateFlow()

    private val _unlockPassword = MutableStateFlow("")
    val unlockPassword: StateFlow<String> = _unlockPassword.asStateFlow()

    private val _unlockPasswordError = MutableStateFlow(false)
    val unlockPasswordError: StateFlow<Boolean> = _unlockPasswordError.asStateFlow()

    private val _unlockOutputName = MutableStateFlow("Unlocked_Document.pdf")
    val unlockOutputName: StateFlow<String> = _unlockOutputName.asStateFlow()

    fun setUnlockPassword(pw: String) {
        _unlockPassword.value = pw
        if (_unlockPasswordError.value) {
            _unlockPasswordError.value = false
        }
    }

    fun setUnlockOutputName(name: String) {
        _unlockOutputName.value = name
    }

    fun loadPdfForUnlock(uri: Uri) {
        unlockLoadJob?.cancel()
        unlockLoadJob = scope.launch {
            setProcessing(true, str(R.string.vm_inspecting_security))
            _unlockPasswordError.value = false
            _unlockPassword.value = ""
            try {
                val file = PdfEngine.getLocalFileFromUri(application, uri)
                val inspection = PdfEngine.inspectPdfLock(file)
                _unlockSourceUri.value = Uri.fromFile(file)
                _unlockSourceFile.value = file
                _unlockPageCount.value = inspection.pageCount
                _unlockLockStatus.value = inspection.lockStatus
                recordRecentFile(file, inspection.pageCount)

                val baseName = file.nameWithoutExtension.ifBlank { "Document" }
                _unlockOutputName.value = "${baseName}_Unlocked.pdf"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_load_pdf, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }

    fun executeUnlock() {
        if (unlockExecuteJob?.isActive == true) return
        val uri = _unlockSourceUri.value ?: run {
            showMessage(str(R.string.vm_select_pdf_first))
            return
        }
        val file = _unlockSourceFile.value ?: return
        val lockStatus = _unlockLockStatus.value
        val password = _unlockPassword.value
        if (lockStatus == PdfEngine.PdfLockStatus.PASSWORD_REQUIRED && password.isEmpty()) {
            _unlockPasswordError.value = true
            showMessage(str(R.string.unlock_password_placeholder))
            return
        }

        unlockExecuteJob = scope.launch {
            setProcessing(true, str(R.string.vm_decrypting_pdf))
            _unlockPasswordError.value = false
            try {
                val outputFile = repository.decryptPdf(
                    context = application,
                    sourceUri = uri,
                    password = password,
                    outputName = _unlockOutputName.value,
                    originalSizeBytes = file.length()
                )
                _unlockPassword.value = ""
                publishCompletedOutput(
                    outputFile,
                    "unlock",
                    str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: PdfEngine.InvalidPdfPasswordException) {
                _unlockPasswordError.value = true
                showMessage(str(R.string.unlock_wrong_password))
            } catch (e: Exception) {
                showMessage(str(R.string.vm_error_operation_failed, e.localizedMessage ?: ""))
            } finally {
                setProcessing(false, "")
            }
        }
    }
}
