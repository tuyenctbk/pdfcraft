package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.local.PdfDatabase
import com.example.data.local.PdfOperationType
import com.example.data.local.PdfProjectEntity
import com.example.data.local.PdfRepository
import com.example.data.local.RecentFileEntity
import com.example.data.pdf.CompressionPreset
import com.example.data.pdf.PdfEngine
import com.example.data.pdf.PdfMetadata
import com.example.data.pdf.PdfPageSourceItem
import com.example.data.remote.FirebaseConfigManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

import com.example.ui.theme.ThemeMode

enum class SplitMode {
    COMBINE_SELECTED,
    SEPARATE_FILES
}

data class PdfDocumentInfo(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val sizeFormatted: String,
    val sizeBytes: Long,
    val pageCount: Int,
    val uri: Uri
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = PdfDatabase.getInstance(application)
    private val repository = PdfRepository(db.pdfProjectDao(), db.recentFileDao())
    private val prefs = application.getSharedPreferences("pdfcraft_prefs", Context.MODE_PRIVATE)
    val readerProgressStore: com.example.ui.util.ReaderProgressStore =
        com.example.ui.util.ReaderProgressStore.getInstance(application)
    val signatureStore: com.example.ui.util.SignatureStore =
        com.example.ui.util.SignatureStore.getInstance(application)
    val favoritesStore: com.example.ui.util.FavoritesStore =
        com.example.ui.util.FavoritesStore.getInstance(application)
    val libraryOrganizationStore: com.example.ui.util.LibraryOrganizationStore =
        com.example.ui.util.LibraryOrganizationStore.getInstance(application)

    val favoriteFilePaths: StateFlow<Set<String>> = favoritesStore.favoriteFilePaths
    val pinnedHubTools: StateFlow<List<PdfOperationType>> = favoritesStore.pinnedTools

    val libraryFolders: StateFlow<List<com.example.ui.util.LibraryFolder>> = libraryOrganizationStore.folders
    val libraryTags: StateFlow<List<com.example.ui.util.LibraryTag>> = libraryOrganizationStore.tags
    val fileFolderMap: StateFlow<Map<String, String>> = libraryOrganizationStore.fileFolderMap
    val fileTagsMap: StateFlow<Map<String, Set<String>>> = libraryOrganizationStore.fileTagsMap

    private val activeProcessingCount = AtomicInteger(0)

    private fun updateProcessing(active: Boolean, message: String = "") {
        if (active) {
            activeProcessingCount.incrementAndGet()
            _isProcessing.value = true
            if (message.isNotEmpty()) _processingMessage.value = message
        } else {
            val remaining = activeProcessingCount.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
            if (remaining == 0) {
                _isProcessing.value = false
                _processingMessage.value = ""
            }
        }
    }

    val pageOrganizerController: com.example.ui.controllers.PageOrganizerController =
        com.example.ui.controllers.PageOrganizerController(
            application = application,
            scope = viewModelScope,
            repository = repository,
            setProcessing = { active, msg -> updateProcessing(active, msg) },
            showMessage = { msg -> _userMessage.value = msg },
            recordRecentFile = { file, pages -> recordRecentFileAccess(file, pages) },
            publishCompletedOutput = { file, op, summary -> publishCompletedPdfOutput(file, op, summary) }
        )

    private val securityToolsController: com.example.ui.controllers.SecurityToolsController =
        com.example.ui.controllers.SecurityToolsController(
            application = application,
            scope = viewModelScope,
            repository = repository,
            setProcessing = { active, msg -> updateProcessing(active, msg) },
            showMessage = { msg -> _userMessage.value = msg },
            recordRecentFile = { file, pages -> recordRecentFileAccess(file, pages) },
            publishCompletedOutput = { file, op, summary -> publishCompletedPdfOutput(file, op, summary) }
        )

    private val redactCropController: com.example.ui.controllers.RedactCropController =
        com.example.ui.controllers.RedactCropController(
            application = application,
            scope = viewModelScope,
            repository = repository,
            setProcessing = { active, msg -> updateProcessing(active, msg) },
            showMessage = { msg -> _userMessage.value = msg },
            recordRecentFile = { file, pages -> recordRecentFileAccess(file, pages) },
            publishCompletedOutput = { file, op, summary -> publishCompletedPdfOutput(file, op, summary) }
        )

    private val markupController: com.example.ui.controllers.MarkupController =
        com.example.ui.controllers.MarkupController(
            application = application,
            scope = viewModelScope,
            repository = repository,
            setProcessing = { active, msg -> updateProcessing(active, msg) },
            showMessage = { msg -> _userMessage.value = msg },
            recordRecentFile = { file, pages -> recordRecentFileAccess(file, pages) },
            publishCompletedOutput = { file, op, summary -> publishCompletedPdfOutput(file, op, summary) }
        )

    fun createLibraryFolder(name: String, colorHex: Long): Boolean {
        val created = libraryOrganizationStore.createFolder(name, colorHex)
        _userMessage.value = if (created != null) {
            str(R.string.library_folder_created_msg, created.name)
        } else {
            str(R.string.library_folder_duplicate_msg)
        }
        return created != null
    }

    fun renameLibraryFolder(folderId: String, newName: String, newColorHex: Long? = null): Boolean {
        val ok = libraryOrganizationStore.renameFolder(folderId, newName, newColorHex)
        if (!ok) _userMessage.value = str(R.string.library_folder_duplicate_msg)
        return ok
    }

    fun deleteLibraryFolder(folderId: String) {
        libraryOrganizationStore.deleteFolder(folderId)
        _userMessage.value = str(R.string.library_folder_deleted_msg)
    }

    fun assignFileToFolder(filePath: String, folderId: String?) {
        libraryOrganizationStore.assignFileToFolder(filePath, folderId)
    }

    fun assignSelectedFilesToFolder(projectIds: Set<Long>, folderId: String?) {
        val paths = historyState.value.filter { it.id in projectIds }.map { it.outputFilePath }
        libraryOrganizationStore.assignFilesToFolder(paths, folderId)
        clearLibraryProjectSelection()
        val folderName = libraryFolders.value.firstOrNull { it.id == folderId }?.name
        _userMessage.value = if (folderName != null) {
            str(R.string.library_moved_files_to_folder, paths.size, folderName)
        } else {
            str(R.string.library_removed_from_folder, paths.size)
        }
    }

    fun createLibraryTag(name: String, colorHex: Long): Boolean {
        val created = libraryOrganizationStore.createTag(name, colorHex)
        _userMessage.value = if (created != null) {
            str(R.string.library_tag_created_msg, created.name)
        } else {
            str(R.string.library_tag_duplicate_msg)
        }
        return created != null
    }

    fun deleteLibraryTag(tagId: String) {
        libraryOrganizationStore.deleteTag(tagId)
        _userMessage.value = str(R.string.library_tag_deleted_msg)
    }

    fun toggleTagForFile(filePath: String, tagId: String) {
        libraryOrganizationStore.toggleTagForFile(filePath, tagId)
    }

    fun addTagToSelectedFiles(projectIds: Set<Long>, tagId: String) {
        val paths = historyState.value.filter { it.id in projectIds }.map { it.outputFilePath }
        libraryOrganizationStore.addTagToFiles(paths, tagId)
        clearLibraryProjectSelection()
        val tagName = libraryTags.value.firstOrNull { it.id == tagId }?.name ?: ""
        _userMessage.value = str(R.string.library_tagged_files_msg, paths.size, tagName)
    }

    fun toggleFavoriteFile(path: String) {
        val nowFavorite = favoritesStore.toggleFavoriteFile(path)
        viewModelScope.launch {
            repository.setFavoriteByPath(path, nowFavorite)
        }
        _userMessage.value = if (nowFavorite) {
            str(R.string.favorites_added_msg)
        } else {
            str(R.string.favorites_removed_msg)
        }
    }

    fun togglePinnedHubTool(tool: PdfOperationType) {
        val changed = favoritesStore.togglePinnedTool(tool)
        if (!changed) {
            val isPinned = pinnedHubTools.value.contains(tool)
            _userMessage.value = if (isPinned) {
                str(R.string.hub_customize_min_reached, com.example.ui.util.FavoritesStore.MIN_PINNED_TOOLS)
            } else {
                str(R.string.hub_customize_max_reached, com.example.ui.util.FavoritesStore.MAX_PINNED_TOOLS)
            }
        }
    }

    fun resetPinnedHubTools() {
        favoritesStore.resetPinnedTools()
        _userMessage.value = str(R.string.hub_customize_reset_done)
    }

    private fun str(@androidx.annotation.StringRes resId: Int, vararg args: Any): String =
        getApplication<Application>().getString(resId, *args)

    // Theme Mode State
    private val _themeMode = MutableStateFlow(
        run {
            val modeStr = prefs.getString("pref_theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
            try { ThemeMode.valueOf(modeStr) } catch (_: Exception) { ThemeMode.SYSTEM }
        }
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString("pref_theme_mode", mode.name).apply()
        _themeMode.value = mode
    }

    // Session Counter & Splash State (survives Activity configuration changes)
    var hasShownSplashSession: Boolean = false

    private val _sessionCount = MutableStateFlow(0)
    val sessionCount: StateFlow<Int> = _sessionCount.asStateFlow()

    // Onboarding State
    private val _isOnboardingCompleted = MutableStateFlow(
        prefs.getBoolean("pref_onboarding_completed", false)
    )
    val isOnboardingCompleted: StateFlow<Boolean> = _isOnboardingCompleted.asStateFlow()

    // Interactive Tool Coachmark Overlay State (opt-in via Hub guide button or Settings — never auto-pops)
    private val _showToolCoachmark = MutableStateFlow(false)
    val showToolCoachmark: StateFlow<Boolean> = _showToolCoachmark.asStateFlow()

    fun completeToolCoachmark() {
        prefs.edit().putBoolean("pref_tool_coachmark_completed", true).apply()
        _showToolCoachmark.value = false
    }

    fun startToolCoachmark() {
        _showToolCoachmark.value = true
    }

    fun completeOnboarding() {
        prefs.edit().putBoolean("pref_onboarding_completed", true).apply()
        _isOnboardingCompleted.value = true
    }

    fun resetOnboardingForTesting() {
        prefs.edit()
            .putBoolean("pref_onboarding_completed", false)
            .apply()
        _isOnboardingCompleted.value = false
        _showToolCoachmark.value = false
    }

    // Polite Ad Dialog state after PDF actions
    private val _showPoliteAdDialog = MutableStateFlow(false)
    val showPoliteAdDialog: StateFlow<Boolean> = _showPoliteAdDialog.asStateFlow()

    fun dismissPoliteAdDialog() {
        _showPoliteAdDialog.value = false
    }

    // Engagement Popups State (Rate 5 Stars & Share App)
    val satisfactionManager = com.example.ui.util.SatisfactionManager.getInstance(application)
    val showHomeDonationBanner: StateFlow<Boolean> = satisfactionManager.showHomeDonationBanner
    val isSupporter: StateFlow<Boolean> = satisfactionManager.isSupporter

    // Application-scoped Google Play Billing Repository wrapper
    val billingRepository = com.example.ui.billing.BillingRepository.getInstance(application)
    val availableTips: StateFlow<List<com.example.ui.billing.TipProduct>> = billingRepository.availableTips
    val billingStatus: StateFlow<com.example.ui.billing.BillingStatus> = billingRepository.billingStatus

    fun purchaseTip(
        tip: com.example.ui.billing.TipProduct,
        activity: android.app.Activity? = null
    ) {
        billingRepository.launchTipPurchase(
            explicitActivity = activity,
            tip = tip
        ) { _, msg ->
            _userMessage.value = msg
        }
    }

    private val _showDonationDialog = MutableStateFlow(false)
    val showDonationDialog: StateFlow<Boolean> = _showDonationDialog.asStateFlow()

    fun openDonationDialog() {
        _showDonationDialog.value = true
    }

    fun dismissDonationDialog() {
        _showDonationDialog.value = false
    }

    fun dismissHomeDonationBanner() {
        satisfactionManager.dismissHomeBanner()
    }

    private val _completedOperationCount = MutableStateFlow(
        prefs.getInt("pref_completed_operations_count", 0)
    )
    val completedOperationCount: StateFlow<Int> = _completedOperationCount.asStateFlow()

    private val _showRateDialog = MutableStateFlow(false)
    val showRateDialog: StateFlow<Boolean> = _showRateDialog.asStateFlow()

    private val _showShareDialog = MutableStateFlow(false)
    val showShareDialog: StateFlow<Boolean> = _showShareDialog.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private enum class PendingEngagementPrompt {
        RATE,
        SHARE,
        DONATION,
        POLITE_AD
    }

    private var sessionPromptShown = false
    private var pendingEngagementPrompt: PendingEngagementPrompt? = null

    // Storage Management (Clear Temp Files Utility)
    private val _tempFilesSize = MutableStateFlow("0 B")
    val tempFilesSize: StateFlow<String> = _tempFilesSize.asStateFlow()

    fun updateTempFilesSize() {
        val tempFilesSize = _tempFilesSize
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<android.app.Application>()
                var sizeBytes = 0L
                val cacheDirs = listOf(
                    "imported_pdfs",
                    "imported_images",
                    "preview_watermark",
                    "scanned_embedded_images",
                    "converted_pdfs",
                    "image_cache"
                )
                cacheDirs.forEach { dirName ->
                    val dir = File(context.cacheDir, dirName)
                    if (dir.exists()) {
                        sizeBytes += getDirectorySize(dir)
                    }
                }
                val legacyConvertedDir = File(context.filesDir, "converted")
                if (legacyConvertedDir.exists()) {
                    sizeBytes += getDirectorySize(legacyConvertedDir)
                }
                context.cacheDir.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        sizeBytes += file.length()
                    }
                }
                tempFilesSize.value = PdfEngine.formatFileSize(sizeBytes)
            } catch (t: Throwable) {
                android.util.Log.e("PDFCraft_Logcat", "updateTempFilesSize failed", t)
            }
        }
    }

    private fun getDirectorySize(directory: File): Long {
        var size = 0L
        directory.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                size += getDirectorySize(file)
            } else {
                size += file.length()
            }
        }
        return size
    }

    fun clearTempFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<android.app.Application>()
            val cacheDirs = listOf(
                "imported_pdfs",
                "imported_images",
                "preview_watermark",
                "scanned_embedded_images",
                "converted_pdfs",
                "image_cache"
            )
            cacheDirs.forEach { dirName ->
                val dir = File(context.cacheDir, dirName)
                if (dir.exists()) {
                    deleteDirectoryContents(dir)
                }
            }
            val legacyConvertedDir = File(context.filesDir, "converted")
            if (legacyConvertedDir.exists()) {
                deleteDirectoryContents(legacyConvertedDir)
            }
            context.cacheDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    file.delete()
                }
            }
            updateTempFilesSize()
            _userMessage.value = str(R.string.vm_temp_files_cleared)
        }
    }

    private fun deleteDirectoryContents(directory: File) {
        directory.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                deleteDirectoryContents(file)
            }
            file.delete()
        }
    }

    companion object {
        private const val MIN_ENGAGEMENT_INTERVAL_MS = 14L * 24 * 60 * 60 * 1000L // 14 days minimum between any auto-prompts
        private const val MIN_DAYS_BEFORE_AUTO_PROMPTS = 3L
        private const val MIN_LAUNCHES_BEFORE_AUTO_PROMPTS = 3
        private const val MIN_RATE_PROMPT_THRESHOLD = 8
        private const val MIN_SHARE_PROMPT_THRESHOLD = 16
        private const val MAX_RATE_PROMPT_COUNT = 2
        private const val MAX_SHARE_PROMPT_COUNT = 1
        private const val POLITE_AD_OPERATION_INTERVAL = 12
    }

    fun checkForUpdateSuggestion() {
        if (sessionPromptShown || pendingEngagementPrompt != null) return
        if (!_isOnboardingCompleted.value ||
            _activeTool.value != null ||
            _activeViewerFile.value != null ||
            _lastCompletedOutputFile.value != null ||
            _showToolCoachmark.value ||
            _showDonationDialog.value ||
            _showRateDialog.value ||
            _showShareDialog.value ||
            _showPoliteAdDialog.value
        ) return
        val latestCode = FirebaseConfigManager.latestVersionCode.value
        val currentCode = com.example.BuildConfig.VERSION_CODE
        val skippedCode = prefs.getInt("pref_skipped_update_version_code", 0)
        val lastPromptTime = prefs.getLong("pref_last_prompt_timestamp", 0L)
        val now = System.currentTimeMillis()

        if (latestCode > currentCode && latestCode != skippedCode) {
            if (now - lastPromptTime >= MIN_ENGAGEMENT_INTERVAL_MS) {
                sessionPromptShown = true
                prefs.edit().putLong("pref_last_prompt_timestamp", now).apply()
                _showUpdateDialog.value = true
            }
        }
    }

    fun dismissUpdateDialog(skipThisVersion: Boolean = false) {
        _showUpdateDialog.value = false
        if (skipThisVersion) {
            val latestCode = FirebaseConfigManager.latestVersionCode.value
            prefs.edit().putInt("pref_skipped_update_version_code", latestCode).apply()
        }
    }

    fun openPlayStoreForUpdate(context: Context) {
        _showUpdateDialog.value = false
        try {
            val intent = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                Uri.parse("market://details?id=${context.packageName}")
            ).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    Uri.parse(FirebaseConfigManager.appShareUrl.value)
                ).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                _userMessage.value = str(R.string.settings_manage_settings_error)
            }
        }
    }

    fun onPdfOperationCompleted(operationName: String, deferPrompt: Boolean = false) {
        val count = prefs.getInt("pref_completed_operations_count", 0) + 1
        prefs.edit().putInt("pref_completed_operations_count", count).apply()
        _completedOperationCount.value = count
        satisfactionManager.onOperationCompleted()

        FirebaseConfigManager.logAnalyticsEvent(
            "pdf_operation_completed",
            mapOf("operation" to operationName, "total_count" to count)
        )

        if (sessionPromptShown || pendingEngagementPrompt != null) {
            return
        }

        val now = System.currentTimeMillis()
        val lastPromptTime = prefs.getLong("pref_last_prompt_timestamp", 0L)
        val cooldownPassed = (now - lastPromptTime) >= MIN_ENGAGEMENT_INTERVAL_MS
        val hasTenure = satisfactionManager.hasMinimumTenure(
            minDays = MIN_DAYS_BEFORE_AUTO_PROMPTS,
            minLaunches = MIN_LAUNCHES_BEFORE_AUTO_PROMPTS
        )

        val candidatePrompt: PendingEngagementPrompt? = when {
            !hasTenure || !cooldownPassed -> null
            else -> {
                val hasRated = prefs.getBoolean("pref_has_rated_app", false)
                val rateCount = prefs.getInt("pref_rate_prompt_shown_count", 0)
                val rateThreshold = FirebaseConfigManager.ratePromptThreshold.value.coerceAtLeast(MIN_RATE_PROMPT_THRESHOLD)

                val hasShared = prefs.getBoolean("pref_has_shared_app", false)
                val shareCount = prefs.getInt("pref_share_prompt_shown_count", 0)
                val shareThreshold = FirebaseConfigManager.sharePromptThreshold.value.coerceAtLeast(MIN_SHARE_PROMPT_THRESHOLD)

                when {
                    // Priority 1: Rating (8+ ops, 3+ days, 3+ launches, max 2 lifetime, 14+ day spacing)
                    !hasRated && count >= rateThreshold && rateCount < MAX_RATE_PROMPT_COUNT ->
                        PendingEngagementPrompt.RATE
                    // Priority 2: Share (16+ ops, max 1 lifetime, 14+ day spacing)
                    !hasShared && count >= shareThreshold && shareCount < MAX_SHARE_PROMPT_COUNT ->
                        PendingEngagementPrompt.SHARE
                    // Priority 3: Rare voluntary support suggestion (20+ ops, 14+ days, 6+ launches, max 2 lifetime, 60-day cooldown)
                    satisfactionManager.shouldAutoShowDonationDialog() ->
                        PendingEngagementPrompt.DONATION
                    // Fallback: Polite Ad dialog if explicitly enabled remotely (never for supporters, max 1 per session)
                    FirebaseConfigManager.isAdMobEnabled.value && !isSupporter.value && count % POLITE_AD_OPERATION_INTERVAL == 0 ->
                        PendingEngagementPrompt.POLITE_AD
                    else -> null
                }
            }
        }

        if (candidatePrompt != null) {
            if (deferPrompt) {
                pendingEngagementPrompt = candidatePrompt
            } else {
                showEngagementPrompt(candidatePrompt)
            }
        }
    }

    private fun showEngagementPrompt(prompt: PendingEngagementPrompt) {
        if (sessionPromptShown) return
        val now = System.currentTimeMillis()
        sessionPromptShown = true
        when (prompt) {
            PendingEngagementPrompt.RATE -> {
                val rateCount = prefs.getInt("pref_rate_prompt_shown_count", 0)
                prefs.edit()
                    .putLong("pref_last_prompt_timestamp", now)
                    .putInt("pref_rate_prompt_shown_count", rateCount + 1)
                    .apply()
                _showRateDialog.value = true
            }
            PendingEngagementPrompt.SHARE -> {
                val shareCount = prefs.getInt("pref_share_prompt_shown_count", 0)
                prefs.edit()
                    .putLong("pref_last_prompt_timestamp", now)
                    .putInt("pref_share_prompt_shown_count", shareCount + 1)
                    .apply()
                _showShareDialog.value = true
            }
            PendingEngagementPrompt.DONATION -> {
                satisfactionManager.markAutoDonationPromptShown()
                prefs.edit().putLong("pref_last_prompt_timestamp", now).apply()
                _showDonationDialog.value = true
            }
            PendingEngagementPrompt.POLITE_AD -> {
                if (!isSupporter.value && FirebaseConfigManager.isAdMobEnabled.value) {
                    prefs.edit().putLong("pref_last_prompt_timestamp", now).apply()
                    _showPoliteAdDialog.value = true
                }
            }
        }
    }

    fun dismissRateDialog(neverAskAgain: Boolean = false) {
        _showRateDialog.value = false
        prefs.edit().putBoolean("pref_rate_dismissed_session", true).apply()
        if (neverAskAgain) {
            prefs.edit().putBoolean("pref_has_rated_app", true).apply()
        }
    }

    /**
     * Routes all users neutrally to Google Play Store without rating gating (Play policy compliant).
     */
    fun submitRateApp(rating: Int, context: Context) {
        prefs.edit().putBoolean("pref_has_rated_app", true).apply()
        _showRateDialog.value = false
        FirebaseConfigManager.logAnalyticsEvent("rate_app_submitted", mapOf("rating" to rating))

        try {
            val appPackageName = context.packageName
            val intent = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                Uri.parse("market://details?id=$appPackageName")
            ).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")
                ).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                _userMessage.value = context.getString(R.string.rate_feedback_thanks)
            }
        }
    }

    fun dismissShareDialog(neverAskAgain: Boolean = false) {
        _showShareDialog.value = false
        prefs.edit().putBoolean("pref_share_dismissed_session", true).apply()
        if (neverAskAgain) {
            prefs.edit().putBoolean("pref_has_shared_app", true).apply()
        }
    }

    fun performShareApp(context: Context) {
        prefs.edit().putBoolean("pref_has_shared_app", true).apply()
        _showShareDialog.value = false
        FirebaseConfigManager.logAnalyticsEvent("share_app_clicked")

        val shareUrl = FirebaseConfigManager.appShareUrl.value
        val shareSubject = context.getString(R.string.share_dialog_title)
        val shareDesc = context.getString(R.string.share_dialog_desc)
        val chooserTitle = context.getString(R.string.dialog_share_app)
        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, shareSubject)
            putExtra(
                android.content.Intent.EXTRA_TEXT,
                "$shareSubject\n\n$shareDesc\n\n$shareUrl"
            )
        }
        try {
            val chooser = android.content.Intent.createChooser(shareIntent, chooserTitle)
            chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: Exception) {
            _userMessage.value = str(R.string.vm_share_failed, e.localizedMessage ?: "")
        }
    }

    fun dismissAllTransientDialogs() {
        _lastCompletedOutputFile.value = null
        _lastCompletedOperationSummary.value = ""
        _showDonationDialog.value = false
        _showRateDialog.value = false
        _showShareDialog.value = false
        _showUpdateDialog.value = false
        _showPoliteAdDialog.value = false
        _showToolCoachmark.value = false
        clearSelectedMetadata()
    }

    val historyState: StateFlow<List<PdfProjectEntity>> = repository.allProjects
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val favoritesState: StateFlow<List<PdfProjectEntity>> = repository.favoriteProjects
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _recentSearchQuery = MutableStateFlow("")
    val recentSearchQuery: StateFlow<String> = _recentSearchQuery.asStateFlow()

    private val _selectedRecentPaths = MutableStateFlow<Set<String>>(emptySet())
    val selectedRecentPaths: StateFlow<Set<String>> = _selectedRecentPaths.asStateFlow()

    private val _isRecentMultiSelectMode = MutableStateFlow(false)
    val isRecentMultiSelectMode: StateFlow<Boolean> = _isRecentMultiSelectMode.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val recentFilesState: StateFlow<List<RecentFileEntity>> = _recentSearchQuery
        .flatMapLatest { query -> repository.searchRecentFiles(query) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun setRecentSearchQuery(query: String) {
        _recentSearchQuery.value = query
    }

    fun toggleRecentMultiSelectMode() {
        _isRecentMultiSelectMode.value = !_isRecentMultiSelectMode.value
        if (!_isRecentMultiSelectMode.value) {
            _selectedRecentPaths.value = emptySet()
        }
    }

    fun toggleRecentFileSelection(filePath: String) {
        val current = _selectedRecentPaths.value.toMutableSet()
        if (current.contains(filePath)) {
            current.remove(filePath)
        } else {
            current.add(filePath)
        }
        _selectedRecentPaths.value = current
        if (current.isNotEmpty()) {
            _isRecentMultiSelectMode.value = true
        }
    }

    fun selectAllRecentFiles(files: List<RecentFileEntity>) {
        _selectedRecentPaths.value = files.map { it.filePath }.toSet()
        _isRecentMultiSelectMode.value = true
    }

    fun clearRecentFileSelection() {
        _selectedRecentPaths.value = emptySet()
        _isRecentMultiSelectMode.value = false
    }

    fun deleteSelectedRecentFiles() {
        val paths = _selectedRecentPaths.value.toList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            repository.removeRecentFiles(paths)
            _selectedRecentPaths.value = emptySet()
            _isRecentMultiSelectMode.value = false
            _userMessage.value = str(R.string.vm_deleted_recent_items, paths.size)
        }
    }

    fun scanPdfEmbeddedImages(context: Context, uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_scanning_images)
            try {
                val files = com.example.data.pdf.PdfBoxPreviewService.scanEmbeddedImagesWithPdfBox(context, uri)
                _extractedImages.value = files
                _userMessage.value = str(R.string.vm_found_images, files.size)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun saveImageToGallery(context: Context, imageFile: File) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_saving_image)
            try {
                val savedUri = PdfEngine.saveImageToGallery(context, imageFile)
                if (savedUri != null) {
                    _userMessage.value = str(R.string.vm_saved_to_gallery, imageFile.name)
                } else {
                    _userMessage.value = str(R.string.vm_save_gallery_failed)
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // Last completed output file for instant Open / Share / Save to Downloads dialog
    private val _lastCompletedOutputFile = MutableStateFlow<File?>(null)
    val lastCompletedOutputFile: StateFlow<File?> = _lastCompletedOutputFile.asStateFlow()

    private val _lastCompletedOperationSummary = MutableStateFlow("")
    val lastCompletedOperationSummary: StateFlow<String> = _lastCompletedOperationSummary.asStateFlow()

    fun dismissCompletedOutputFileDialog(surfacePendingPrompt: Boolean = true) {
        _lastCompletedOutputFile.value = null
        _lastCompletedOperationSummary.value = ""
        val queued = pendingEngagementPrompt
        pendingEngagementPrompt = null
        if (surfacePendingPrompt && queued != null && _activeViewerFile.value == null) {
            showEngagementPrompt(queued)
        }
    }

    private suspend fun publishCompletedPdfOutput(outputFile: File, operationName: String, summary: String) {
        // Automatically mirror a copy to public Downloads/PDFCraft so users can always find it in Files/Downloads
        PdfEngine.savePdfToDownloads(getApplication(), outputFile)
        _lastCompletedOutputFile.value = outputFile
        _lastCompletedOperationSummary.value = summary
        onPdfOperationCompleted(operationName, deferPrompt = true)
    }

    fun saveFileToDownloadsExplicitly(context: Context, pdfFile: File) {
        viewModelScope.launch {
            val savedUri = PdfEngine.savePdfToDownloads(context, pdfFile)
            if (savedUri != null) {
                _userMessage.value = str(R.string.vm_saved_to_downloads, pdfFile.name)
            } else {
                _userMessage.value = str(R.string.vm_save_downloads_failed)
            }
        }
    }

    fun inferMimeType(file: File): String = when (file.extension.lowercase()) {
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "txt", "md", "log", "csv" -> "text/plain"
        "html", "htm" -> "text/html"
        else -> "*/*"
    }

    fun shareFile(context: Context, file: File, mimeType: String? = null) {
        if (!file.exists()) {
            _userMessage.value = str(R.string.vm_file_not_found)
            return
        }
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file
            )
            val resolvedMime = mimeType ?: inferMimeType(file)
            val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = resolvedMime
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = android.content.Intent.createChooser(shareIntent, file.name).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            _userMessage.value = str(R.string.vm_share_failed, e.localizedMessage ?: "")
        }
    }

    fun sharePdfFile(context: Context, pdfFile: File) {
        shareFile(context, pdfFile, "application/pdf")
    }

    private val _selectedLibraryProjectIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedLibraryProjectIds: StateFlow<Set<Long>> = _selectedLibraryProjectIds.asStateFlow()

    private val _isLibraryMultiSelectMode = MutableStateFlow(false)
    val isLibraryMultiSelectMode: StateFlow<Boolean> = _isLibraryMultiSelectMode.asStateFlow()

    fun toggleLibraryMultiSelectMode() {
        _isLibraryMultiSelectMode.value = !_isLibraryMultiSelectMode.value
        if (!_isLibraryMultiSelectMode.value) {
            _selectedLibraryProjectIds.value = emptySet()
        }
    }

    fun toggleLibraryProjectSelection(id: Long) {
        val current = _selectedLibraryProjectIds.value.toMutableSet()
        if (current.contains(id)) {
            current.remove(id)
        } else {
            current.add(id)
        }
        _selectedLibraryProjectIds.value = current
        if (current.isNotEmpty()) {
            _isLibraryMultiSelectMode.value = true
        }
    }

    fun selectAllLibraryProjects(projects: List<PdfProjectEntity>) {
        _selectedLibraryProjectIds.value = projects.map { it.id }.toSet()
        _isLibraryMultiSelectMode.value = true
    }

    fun clearLibraryProjectSelection() {
        _selectedLibraryProjectIds.value = emptySet()
        _isLibraryMultiSelectMode.value = false
    }

    fun bulkRenameProjects(projectIds: List<Long>, patternOrPrefix: String) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_bulk_renaming, projectIds.size)
            try {
                val allProjects = historyState.value
                val targetProjects = allProjects.filter { it.id in projectIds }
                val dateStamp = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.getDefault()).format(java.util.Date())
                val hasNumberPlaceholder = patternOrPrefix.contains("{N}")

                val renamedCount = withContext(Dispatchers.IO) {
                    var count = 0
                    targetProjects.forEachIndexed { index, project ->
                        val oldFilePath = project.outputFilePath
                        val oldFile = File(oldFilePath)
                        val ext = if (oldFile.extension.isNotBlank()) oldFile.extension else "pdf"
                        var resolved = patternOrPrefix
                            .replace("{DATE}", dateStamp)
                            .replace("{N}", (index + 1).toString())
                        if (!hasNumberPlaceholder && targetProjects.size > 1) {
                            resolved = "${resolved}_${index + 1}"
                        }
                        val newTitleRaw = resolved.ifBlank { "Document_${index + 1}" }
                        val newFileName = if (newTitleRaw.endsWith(".$ext", ignoreCase = true)) newTitleRaw else "$newTitleRaw.$ext"

                        if (oldFile.exists()) {
                            val resultPath = repository.renameProjectFile(project.id, oldFilePath, newFileName)
                            if (resultPath != null) {
                                favoritesStore.onFileRenamed(oldFilePath, resultPath)
                                libraryOrganizationStore.onFileRenamed(oldFilePath, resultPath)
                                readerProgressStore.onFileRenamed(oldFilePath, resultPath)
                                count++
                            }
                        }
                    }
                    count
                }
                _selectedLibraryProjectIds.value = emptySet()
                _isLibraryMultiSelectMode.value = false
                _userMessage.value = str(R.string.vm_bulk_renamed_success, renamedCount)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun recordRecentFileAccess(file: File, pageCount: Int = 0) {
        if (!file.exists()) return
        viewModelScope.launch {
            repository.recordRecentFileAccess(
                filePath = file.absolutePath,
                fileName = file.name,
                fileSizeFormatted = PdfEngine.formatFileSize(file.length()),
                pageCount = pageCount
            )
        }
    }

    fun removeRecentFile(filePath: String) {
        viewModelScope.launch {
            repository.removeRecentFile(filePath)
            _userMessage.value = str(R.string.vm_removed_recent_file)
        }
    }

    fun clearRecentFiles() {
        viewModelScope.launch {
            repository.clearRecentFiles()
            _userMessage.value = str(R.string.vm_recent_cleared)
        }
    }

    fun deleteProjectWithFile(id: Long, filePath: String) {
        viewModelScope.launch {
            repository.deleteProjectWithFile(id, filePath, deleteFromDisk = true)
            favoritesStore.removeFavoriteFile(filePath)
            libraryOrganizationStore.onFileDeleted(filePath)
            readerProgressStore.onFileDeleted(filePath)
            _userMessage.value = str(R.string.vm_pdf_deleted)
        }
    }

    fun renameProjectFile(id: Long, oldFilePath: String, newName: String) {
        viewModelScope.launch {
            val newPath = repository.renameProjectFile(id, oldFilePath, newName)
            if (newPath != null) {
                favoritesStore.onFileRenamed(oldFilePath, newPath)
                libraryOrganizationStore.onFileRenamed(oldFilePath, newPath)
                readerProgressStore.onFileRenamed(oldFilePath, newPath)
                _userMessage.value = str(R.string.vm_renamed_file, File(newPath).name)
            } else {
                _userMessage.value = str(R.string.vm_rename_failed)
            }
        }
    }

    // Navigation Tab
    private val _currentTab = MutableStateFlow(0)
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    private val _activeTool = MutableStateFlow<PdfOperationType?>(null)
    val activeTool: StateFlow<PdfOperationType?> = _activeTool.asStateFlow()

    fun setActiveTool(tool: PdfOperationType?) {
        _activeTool.value = tool
        if (tool != null) {
            FirebaseConfigManager.logAnalyticsEvent("tool_opened", mapOf("tool" to tool.name))
            FirebaseConfigManager.logScreenView("ToolScreen_${tool.name}")
        } else {
            FirebaseConfigManager.logScreenView("HubTab_Back")
        }
    }

    fun selectTab(index: Int) {
        _currentTab.value = index
        _activeTool.value = null
        val tabName = when (index) {
            0 -> "Hub"
            1 -> "Tools"
            2 -> "Library"
            3 -> "Settings"
            else -> "Unknown"
        }
        FirebaseConfigManager.logAnalyticsEvent("tab_selected", mapOf("tab" to tabName))
        FirebaseConfigManager.logScreenView("Tab_${tabName}")
    }

    // Common Processing State
    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _processingMessage = MutableStateFlow("")
    val processingMessage: StateFlow<String> = _processingMessage.asStateFlow()

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage.asStateFlow()

    fun clearUserMessage() {
        _userMessage.value = null
    }

    fun showUserMessage(message: String) {
        _userMessage.value = message
    }

    // --- MERGE TAB STATE ---
    private val _mergePages = MutableStateFlow<List<PdfPageSourceItem>>(emptyList())
    val mergePages: StateFlow<List<PdfPageSourceItem>> = _mergePages.asStateFlow()

    private val _mergeThumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val mergeThumbnails: StateFlow<Map<String, Bitmap>> = _mergeThumbnails.asStateFlow()

    private val _mergeOutputName = MutableStateFlow("PDFCraft_Merged.pdf")
    val mergeOutputName: StateFlow<String> = _mergeOutputName.asStateFlow()

    private val _selectedMergePageIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedMergePageIds: StateFlow<Set<String>> = _selectedMergePageIds.asStateFlow()

    fun setMergeOutputName(name: String) {
        _mergeOutputName.value = name
    }

    fun addPdfsToMerge(uris: List<Uri>) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_importing_thumbnails)
            try {
                val newPages = mutableListOf<PdfPageSourceItem>()
                val newThumbnails = _mergeThumbnails.value.toMutableMap()

                for (uri in uris) {
                    val mimeType = getApplication<android.app.Application>().contentResolver.getType(uri) ?: ""
                    val isImage = mimeType.startsWith("image/") || 
                            uri.path?.lowercase()?.let { path ->
                                path.endsWith(".jpg") || path.endsWith(".jpeg") || 
                                path.endsWith(".png") || path.endsWith(".webp") || 
                                path.endsWith(".bmp")
                            } == true

                    if (isImage) {
                        val localFile = PdfEngine.getLocalImageFileFromUri(getApplication(), uri)
                        val itemId = java.util.UUID.randomUUID().toString()
                        val pageItem = PdfPageSourceItem(
                            id = itemId,
                            sourceTitle = localFile.name,
                            sourceUri = Uri.fromFile(localFile),
                            originalPageIndex = -1 // Indicates an image page
                        )
                        newPages.add(pageItem)

                        // Render image thumbnail
                        val bmp = PdfEngine.renderImageThumbnail(getApplication(), localFile)
                        if (bmp != null) {
                            newThumbnails[itemId] = bmp
                        }
                    } else {
                        val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                        val pageCount = PdfEngine.getPageCount(file)

                        val maxEagerThumbnails = 60
                        val remainingSlots = (maxEagerThumbnails - newThumbnails.size).coerceAtLeast(0)
                        val renderedBatch = if (remainingSlots > 0 && pageCount > 0) {
                            PdfEngine.renderPageThumbnailsBatch(
                                context = getApplication(),
                                file = file,
                                maxPages = minOf(pageCount, remainingSlots)
                            )
                        } else {
                            emptyMap()
                        }

                        for (i in 0 until pageCount) {
                            val itemId = java.util.UUID.randomUUID().toString()
                            val pageItem = PdfPageSourceItem(
                                id = itemId,
                                sourceTitle = file.name,
                                sourceUri = Uri.fromFile(file),
                                originalPageIndex = i
                            )
                            newPages.add(pageItem)

                            renderedBatch[i]?.let { bmp ->
                                newThumbnails[itemId] = bmp
                            }
                        }
                    }
                }

                _mergePages.value = _mergePages.value + newPages
                _mergeThumbnails.value = newThumbnails
                _userMessage.value = str(R.string.vm_added_items_studio, newPages.size)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun moveMergePage(fromIndex: Int, toIndex: Int) {
        val list = _mergePages.value.toMutableList()
        if (fromIndex in list.indices && toIndex in list.indices) {
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            _mergePages.value = list
        }
    }

    fun rotateMergePage(itemId: String) {
        val list = _mergePages.value.toMutableList()
        val index = list.indexOfFirst { it.id == itemId }
        if (index != -1) {
            val oldItem = list[index]
            list[index] = oldItem.copy(rotationDegrees = ((oldItem.rotationDegrees + 90) % 360 + 360) % 360)
            _mergePages.value = list
        }
    }

    fun toggleMergePageSelection(itemId: String) {
        val current = _selectedMergePageIds.value
        _selectedMergePageIds.value = if (current.contains(itemId)) {
            current - itemId
        } else {
            current + itemId
        }
    }

    fun selectAllMergePages() {
        _selectedMergePageIds.value = _mergePages.value.map { it.id }.toSet()
    }

    fun clearMergePageSelection() {
        _selectedMergePageIds.value = emptySet()
    }

    fun rotateSelectedMergePages(degrees: Int) {
        val selectedIds = _selectedMergePageIds.value
        if (selectedIds.isEmpty()) return
        val list = _mergePages.value.map { item ->
            if (selectedIds.contains(item.id)) {
                item.copy(rotationDegrees = ((item.rotationDegrees + degrees) % 360 + 360) % 360)
            } else {
                item
            }
        }
        _mergePages.value = list
    }

    fun rotateAllMergePages(degrees: Int) {
        val list = _mergePages.value.map { item ->
            item.copy(rotationDegrees = ((item.rotationDegrees + degrees) % 360 + 360) % 360)
        }
        _mergePages.value = list
    }

    fun removeMergePage(itemId: String) {
        _mergePages.value = _mergePages.value.filterNot { it.id == itemId }
        _mergeThumbnails.value = _mergeThumbnails.value - itemId
        _selectedMergePageIds.value = _selectedMergePageIds.value - itemId
    }

    fun clearMergeGrid() {
        _mergePages.value = emptyList()
        _mergeThumbnails.value = emptyMap()
        _selectedMergePageIds.value = emptySet()
    }

    fun executeMerge() {
        val pages = _mergePages.value
        if (pages.isEmpty()) {
            _userMessage.value = str(R.string.vm_select_at_least_one_page)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_merging_pages, pages.size)
            try {
                val totalOriginalBytes = withContext(Dispatchers.IO) {
                    pages.map { it.sourceUri }.distinct().sumOf { uri ->
                        PdfEngine.getLocalFileFromUri(getApplication(), uri).length()
                    }
                }

                val outputFile = repository.mergePages(
                    context = getApplication(),
                    pageItems = pages,
                    outputName = _mergeOutputName.value,
                    originalSizeBytes = totalOriginalBytes
                )

                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "merge",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- PDFBOX DIRECT DOCUMENT MERGE STATE ---
    private val _selectedPdfDocuments = MutableStateFlow<List<PdfDocumentInfo>>(emptyList())
    val selectedPdfDocuments: StateFlow<List<PdfDocumentInfo>> = _selectedPdfDocuments.asStateFlow()

    fun addPdfDocumentsForPdfBoxMerge(uris: List<Uri>) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val newDocs = mutableListOf<PdfDocumentInfo>()
                for (uri in uris) {
                    val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                    val pageCount = readPageCountSafely(file).coerceAtLeast(1)

                    newDocs.add(
                        PdfDocumentInfo(
                            title = file.name,
                            sizeFormatted = PdfEngine.formatFileSize(file.length()),
                            sizeBytes = file.length(),
                            pageCount = pageCount,
                            uri = Uri.fromFile(file)
                        )
                    )
                }
                _selectedPdfDocuments.value = _selectedPdfDocuments.value + newDocs
                _userMessage.value = str(R.string.vm_added_docs_merge, newDocs.size)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun removePdfDocumentForPdfBoxMerge(id: String) {
        _selectedPdfDocuments.value = _selectedPdfDocuments.value.filterNot { it.id == id }
    }

    fun movePdfDocumentForPdfBoxMerge(fromIndex: Int, toIndex: Int) {
        val list = _selectedPdfDocuments.value.toMutableList()
        if (fromIndex in list.indices && toIndex in list.indices) {
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            _selectedPdfDocuments.value = list
        }
    }

    fun clearPdfDocumentsForPdfBoxMerge() {
        _selectedPdfDocuments.value = emptyList()
    }

    fun executePdfBoxMerge(customOutputName: String? = null) {
        val docs = _selectedPdfDocuments.value
        if (docs.isEmpty()) {
            _userMessage.value = str(R.string.vm_select_pdf_first)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_merging_files, docs.size)
            try {
                val uris = docs.map { it.uri }
                val name = customOutputName?.takeIf { it.isNotBlank() } ?: _mergeOutputName.value
                val totalBytes = docs.sumOf { it.sizeBytes }

                val outputFile = repository.mergePdfFilesWithPdfBox(
                    context = getApplication(),
                    pdfUris = uris,
                    outputName = name,
                    originalSizeBytes = totalBytes
                )

                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "merge_pdfbox",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- SPLIT TAB STATE ---
    private val _splitSourceUri = MutableStateFlow<Uri?>(null)
    val splitSourceUri: StateFlow<Uri?> = _splitSourceUri.asStateFlow()

    private val _splitSourceFile = MutableStateFlow<File?>(null)
    val splitSourceFile: StateFlow<File?> = _splitSourceFile.asStateFlow()

    private val _splitTotalPages = MutableStateFlow(0)
    val splitTotalPages: StateFlow<Int> = _splitTotalPages.asStateFlow()

    private val _splitSelectedPages = MutableStateFlow<Set<Int>>(emptySet())
    val splitSelectedPages: StateFlow<Set<Int>> = _splitSelectedPages.asStateFlow()

    private val _splitPageRotations = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val splitPageRotations: StateFlow<Map<Int, Int>> = _splitPageRotations.asStateFlow()

    private val _splitDeletedPages = MutableStateFlow<Set<Int>>(emptySet())
    val splitDeletedPages: StateFlow<Set<Int>> = _splitDeletedPages.asStateFlow()

    private val _splitThumbnails = MutableStateFlow<List<Bitmap?>>(emptyList())
    val splitThumbnails: StateFlow<List<Bitmap?>> = _splitThumbnails.asStateFlow()

    private val _splitMode = MutableStateFlow(SplitMode.COMBINE_SELECTED)
    val splitMode: StateFlow<SplitMode> = _splitMode.asStateFlow()

    fun setSplitMode(mode: SplitMode) {
        _splitMode.value = mode
    }

    fun loadPdfForSplit(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                _splitSourceUri.value = Uri.fromFile(file)
                _splitSourceFile.value = file

                val thumbnails = mutableListOf<Bitmap?>()
                var count = 0
                val context = getApplication<android.app.Application>()
                val density = context.resources.displayMetrics.density
                val targetWidthPx = (180 * density).toInt().coerceAtLeast(100)

                val maxPreRenderedSplitThumbnails = 60
                withContext(Dispatchers.IO) {
                    var pfd: android.os.ParcelFileDescriptor? = null
                    var renderer: android.graphics.pdf.PdfRenderer? = null
                    try {
                        pfd = android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                        renderer = android.graphics.pdf.PdfRenderer(pfd)
                        count = renderer.pageCount
                        val adaptiveWidthPx = if (count > 30) (targetWidthPx * 0.75f).toInt().coerceAtLeast(90) else targetWidthPx
                        for (i in 0 until count) {
                            if (i >= maxPreRenderedSplitThumbnails) {
                                thumbnails.add(null)
                                continue
                            }
                            var page: android.graphics.pdf.PdfRenderer.Page? = null
                            try {
                                page = renderer.openPage(i)
                                val pw = page.width.coerceAtLeast(1)
                                val ph = page.height.coerceAtLeast(1)
                                val targetHeightPx = (adaptiveWidthPx * (ph.toFloat() / pw.toFloat())).toInt().coerceIn(80, 1000)
                                val bmp = Bitmap.createBitmap(adaptiveWidthPx, targetHeightPx, Bitmap.Config.ARGB_8888)
                                val canvas = android.graphics.Canvas(bmp)
                                canvas.drawColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                thumbnails.add(bmp)
                            } catch (_: Throwable) {
                                thumbnails.add(null)
                            } finally {
                                try { page?.close() } catch (_: Throwable) {}
                            }
                        }
                    } finally {
                        try { renderer?.close() } catch (_: Throwable) {}
                        try { pfd?.close() } catch (_: Throwable) {}
                    }
                }

                _splitTotalPages.value = count
                _splitSelectedPages.value = (0 until count).toSet() // Select all by default
                _splitPageRotations.value = emptyMap()
                _splitDeletedPages.value = emptySet()
                _splitThumbnails.value = thumbnails
                recordRecentFileAccess(file, count)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun toggleSplitPageSelection(pageIdx: Int) {
        if (_splitDeletedPages.value.contains(pageIdx)) return
        val current = _splitSelectedPages.value.toMutableSet()
        if (current.contains(pageIdx)) {
            current.remove(pageIdx)
        } else {
            current.add(pageIdx)
        }
        _splitSelectedPages.value = current
    }

    fun selectAllSplitPages() {
        _splitSelectedPages.value = (0 until _splitTotalPages.value).filterNot { _splitDeletedPages.value.contains(it) }.toSet()
    }

    fun clearSplitPageSelection() {
        _splitSelectedPages.value = emptySet()
    }

    fun selectOddSplitPages() {
        _splitSelectedPages.value = (0 until _splitTotalPages.value)
            .filter { it % 2 == 0 && !_splitDeletedPages.value.contains(it) }
            .toSet()
    }

    fun selectEvenSplitPages() {
        _splitSelectedPages.value = (0 until _splitTotalPages.value)
            .filter { it % 2 != 0 && !_splitDeletedPages.value.contains(it) }
            .toSet()
    }

    fun rotateSingleSplitPage(pageIndex: Int, degrees: Int) {
        val currentRotations = _splitPageRotations.value.toMutableMap()
        val oldDeg = currentRotations[pageIndex] ?: 0
        val newDeg = (oldDeg + degrees) % 360
        currentRotations[pageIndex] = if (newDeg < 0) newDeg + 360 else newDeg
        _splitPageRotations.value = currentRotations
    }

    fun rotateSelectedSplitPages(degrees: Int) {
        val currentRotations = _splitPageRotations.value.toMutableMap()
        for (pageIdx in _splitSelectedPages.value) {
            val oldDeg = currentRotations[pageIdx] ?: 0
            val newDeg = (oldDeg + degrees) % 360
            currentRotations[pageIdx] = if (newDeg < 0) newDeg + 360 else newDeg
        }
        _splitPageRotations.value = currentRotations
    }

    fun resetSplitPageRotations() {
        _splitPageRotations.value = emptyMap()
    }

    fun toggleDeleteSplitPage(pageIndex: Int) {
        val deleted = _splitDeletedPages.value.toMutableSet()
        val selected = _splitSelectedPages.value.toMutableSet()
        if (deleted.contains(pageIndex)) {
            deleted.remove(pageIndex)
            selected.add(pageIndex)
        } else {
            deleted.add(pageIndex)
            selected.remove(pageIndex)
        }
        _splitDeletedPages.value = deleted
        _splitSelectedPages.value = selected
    }

    fun deleteSelectedSplitPages() {
        val toDelete = _splitSelectedPages.value
        if (toDelete.isEmpty()) return
        _splitDeletedPages.value = _splitDeletedPages.value + toDelete
        _splitSelectedPages.value = _splitSelectedPages.value - toDelete
    }

    fun restoreAllDeletedSplitPages() {
        val restored = _splitDeletedPages.value
        _splitDeletedPages.value = emptySet()
        _splitSelectedPages.value = _splitSelectedPages.value + restored
    }

    fun selectPageRange(rangeStr: String) {
        val total = _splitTotalPages.value
        if (total <= 0 || rangeStr.isBlank()) return

        val selected = mutableSetOf<Int>()
        val parts = rangeStr.split(",")
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.contains("-")) {
                val rangeParts = trimmed.split("-")
                if (rangeParts.size == 2) {
                    val start = rangeParts[0].trim().toIntOrNull()
                    val end = rangeParts[1].trim().toIntOrNull()
                    if (start != null && end != null && start <= end) {
                        for (p in start..end) {
                            val idx = p - 1
                            if (idx in 0 until total && !_splitDeletedPages.value.contains(idx)) {
                                selected.add(idx)
                            }
                        }
                    }
                }
            } else {
                val p = trimmed.toIntOrNull()
                if (p != null) {
                    val idx = p - 1
                    if (idx in 0 until total && !_splitDeletedPages.value.contains(idx)) {
                        selected.add(idx)
                    }
                }
            }
        }
        _splitSelectedPages.value = selected
    }

    fun executeSplit() {
        val uri = _splitSourceUri.value ?: run {
            _userMessage.value = str(R.string.vm_select_pdf_first)
            return
        }
        val file = _splitSourceFile.value ?: return
        val selected = _splitSelectedPages.value
            .filterNot { _splitDeletedPages.value.contains(it) }
            .sorted()

        if (selected.isEmpty()) {
            _userMessage.value = str(R.string.vm_select_at_least_one_page)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_splitting_pages, selected.size)
            try {
                val rotations = _splitPageRotations.value
                if (_splitMode.value == SplitMode.COMBINE_SELECTED) {
                    val outputName = "Split_${file.nameWithoutExtension}_Pages_${selected.size}.pdf"
                    val outputFile = repository.splitPdf(
                        context = getApplication(),
                        sourceUri = uri,
                        selectedIndices = selected,
                        outputName = outputName,
                        originalSizeBytes = file.length(),
                        pageRotations = rotations
                    )
                    publishCompletedPdfOutput(
                        outputFile = outputFile,
                        operationName = "split",
                        summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                    )
                } else {
                    val baseOutputName = "Split_${file.nameWithoutExtension}"
                    val outputFiles = repository.splitPdfToSeparate(
                        context = getApplication(),
                        sourceUri = uri,
                        selectedIndices = selected,
                        baseOutputName = baseOutputName,
                        originalSizeBytes = file.length(),
                        pageRotations = rotations
                    )
                    outputFiles.forEach { PdfEngine.savePdfToDownloads(getApplication(), it) }
                    val firstOut = outputFiles.firstOrNull()
                    val summary = str(R.string.vm_split_separate_summary, outputFiles.size)
                    if (firstOut != null) {
                        _lastCompletedOutputFile.value = firstOut
                        _lastCompletedOperationSummary.value = summary
                    } else {
                        _userMessage.value = summary
                    }
                    onPdfOperationCompleted("split", deferPrompt = firstOut != null)
                }
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- BATCH COMPRESSION STATE ---
    data class BatchCompressItem(
        val uri: Uri,
        val file: File,
        val originalSize: Long,
        val pageCount: Int
    )

    private val _batchCompressList = MutableStateFlow<List<BatchCompressItem>>(emptyList())
    val batchCompressList: StateFlow<List<BatchCompressItem>> = _batchCompressList.asStateFlow()

    fun addBatchCompressUris(uris: List<Uri>) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_analyzing_pdf)
            try {
                val current = _batchCompressList.value.toMutableList()
                for (uri in uris) {
                    val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                    val pageCount = readPageCountSafely(file)

                    if (current.none { it.file.absolutePath == file.absolutePath }) {
                        current.add(
                            BatchCompressItem(
                                uri = Uri.fromFile(file),
                                file = file,
                                originalSize = file.length(),
                                pageCount = pageCount
                            )
                        )
                    }
                }
                _batchCompressList.value = current
            } catch (e: Exception) {
                FirebaseConfigManager.recordException(e)
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun removeBatchCompressItem(index: Int) {
        val current = _batchCompressList.value.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            _batchCompressList.value = current
        }
    }

    fun clearBatchCompressList() {
        _batchCompressList.value = emptyList()
    }

    fun executeBatchCompress() {
        val items = _batchCompressList.value
        if (items.isEmpty()) {
            _userMessage.value = str(R.string.vm_select_pdf_first)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            var totalOriginalBytes = 0L
            var totalCompressedBytes = 0L
            var successCount = 0

            try {
                val preset = _compressSelectedPreset.value
                var lastOutputFile: File? = null
                for ((index, item) in items.withIndex()) {
                    _processingMessage.value = str(R.string.vm_compressing_file, index + 1, items.size, item.file.name)
                    try {
                        val outputName = "BatchCompressed_${index + 1}_${item.file.nameWithoutExtension}.pdf"
                        val outputFile = repository.compressPdf(
                            context = getApplication(),
                            sourceUri = item.uri,
                            preset = preset,
                            outputName = outputName,
                            originalSizeBytes = item.originalSize
                        )
                        PdfEngine.savePdfToDownloads(getApplication(), outputFile)
                        lastOutputFile = outputFile
                        totalOriginalBytes += item.originalSize
                        totalCompressedBytes += outputFile.length()
                        successCount++
                    } catch (e: Exception) {
                        FirebaseConfigManager.recordException(e)
                        e.printStackTrace()
                    }
                }

                if (successCount > 0) {
                    val totalSaved = (totalOriginalBytes - totalCompressedBytes).coerceAtLeast(0)
                    val savedFormatted = PdfEngine.formatFileSize(totalSaved)
                    val summary = str(R.string.vm_batch_compress_summary, successCount, items.size, savedFormatted)
                    _lastCompletedOutputFile.value = lastOutputFile
                    _lastCompletedOperationSummary.value = summary
                    if (lastOutputFile == null) {
                        _userMessage.value = summary
                    }
                    onPdfOperationCompleted("batch_compress", deferPrompt = lastOutputFile != null)
                } else {
                    _userMessage.value = str(R.string.vm_batch_compress_none)
                }
            } catch (e: Exception) {
                FirebaseConfigManager.recordException(e)
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- COMPRESS & EXTRACT TAB STATE ---
    private val _compressSourceUri = MutableStateFlow<Uri?>(null)
    val compressSourceUri: StateFlow<Uri?> = _compressSourceUri.asStateFlow()

    private val _compressSourceFile = MutableStateFlow<File?>(null)
    val compressSourceFile: StateFlow<File?> = _compressSourceFile.asStateFlow()

    private val _compressPageCount = MutableStateFlow(0)
    val compressPageCount: StateFlow<Int> = _compressPageCount.asStateFlow()

    private val _compressSelectedPreset = MutableStateFlow(PdfEngine.COMPRESSION_PRESETS[1]) // Balanced
    val compressSelectedPreset: StateFlow<CompressionPreset> = _compressSelectedPreset.asStateFlow()

    private val _extractedImages = MutableStateFlow<List<File>>(emptyList())
    val extractedImages: StateFlow<List<File>> = _extractedImages.asStateFlow()

    fun selectCompressPreset(preset: CompressionPreset) {
        _compressSelectedPreset.value = preset
    }

    fun loadPdfForCompress(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_analyzing_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                _compressSourceUri.value = Uri.fromFile(file)
                _compressSourceFile.value = file

                val pageCount = readPageCountSafely(file)
                _compressPageCount.value = pageCount
                recordRecentFileAccess(file, pageCount)

                _extractedImages.value = emptyList()
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeCompress() {
        val uri = _compressSourceUri.value ?: run {
            _userMessage.value = str(R.string.vm_select_pdf_first)
            return
        }
        val file = _compressSourceFile.value ?: return

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_optimizing_pdf)
            try {
                val preset = _compressSelectedPreset.value
                val outputName = "Compressed_${file.nameWithoutExtension}_${preset.title.replace(" ", "_")}.pdf"
                val outputFile = repository.compressPdf(
                    context = getApplication(),
                    sourceUri = uri,
                    preset = preset,
                    outputName = outputName,
                    originalSizeBytes = file.length()
                )

                val savedBytes = (file.length() - outputFile.length()).coerceAtLeast(0L)
                val percentSaved = if (file.length() > 0) ((savedBytes.toDouble() / file.length()) * 100).toInt() else 0
                val summaryMsg = if (percentSaved > 0) {
                    str(R.string.vm_compress_saved_summary, PdfEngine.formatFileSize(file.length()), PdfEngine.formatFileSize(outputFile.length()), percentSaved)
                } else {
                    str(R.string.vm_compress_already_compact, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                }

                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "compress",
                    summary = summaryMsg
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeExtractImages(format: String = "PNG") {
        val uri = _compressSourceUri.value ?: run {
            _userMessage.value = str(R.string.vm_select_pdf_first)
            return
        }
        val file = _compressSourceFile.value ?: return
        val count = _compressPageCount.value

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_extracting_images, format)
            try {
                val indices = (0 until count).toList()
                val images = repository.extractImages(
                    context = getApplication(),
                    sourceUri = uri,
                    selectedIndices = indices,
                    format = format,
                    originalSizeBytes = file.length()
                )
                _extractedImages.value = images
                _userMessage.value = str(R.string.vm_extracted_images_summary, images.size, format)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- LIBRARY & HISTORY ACTIONS ---
    fun toggleFavorite(id: Long, currentFav: Boolean) {
        val nextFav = !currentFav
        val path = historyState.value.firstOrNull { it.id == id }?.outputFilePath
        viewModelScope.launch {
            repository.toggleFavorite(id, nextFav)
            if (!path.isNullOrBlank()) {
                repository.setFavoriteByPath(path, nextFav)
                favoritesStore.setFavoriteFile(path, nextFav)
            }
        }
    }

    fun deleteProject(id: Long) {
        val path = historyState.value.firstOrNull { it.id == id }?.outputFilePath
        viewModelScope.launch {
            repository.deleteProject(id)
            if (!path.isNullOrBlank()) {
                val stillReferenced = historyState.value.any { it.id != id && it.outputFilePath == path }
                if (!stillReferenced) {
                    favoritesStore.removeFavoriteFile(path)
                    libraryOrganizationStore.onFileDeleted(path)
                    readerProgressStore.onFileDeleted(path)
                }
            }
            _userMessage.value = str(R.string.vm_project_deleted)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            favoritesStore.clearFavoriteFiles()
            libraryOrganizationStore.clearAllFileAssignments()
            _userMessage.value = str(R.string.vm_history_cleared)
        }
    }

    // Document Viewer Dialog
    private val _activeViewerFile = MutableStateFlow<File?>(null)
    val activeViewerFile: StateFlow<File?> = _activeViewerFile.asStateFlow()

    // Document Info Screen State
    private val _docInfoSourceUri = MutableStateFlow<Uri?>(null)
    val docInfoSourceUri: StateFlow<Uri?> = _docInfoSourceUri.asStateFlow()

    private val _docInfoSourceFile = MutableStateFlow<File?>(null)
    val docInfoSourceFile: StateFlow<File?> = _docInfoSourceFile.asStateFlow()

    private val _docInfoMetadata = MutableStateFlow<PdfMetadata?>(null)
    val docInfoMetadata: StateFlow<PdfMetadata?> = _docInfoMetadata.asStateFlow()

    private val _docInfoThumbnail = MutableStateFlow<Bitmap?>(null)
    val docInfoThumbnail: StateFlow<Bitmap?> = _docInfoThumbnail.asStateFlow()

    private val _isLoadingDocInfo = MutableStateFlow(false)
    val isLoadingDocInfo: StateFlow<Boolean> = _isLoadingDocInfo.asStateFlow()

    fun loadPdfForDocInfo(uri: Uri) {
        viewModelScope.launch {
            _isLoadingDocInfo.value = true
            _docInfoSourceUri.value = uri
            try {
                val file = withContext(Dispatchers.IO) {
                    PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                }
                _docInfoSourceUri.value = Uri.fromFile(file)
                _docInfoSourceFile.value = file
                loadDocInfoForFile(file)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
                _isLoadingDocInfo.value = false
            }
        }
    }

    fun loadPdfForDocInfo(file: File) {
        _docInfoSourceUri.value = Uri.fromFile(file)
        _docInfoSourceFile.value = file
        loadDocInfoForFile(file)
    }

    private fun loadDocInfoForFile(file: File) {
        viewModelScope.launch {
            _isLoadingDocInfo.value = true
            _docInfoMetadata.value = null
            _docInfoThumbnail.value = null
            try {
                val meta = withContext(Dispatchers.IO) {
                    PdfEngine.extractMetadata(file)
                }
                _docInfoMetadata.value = meta
                recordRecentFileAccess(file, meta.pageCount)

                val bmp = withContext(Dispatchers.IO) {
                    PdfEngine.generateFirstPageThumbnail(file, widthPx = 280)
                }
                _docInfoThumbnail.value = bmp
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isLoadingDocInfo.value = false
            }
        }
    }

    fun openDocumentInfoScreen(file: File) {
        setActiveTool(PdfOperationType.DOCUMENT_INFO)
        loadPdfForDocInfo(file)
    }

    fun openDocumentInfoScreen(filePath: String) {
        val file = File(filePath)
        if (file.exists()) {
            openDocumentInfoScreen(file)
        } else {
            _userMessage.value = str(R.string.vm_file_not_found)
        }
    }

    // Document Metadata Dialog
    private val _selectedMetadata = MutableStateFlow<PdfMetadata?>(null)
    val selectedMetadata: StateFlow<PdfMetadata?> = _selectedMetadata.asStateFlow()

    private val _isLoadingMetadata = MutableStateFlow(false)
    val isLoadingMetadata: StateFlow<Boolean> = _isLoadingMetadata.asStateFlow()

    private var metadataJob: Job? = null

    fun inspectFileMetadata(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            _userMessage.value = str(R.string.vm_file_not_found)
            return
        }
        metadataJob?.cancel()
        metadataJob = viewModelScope.launch {
            _isLoadingMetadata.value = true
            _selectedMetadata.value = null
            try {
                val meta = PdfEngine.extractMetadata(file)
                _selectedMetadata.value = meta
                recordRecentFileAccess(file, meta.pageCount)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isLoadingMetadata.value = false
            }
        }
    }

    fun clearSelectedMetadata() {
        metadataJob?.cancel()
        _isLoadingMetadata.value = false
        _selectedMetadata.value = null
    }

    fun openInViewer(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            _userMessage.value = str(R.string.vm_file_not_found)
            return
        }
        if (file.extension.equals("pdf", ignoreCase = true)) {
            _activeViewerFile.value = file
            recordRecentFileAccess(file)
        } else {
            // Non-PDF exported files (e.g. .txt from PDF-to-Text or .png/.jpg from PDF-to-Images)
            // cannot be rendered by PdfRenderer — launch system viewer safely via FileProvider.
            val ctx = getApplication<Application>()
            try {
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.provider",
                    file
                )
                val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, inferMimeType(file))
                    clipData = android.content.ClipData.newUri(ctx.contentResolver, file.name, uri)
                    addFlags(
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    )
                }
                ctx.startActivity(viewIntent)
            } catch (_: Exception) {
                shareFile(ctx, file)
            }
        }
    }

    fun openUriInViewer(uri: Uri) {
        viewModelScope.launch {
            updateProcessing(true, str(R.string.vm_reading_pdf))
            try {
                val localFile = withContext(Dispatchers.IO) {
                    PdfEngine.getLocalFileFromUri(getApplication(), uri)
                }
                if (localFile.exists()) {
                    openInViewer(localFile.absolutePath)
                }
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                updateProcessing(false)
            }
        }
    }

    fun sendViewerFileToTool(file: File, tool: PdfOperationType) {
        if (!file.exists()) return
        closeViewer()
        val uri = Uri.fromFile(file)
        setActiveTool(tool)
        when (tool) {
            PdfOperationType.DOCUMENT_INFO -> loadPdfForDocInfo(file)
            PdfOperationType.METADATA -> loadPdfForMetadata(uri)
            PdfOperationType.SIGN -> loadPdfForSign(uri)
            PdfOperationType.FILL_FORM -> loadPdfForFillForm(uri)
            PdfOperationType.REDACT -> loadPdfForRedact(uri)
            PdfOperationType.CROP -> loadPdfForCrop(uri)
            PdfOperationType.ORGANIZE_PAGES -> pageOrganizerController.loadPdf(uri)
            PdfOperationType.MARKUP -> markupController.loadPdf(uri)
            PdfOperationType.COMPRESS -> loadPdfForCompress(uri)
            PdfOperationType.ROTATE -> loadPdfForRotate(uri)
            PdfOperationType.PDF_TO_TEXT -> loadPdfForTextExtraction(uri)
            PdfOperationType.PDF_TO_IMAGES -> loadPdfForImageExport(uri)
            PdfOperationType.PAGE_NUMBER -> loadPdfForPageNumber(uri)
            PdfOperationType.MERGE -> {
                clearMergeGrid()
                addPdfsToMerge(listOf(uri))
            }
            PdfOperationType.SPLIT -> loadPdfForSplit(uri)
            PdfOperationType.WATERMARK -> loadPdfForWatermark(uri)
            PdfOperationType.ENCRYPT -> loadPdfForEncrypt(uri)
            PdfOperationType.UNLOCK -> loadPdfForUnlock(uri)
            else -> {}
        }
    }

    fun closeViewer() {
        _activeViewerFile.value = null
    }

    // --- ENCRYPT & UNLOCK STATE (DELEGATED TO SecurityToolsController) ---
    val encryptSourceUri: StateFlow<Uri?> get() = securityToolsController.encryptSourceUri
    val encryptSourceFile: StateFlow<File?> get() = securityToolsController.encryptSourceFile
    val encryptPageCount: StateFlow<Int> get() = securityToolsController.encryptPageCount
    val encryptUserPassword: StateFlow<String> get() = securityToolsController.encryptUserPassword
    val encryptOwnerPassword: StateFlow<String> get() = securityToolsController.encryptOwnerPassword
    val encryptOutputName: StateFlow<String> get() = securityToolsController.encryptOutputName

    fun setEncryptUserPassword(pw: String) = securityToolsController.setEncryptUserPassword(pw)
    fun setEncryptOwnerPassword(pw: String) = securityToolsController.setEncryptOwnerPassword(pw)
    fun setEncryptOutputName(name: String) = securityToolsController.setEncryptOutputName(name)
    fun loadPdfForEncrypt(uri: Uri) = securityToolsController.loadPdfForEncrypt(uri)
    fun executeEncrypt() = securityToolsController.executeEncrypt()

    val unlockSourceUri: StateFlow<Uri?> get() = securityToolsController.unlockSourceUri
    val unlockSourceFile: StateFlow<File?> get() = securityToolsController.unlockSourceFile
    val unlockPageCount: StateFlow<Int> get() = securityToolsController.unlockPageCount
    val unlockLockStatus: StateFlow<PdfEngine.PdfLockStatus> get() = securityToolsController.unlockLockStatus
    val unlockPassword: StateFlow<String> get() = securityToolsController.unlockPassword
    val unlockPasswordError: StateFlow<Boolean> get() = securityToolsController.unlockPasswordError
    val unlockOutputName: StateFlow<String> get() = securityToolsController.unlockOutputName

    fun setUnlockPassword(pw: String) = securityToolsController.setUnlockPassword(pw)
    fun setUnlockOutputName(name: String) = securityToolsController.setUnlockOutputName(name)
    fun loadPdfForUnlock(uri: Uri) = securityToolsController.loadPdfForUnlock(uri)
    fun executeUnlock() = securityToolsController.executeUnlock()

    // --- WATERMARK TAB STATE ---
    private val _watermarkSourceUri = MutableStateFlow<Uri?>(null)
    val watermarkSourceUri: StateFlow<Uri?> = _watermarkSourceUri.asStateFlow()

    private val _watermarkSourceFile = MutableStateFlow<File?>(null)
    val watermarkSourceFile: StateFlow<File?> = _watermarkSourceFile.asStateFlow()

    private val _watermarkPageCount = MutableStateFlow(0)
    val watermarkPageCount: StateFlow<Int> = _watermarkPageCount.asStateFlow()

    private val _watermarkType = MutableStateFlow(com.example.data.pdf.WatermarkType.TEXT)
    val watermarkType: StateFlow<com.example.data.pdf.WatermarkType> = _watermarkType.asStateFlow()

    private val _watermarkText = MutableStateFlow("CONFIDENTIAL")
    val watermarkText: StateFlow<String> = _watermarkText.asStateFlow()

    private val _watermarkTextSize = MutableStateFlow(36f)
    val watermarkTextSize: StateFlow<Float> = _watermarkTextSize.asStateFlow()

    private val _watermarkTextColorRgb = MutableStateFlow(intArrayOf(180, 180, 180))
    val watermarkTextColorRgb: StateFlow<IntArray> = _watermarkTextColorRgb.asStateFlow()

    private val _watermarkImageUri = MutableStateFlow<Uri?>(null)
    val watermarkImageUri: StateFlow<Uri?> = _watermarkImageUri.asStateFlow()

    private val _watermarkImageScale = MutableStateFlow(0.4f)
    val watermarkImageScale: StateFlow<Float> = _watermarkImageScale.asStateFlow()

    private val _watermarkOpacity = MutableStateFlow(0.3f)
    val watermarkOpacity: StateFlow<Float> = _watermarkOpacity.asStateFlow()

    private val _watermarkRotation = MutableStateFlow(45f)
    val watermarkRotation: StateFlow<Float> = _watermarkRotation.asStateFlow()

    private val _watermarkPosition = MutableStateFlow(com.example.data.pdf.WatermarkPosition.CENTER)
    val watermarkPosition: StateFlow<com.example.data.pdf.WatermarkPosition> = _watermarkPosition.asStateFlow()

    private val _watermarkPageRange = MutableStateFlow(com.example.data.pdf.WatermarkPageRange.ALL_PAGES)
    val watermarkPageRange: StateFlow<com.example.data.pdf.WatermarkPageRange> = _watermarkPageRange.asStateFlow()

    private val _watermarkOutputName = MutableStateFlow("PDFCraft_Watermarked.pdf")
    val watermarkOutputName: StateFlow<String> = _watermarkOutputName.asStateFlow()

    private val _watermarkPreviewBitmap = MutableStateFlow<android.graphics.Bitmap?>(null)
    val watermarkPreviewBitmap: StateFlow<android.graphics.Bitmap?> = _watermarkPreviewBitmap.asStateFlow()

    private var watermarkPreviewJob: Job? = null

    fun setWatermarkType(type: com.example.data.pdf.WatermarkType) {
        _watermarkType.value = type
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkText(text: String) {
        _watermarkText.value = text
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkTextSize(size: Float) {
        _watermarkTextSize.value = size
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkTextColorRgb(rgb: IntArray) {
        _watermarkTextColorRgb.value = rgb
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkImageUri(uri: Uri?) {
        _watermarkImageUri.value = uri
        if (uri != null && _watermarkType.value != com.example.data.pdf.WatermarkType.IMAGE) {
            _watermarkType.value = com.example.data.pdf.WatermarkType.IMAGE
        }
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkImageScale(scale: Float) {
        _watermarkImageScale.value = scale
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkOpacity(opacity: Float) {
        _watermarkOpacity.value = opacity
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkRotation(angle: Float) {
        _watermarkRotation.value = angle
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkPosition(position: com.example.data.pdf.WatermarkPosition) {
        _watermarkPosition.value = position
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkPageRange(range: com.example.data.pdf.WatermarkPageRange) {
        _watermarkPageRange.value = range
        triggerWatermarkPreviewUpdate()
    }

    fun setWatermarkOutputName(name: String) {
        _watermarkOutputName.value = name
    }

    fun getCurrentWatermarkOptions(): com.example.data.pdf.WatermarkOptions {
        return com.example.data.pdf.WatermarkOptions(
            type = _watermarkType.value,
            text = _watermarkText.value,
            textSize = _watermarkTextSize.value,
            textColorRgb = _watermarkTextColorRgb.value,
            imageUri = _watermarkImageUri.value,
            imageScale = _watermarkImageScale.value,
            opacity = _watermarkOpacity.value,
            rotationAngle = _watermarkRotation.value,
            position = _watermarkPosition.value,
            pageRange = _watermarkPageRange.value
        )
    }

    fun triggerWatermarkPreviewUpdate() {
        val uri = _watermarkSourceUri.value ?: return
        watermarkPreviewJob?.cancel()
        watermarkPreviewJob = viewModelScope.launch {
            kotlinx.coroutines.delay(120)
            val options = getCurrentWatermarkOptions()
            val bmp = PdfEngine.generateWatermarkedPreview(getApplication(), uri, options)
            _watermarkPreviewBitmap.value = bmp
        }
    }

    fun loadPdfForWatermark(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                _watermarkSourceUri.value = Uri.fromFile(file)
                _watermarkSourceFile.value = file

                val pageCount = readPageCountSafely(file)
                _watermarkPageCount.value = pageCount
                recordRecentFileAccess(file, pageCount)

                _watermarkOutputName.value = "Watermarked_${file.name}"
                triggerWatermarkPreviewUpdate()
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeWatermark() {
        val uri = _watermarkSourceUri.value ?: return
        val file = _watermarkSourceFile.value ?: return
        val options = getCurrentWatermarkOptions()

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_applying_watermark)
            try {
                val outputFile = repository.watermarkPdf(
                    context = getApplication(),
                    sourceUri = uri,
                    options = options,
                    outputName = _watermarkOutputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "watermark",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- SIGN TAB STATE ---
    private val _signSourceUri = MutableStateFlow<Uri?>(null)
    val signSourceUri: StateFlow<Uri?> = _signSourceUri.asStateFlow()

    private val _signSourceFile = MutableStateFlow<File?>(null)
    val signSourceFile: StateFlow<File?> = _signSourceFile.asStateFlow()

    private val _signPageCount = MutableStateFlow(0)
    val signPageCount: StateFlow<Int> = _signPageCount.asStateFlow()

    private val _signerName = MutableStateFlow("")
    val signerName: StateFlow<String> = _signerName.asStateFlow()

    private val _signReason = MutableStateFlow("")
    val signReason: StateFlow<String> = _signReason.asStateFlow()

    private val _signOutputName = MutableStateFlow("PDFCraft_Signed.pdf")
    val signOutputName: StateFlow<String> = _signOutputName.asStateFlow()

    private val _signPageIndex = MutableStateFlow(0)
    val signPageIndex: StateFlow<Int> = _signPageIndex.asStateFlow()

    private val _signNormalizedX = MutableStateFlow(0.72f)
    val signNormalizedX: StateFlow<Float> = _signNormalizedX.asStateFlow()

    private val _signNormalizedY = MutableStateFlow(0.84f)
    val signNormalizedY: StateFlow<Float> = _signNormalizedY.asStateFlow()

    private val _signWidthFraction = MutableStateFlow(0.34f)
    val signWidthFraction: StateFlow<Float> = _signWidthFraction.asStateFlow()

    private val _signSignatureBitmap = MutableStateFlow<Bitmap?>(null)
    val signSignatureBitmap: StateFlow<Bitmap?> = _signSignatureBitmap.asStateFlow()

    private val _signIncludeStamp = MutableStateFlow(true)
    val signIncludeStamp: StateFlow<Boolean> = _signIncludeStamp.asStateFlow()

    private val _signIncludeDate = MutableStateFlow(true)
    val signIncludeDate: StateFlow<Boolean> = _signIncludeDate.asStateFlow()

    private val _savedSignatureFiles = MutableStateFlow<List<File>>(emptyList())
    val savedSignatureFiles: StateFlow<List<File>> = _savedSignatureFiles.asStateFlow()

    private fun refreshSavedSignaturesAsync() {
        val savedSignatureFiles = _savedSignatureFiles
        val store = signatureStore
        viewModelScope.launch(Dispatchers.IO) {
            try {
                savedSignatureFiles.value = store.listSavedSignatures()
            } catch (t: Throwable) {
                android.util.Log.e("PDFCraft_Logcat", "refreshSavedSignaturesAsync failed", t)
            }
        }
    }

    fun setSignerName(name: String) {
        _signerName.value = name
    }

    fun setSignReason(reason: String) {
        _signReason.value = reason
    }

    fun setSignOutputName(name: String) {
        _signOutputName.value = name
    }

    fun setSignTargetPage(pageIndex: Int) {
        val maxIdx = (_signPageCount.value - 1).coerceAtLeast(0)
        _signPageIndex.value = pageIndex.coerceIn(0, maxIdx)
    }

    fun setSignPlacement(normalizedX: Float, normalizedY: Float) {
        _signNormalizedX.value = normalizedX.coerceIn(0.10f, 0.90f)
        _signNormalizedY.value = normalizedY.coerceIn(0.08f, 0.92f)
    }

    fun setSignWidthFraction(fraction: Float) {
        _signWidthFraction.value = fraction.coerceIn(0.18f, 0.60f)
    }

    fun setSignSignatureBitmap(bitmap: Bitmap?) {
        _signSignatureBitmap.value = bitmap
    }

    fun setSignIncludeStamp(include: Boolean) {
        _signIncludeStamp.value = include
    }

    fun setSignIncludeDate(include: Boolean) {
        _signIncludeDate.value = include
    }

    fun saveDrawnSignatureToLibrary(bitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.IO) {
            signatureStore.saveSignature(bitmap)
            _savedSignatureFiles.value = signatureStore.listSavedSignatures()
        }
    }

    fun selectSavedSignature(file: File) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { signatureStore.loadSignatureBitmap(file) }
            if (loaded != null) {
                _signSignatureBitmap.value = loaded
            }
        }
    }

    fun deleteSavedSignature(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            signatureStore.deleteSignature(file)
            _savedSignatureFiles.value = signatureStore.listSavedSignatures()
        }
    }

    fun loadPdfForSign(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                _signSourceUri.value = Uri.fromFile(file)
                _signSourceFile.value = file

                val pageCount = readPageCountSafely(file)
                _signPageCount.value = pageCount
                _signPageIndex.value = (pageCount - 1).coerceAtLeast(0)
                recordRecentFileAccess(file, pageCount)

                _signOutputName.value = "Signed_${file.name}"
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeSign() {
        val uri = _signSourceUri.value ?: return
        val file = _signSourceFile.value ?: return
        val name = _signerName.value
        val reason = _signReason.value
        val drawnBitmap = _signSignatureBitmap.value

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_applying_signature, _signPageIndex.value + 1)
            try {
                val options = com.example.data.pdf.SignOptions(
                    signerName = name,
                    reason = reason,
                    pageIndex = _signPageIndex.value,
                    normalizedCenterX = _signNormalizedX.value,
                    normalizedCenterY = _signNormalizedY.value,
                    widthFraction = _signWidthFraction.value,
                    signatureBitmap = drawnBitmap,
                    includeSignerStamp = _signIncludeStamp.value,
                    includeDate = _signIncludeDate.value
                )
                val outputFile = repository.signPdf(
                    context = getApplication(),
                    sourceUri = uri,
                    options = options,
                    outputName = _signOutputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "sign",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
                FirebaseConfigManager.logAnalyticsEvent("pdf_sign_success", emptyMap())
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- PDF FORM FILLING & TEXT ANNOTATIONS STATE ---
    private val _fillFormSourceUri = MutableStateFlow<Uri?>(null)
    val fillFormSourceUri: StateFlow<Uri?> = _fillFormSourceUri.asStateFlow()

    private val _fillFormSourceFile = MutableStateFlow<File?>(null)
    val fillFormSourceFile: StateFlow<File?> = _fillFormSourceFile.asStateFlow()

    private val _fillFormPageCount = MutableStateFlow(0)
    val fillFormPageCount: StateFlow<Int> = _fillFormPageCount.asStateFlow()

    private val _fillFormAnnotations = MutableStateFlow<List<com.example.data.pdf.PdfFormAnnotation>>(emptyList())
    val fillFormAnnotations: StateFlow<List<com.example.data.pdf.PdfFormAnnotation>> = _fillFormAnnotations.asStateFlow()

    private val _fillFormOutputName = MutableStateFlow("PDFCraft_Filled.pdf")
    val fillFormOutputName: StateFlow<String> = _fillFormOutputName.asStateFlow()

    fun setFillFormOutputName(name: String) {
        _fillFormOutputName.value = name
    }

    fun addFormAnnotation(annotation: com.example.data.pdf.PdfFormAnnotation) {
        _fillFormAnnotations.value = _fillFormAnnotations.value + annotation
    }

    fun updateFormAnnotation(updated: com.example.data.pdf.PdfFormAnnotation) {
        _fillFormAnnotations.update { list ->
            list.map { if (it.id == updated.id) updated else it }
        }
    }

    fun translateFormAnnotation(id: String, deltaNormX: Float, deltaNormY: Float) {
        if (!deltaNormX.isFinite() || !deltaNormY.isFinite()) return
        _fillFormAnnotations.update { list ->
            list.map { ann ->
                if (ann.id != id) {
                    ann
                } else {
                    ann.copy(
                        normalizedX = (ann.normalizedX + deltaNormX).coerceIn(0.04f, 0.96f),
                        normalizedY = (ann.normalizedY + deltaNormY).coerceIn(0.04f, 0.96f)
                    )
                }
            }
        }
    }

    fun removeFormAnnotation(id: String) {
        _fillFormAnnotations.value = _fillFormAnnotations.value.filterNot { it.id == id }
    }

    fun clearFormAnnotations() {
        _fillFormAnnotations.value = emptyList()
    }

    fun loadPdfForFillForm(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                _fillFormSourceUri.value = Uri.fromFile(file)
                _fillFormSourceFile.value = file

                val pageCount = readPageCountSafely(file)
                _fillFormPageCount.value = pageCount
                _fillFormAnnotations.value = emptyList()
                recordRecentFileAccess(file, pageCount)

                val baseName = file.nameWithoutExtension.ifBlank { "Document" }
                _fillFormOutputName.value = "${baseName}_Filled.pdf"
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeFillForm() {
        val uri = _fillFormSourceUri.value ?: run {
            _userMessage.value = str(R.string.vm_select_pdf_first)
            return
        }
        val file = _fillFormSourceFile.value ?: return
        val annotations = _fillFormAnnotations.value
        if (annotations.isEmpty()) {
            _userMessage.value = str(R.string.vm_add_annotation_first)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_applying_annotations, annotations.size)
            try {
                val outputFile = repository.applyFormAnnotations(
                    context = getApplication(),
                    sourceUri = uri,
                    annotations = annotations,
                    outputName = _fillFormOutputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "fill_form",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
                FirebaseConfigManager.logAnalyticsEvent("pdf_fill_form_success", mapOf("annotations" to annotations.size))
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- PRIVACY REDACT & VISUAL CROP STATE (DELEGATED TO RedactCropController) ---
    val redactSourceUri: StateFlow<Uri?> get() = redactCropController.redactSourceUri
    val redactSourceFile: StateFlow<File?> get() = redactCropController.redactSourceFile
    val redactPageCount: StateFlow<Int> get() = redactCropController.redactPageCount
    val redactBoxes: StateFlow<List<com.example.data.pdf.PdfRedactionBox>> get() = redactCropController.redactBoxes
    val redactOutputName: StateFlow<String> get() = redactCropController.redactOutputName

    fun setRedactOutputName(name: String) = redactCropController.setRedactOutputName(name)
    fun addRedactionBox(box: com.example.data.pdf.PdfRedactionBox) = redactCropController.addRedactionBox(box)
    fun updateRedactionBox(updated: com.example.data.pdf.PdfRedactionBox) = redactCropController.updateRedactionBox(updated)
    fun translateRedactionBox(id: String, deltaNormX: Float, deltaNormY: Float) =
        redactCropController.translateRedactionBox(id, deltaNormX, deltaNormY)
    fun removeRedactionBox(id: String) = redactCropController.removeRedactionBox(id)
    fun clearRedactionBoxes() = redactCropController.clearRedactionBoxes()
    fun loadPdfForRedact(uri: Uri) = redactCropController.loadPdfForRedact(uri)
    fun executeRedact() = redactCropController.executeRedact()

    val cropSourceUri: StateFlow<Uri?> get() = redactCropController.cropSourceUri
    val cropSourceFile: StateFlow<File?> get() = redactCropController.cropSourceFile
    val cropPageCount: StateFlow<Int> get() = redactCropController.cropPageCount
    val cropMargins: StateFlow<com.example.data.pdf.PdfCropMargins> get() = redactCropController.cropMargins
    val cropApplyToAllPages: StateFlow<Boolean> get() = redactCropController.cropApplyToAllPages
    val cropOutputName: StateFlow<String> get() = redactCropController.cropOutputName

    fun updateCropMargins(margins: com.example.data.pdf.PdfCropMargins) = redactCropController.updateCropMargins(margins)
    fun setCropApplyToAllPages(allPages: Boolean) = redactCropController.setCropApplyToAllPages(allPages)
    fun setCropOutputName(name: String) = redactCropController.setCropOutputName(name)
    fun loadPdfForCrop(uri: Uri) = redactCropController.loadPdfForCrop(uri)
    fun executeCrop(currentPageIndex: Int) = redactCropController.executeCrop(currentPageIndex)

    // --- FREEHAND DRAW, HIGHLIGHT & MARKUP STATE (DELEGATED TO MarkupController) ---
    val markupSourceUri: StateFlow<Uri?> get() = markupController.sourceUri
    val markupSourceFile: StateFlow<File?> get() = markupController.sourceFile
    val markupPageCount: StateFlow<Int> get() = markupController.pageCount
    val markupStrokes: StateFlow<List<com.example.data.pdf.MarkupStroke>> get() = markupController.strokes
    val markupActiveTool: StateFlow<com.example.data.pdf.MarkupTool> get() = markupController.activeTool
    val markupOutputName: StateFlow<String> get() = markupController.outputName
    val markupCanUndo: StateFlow<Boolean> get() = markupController.canUndo
    val markupCanRedo: StateFlow<Boolean> get() = markupController.canRedo

    fun setMarkupActiveTool(tool: com.example.data.pdf.MarkupTool) = markupController.setActiveMarkupTool(tool)
    fun setMarkupOutputName(name: String) = markupController.setOutputName(name)
    fun addMarkupStroke(stroke: com.example.data.pdf.MarkupStroke) = markupController.addStroke(stroke)
    fun undoMarkup() = markupController.undo()
    fun redoMarkup() = markupController.redo()
    fun clearMarkupPage(pageIndex: Int) = markupController.clearPage(pageIndex)
    fun loadPdfForMarkup(uri: Uri) = markupController.loadPdf(uri)
    fun executeMarkup() = markupController.executeMarkup()

    // --- METADATA EDITING STATE & FUNCTIONS ---
    private val _metadataSourceUri = MutableStateFlow<Uri?>(null)
    val metadataSourceUri: StateFlow<Uri?> = _metadataSourceUri.asStateFlow()

    private val _metadataSourceFile = MutableStateFlow<File?>(null)
    val metadataSourceFile: StateFlow<File?> = _metadataSourceFile.asStateFlow()

    private val _metadataTitle = MutableStateFlow("")
    val metadataTitle: StateFlow<String> = _metadataTitle.asStateFlow()

    private val _metadataAuthor = MutableStateFlow("")
    val metadataAuthor: StateFlow<String> = _metadataAuthor.asStateFlow()

    private val _metadataSubject = MutableStateFlow("")
    val metadataSubject: StateFlow<String> = _metadataSubject.asStateFlow()

    private val _metadataKeywords = MutableStateFlow("")
    val metadataKeywords: StateFlow<String> = _metadataKeywords.asStateFlow()

    private val _metadataCreator = MutableStateFlow("")
    val metadataCreator: StateFlow<String> = _metadataCreator.asStateFlow()

    private val _metadataProducer = MutableStateFlow("")
    val metadataProducer: StateFlow<String> = _metadataProducer.asStateFlow()

    private val _metadataCreationDate = MutableStateFlow("")
    val metadataCreationDate: StateFlow<String> = _metadataCreationDate.asStateFlow()

    private val _metadataModificationDate = MutableStateFlow("")
    val metadataModificationDate: StateFlow<String> = _metadataModificationDate.asStateFlow()

    private val _metadataPageCount = MutableStateFlow(0)
    val metadataPageCount: StateFlow<Int> = _metadataPageCount.asStateFlow()

    private val _metadataFileSizeFormatted = MutableStateFlow("")
    val metadataFileSizeFormatted: StateFlow<String> = _metadataFileSizeFormatted.asStateFlow()

    private val _metadataOutputName = MutableStateFlow("PDFCraft_Updated.pdf")
    val metadataOutputName: StateFlow<String> = _metadataOutputName.asStateFlow()

    fun setMetadataTitle(title: String) { _metadataTitle.value = title }
    fun setMetadataAuthor(author: String) { _metadataAuthor.value = author }
    fun setMetadataSubject(subject: String) { _metadataSubject.value = subject }
    fun setMetadataKeywords(keywords: String) { _metadataKeywords.value = keywords }
    fun setMetadataOutputName(name: String) { _metadataOutputName.value = name }

    fun loadPdfForMetadata(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                val localUri = Uri.fromFile(file)
                _metadataSourceUri.value = localUri
                _metadataSourceFile.value = file

                val meta = PdfEngine.readPdfMetadata(getApplication(), localUri)
                _metadataTitle.value = meta.title ?: ""
                _metadataAuthor.value = meta.author ?: ""
                _metadataSubject.value = meta.subject ?: ""
                _metadataKeywords.value = meta.keywords ?: ""
                _metadataCreator.value = meta.creator ?: ""
                _metadataProducer.value = meta.producer ?: ""
                _metadataCreationDate.value = meta.creationDateFormatted ?: ""
                _metadataModificationDate.value = meta.modDateFormatted ?: ""
                _metadataPageCount.value = meta.pageCount
                _metadataFileSizeFormatted.value = meta.fileSizeFormatted

                recordRecentFileAccess(file, meta.pageCount)

                _metadataOutputName.value = "Updated_${file.name}"
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeMetadataUpdate() {
        val uri = _metadataSourceUri.value ?: return
        val file = _metadataSourceFile.value ?: return

        val metadata = com.example.data.pdf.PdfMetadata(
            fileName = file.name,
            filePath = file.absolutePath,
            fileSizeFormatted = _metadataFileSizeFormatted.value,
            fileSizeBytes = file.length(),
            title = _metadataTitle.value,
            author = _metadataAuthor.value,
            subject = _metadataSubject.value,
            keywords = _metadataKeywords.value,
            creator = _metadataCreator.value,
            producer = _metadataProducer.value,
            pageCount = _metadataPageCount.value,
            creationDateFormatted = _metadataCreationDate.value,
            modDateFormatted = _metadataModificationDate.value,
            isEncrypted = false
        )

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_saving_metadata)
            try {
                val outputFile = repository.updatePdfMetadata(
                    context = getApplication(),
                    sourceUri = uri,
                    metadata = metadata,
                    outputName = _metadataOutputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "metadata_update",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
                FirebaseConfigManager.logAnalyticsEvent("pdf_metadata_update_success", emptyMap())
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- ROTATE SCREEN STATE & FUNCTIONS ---
    private val _rotateSourceUri = MutableStateFlow<Uri?>(null)
    val rotateSourceUri: StateFlow<Uri?> = _rotateSourceUri.asStateFlow()

    private val _rotateSourceFile = MutableStateFlow<File?>(null)
    val rotateSourceFile: StateFlow<File?> = _rotateSourceFile.asStateFlow()

    private val _rotatePageCount = MutableStateFlow(0)
    val rotatePageCount: StateFlow<Int> = _rotatePageCount.asStateFlow()

    private val _rotateSelectedPages = MutableStateFlow<Set<Int>>(emptySet())
    val rotateSelectedPages: StateFlow<Set<Int>> = _rotateSelectedPages.asStateFlow()

    private val _rotatePageRotations = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val rotatePageRotations: StateFlow<Map<Int, Int>> = _rotatePageRotations.asStateFlow()

    private val _rotateDeletedPages = MutableStateFlow<Set<Int>>(emptySet())
    val rotateDeletedPages: StateFlow<Set<Int>> = _rotateDeletedPages.asStateFlow()

    private val _rotateOutputName = MutableStateFlow("PDFCraft_Rotated.pdf")
    val rotateOutputName: StateFlow<String> = _rotateOutputName.asStateFlow()

    fun setRotateOutputName(name: String) { _rotateOutputName.value = name }

    fun loadPdfForRotate(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_analyzing_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                val localUri = Uri.fromFile(file)
                val info = PdfEngine.readPdfMetadata(getApplication(), localUri)
                _rotateSourceUri.value = localUri
                _rotateSourceFile.value = file
                _rotatePageCount.value = info.pageCount
                _rotateSelectedPages.value = (0 until info.pageCount).toSet() // select all by default
                _rotatePageRotations.value = emptyMap()
                _rotateDeletedPages.value = emptySet()
                _rotateOutputName.value = "Rotated_${file.name}"

                recordRecentFileAccess(file, info.pageCount)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun toggleSelectRotatePage(pageIndex: Int) {
        val current = _rotateSelectedPages.value.toMutableSet()
        if (current.contains(pageIndex)) {
            current.remove(pageIndex)
        } else {
            current.add(pageIndex)
        }
        _rotateSelectedPages.value = current
    }

    fun selectAllRotatePages() {
        _rotateSelectedPages.value = (0 until _rotatePageCount.value)
            .filterNot { _rotateDeletedPages.value.contains(it) }
            .toSet()
    }

    fun clearRotatePageSelection() {
        _rotateSelectedPages.value = emptySet()
    }

    fun rotateSelectedPagesBy(degrees: Int) {
        val currentRotations = _rotatePageRotations.value.toMutableMap()
        for (pageIdx in _rotateSelectedPages.value) {
            val oldDeg = currentRotations[pageIdx] ?: 0
            val newDeg = (oldDeg + degrees) % 360
            currentRotations[pageIdx] = if (newDeg < 0) newDeg + 360 else newDeg
        }
        _rotatePageRotations.value = currentRotations
    }

    fun rotateSinglePage(pageIndex: Int, degrees: Int) {
        val currentRotations = _rotatePageRotations.value.toMutableMap()
        val oldDeg = currentRotations[pageIndex] ?: 0
        val newDeg = (oldDeg + degrees) % 360
        currentRotations[pageIndex] = if (newDeg < 0) newDeg + 360 else newDeg
        _rotatePageRotations.value = currentRotations
    }

    fun resetRotatePageRotations() {
        _rotatePageRotations.value = emptyMap()
    }

    fun toggleDeleteRotatePage(pageIndex: Int) {
        val total = _rotatePageCount.value
        val currentDeleted = _rotateDeletedPages.value.toMutableSet()
        val currentSelected = _rotateSelectedPages.value.toMutableSet()
        if (currentDeleted.contains(pageIndex)) {
            currentDeleted.remove(pageIndex)
        } else {
            if (currentDeleted.size >= total - 1) {
                _userMessage.value = str(R.string.vm_min_one_page_remain)
                return
            }
            currentDeleted.add(pageIndex)
            currentSelected.remove(pageIndex)
        }
        _rotateDeletedPages.value = currentDeleted
        _rotateSelectedPages.value = currentSelected
    }

    fun deleteSelectedRotatePages() {
        val total = _rotatePageCount.value
        val selected = _rotateSelectedPages.value
        if (selected.isEmpty()) return
        val combined = (_rotateDeletedPages.value + selected)
        if (combined.size >= total) {
            // Keep at least the first non-deleted page
            val keepPage = (0 until total).firstOrNull { ! _rotateDeletedPages.value.contains(it) } ?: 0
            _rotateDeletedPages.value = combined - keepPage
            _rotateSelectedPages.value = setOf(keepPage)
            _userMessage.value = str(R.string.vm_kept_one_page)
        } else {
            _rotateDeletedPages.value = combined
            _rotateSelectedPages.value = emptySet()
        }
    }

    fun restoreAllDeletedRotatePages() {
        _rotateDeletedPages.value = emptySet()
    }

    fun executePdfRotate() {
        val uri = _rotateSourceUri.value ?: return
        val file = _rotateSourceFile.value ?: return
        val rotations = _rotatePageRotations.value
        val deleted = _rotateDeletedPages.value
        val hasRotation = rotations.any { it.value % 360 != 0 }

        if (!hasRotation && deleted.isEmpty()) {
            _userMessage.value = str(R.string.vm_no_rotation_changes)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_applying_rotations)
            try {
                val outputFile = repository.rotatePdfPages(
                    context = getApplication(),
                    sourceUri = uri,
                    pageRotations = rotations,
                    outputName = _rotateOutputName.value,
                    originalSizeBytes = file.length(),
                    pageCount = _rotatePageCount.value,
                    deletedPages = deleted
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "rotate",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- IMAGE TO PDF & DOCUMENT SCAN STUDIO STATE & FUNCTIONS ---
    private val _scannedImageItems = MutableStateFlow<List<com.example.data.pdf.ScannedImageItem>>(emptyList())
    val scannedImageItems: StateFlow<List<com.example.data.pdf.ScannedImageItem>> = _scannedImageItems.asStateFlow()

    private val _selectedImageUris = MutableStateFlow<List<Uri>>(emptyList())
    val selectedImageUris: StateFlow<List<Uri>> = _selectedImageUris.asStateFlow()

    private val _imageToPdfOptions = MutableStateFlow(com.example.data.pdf.ImageToPdfOptions())
    val imageToPdfOptions: StateFlow<com.example.data.pdf.ImageToPdfOptions> = _imageToPdfOptions.asStateFlow()

    private val _imageToPdfOutputName = MutableStateFlow("PDFCraft_Scans.pdf")
    val imageToPdfOutputName: StateFlow<String> = _imageToPdfOutputName.asStateFlow()

    fun setImageToPdfOutputName(name: String) { _imageToPdfOutputName.value = name }

    fun setImageToPdfOptions(options: com.example.data.pdf.ImageToPdfOptions) {
        _imageToPdfOptions.value = options
    }

    fun addImagesToPdf(uris: List<Uri>) {
        val current = _scannedImageItems.value.toMutableList()
        current.addAll(uris.map { com.example.data.pdf.ScannedImageItem(uri = it) })
        _scannedImageItems.value = current
        _selectedImageUris.value = current.map { it.uri }
    }

    fun removeImageFromPdf(index: Int) {
        val current = _scannedImageItems.value.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            _scannedImageItems.value = current
            _selectedImageUris.value = current.map { it.uri }
        }
    }

    fun moveImageToPdf(fromIndex: Int, toIndex: Int) {
        val current = _scannedImageItems.value.toMutableList()
        if (fromIndex in current.indices && toIndex in current.indices) {
            val item = current.removeAt(fromIndex)
            current.add(toIndex, item)
            _scannedImageItems.value = current
            _selectedImageUris.value = current.map { it.uri }
        }
    }

    fun rotateScannedImage(index: Int, deltaDegrees: Int = 90) {
        val current = _scannedImageItems.value.toMutableList()
        if (index in current.indices) {
            val item = current[index]
            val nextRot = ((item.rotationDegrees + deltaDegrees) % 360 + 360) % 360
            current[index] = item.copy(rotationDegrees = nextRot)
            _scannedImageItems.value = current
        }
    }

    fun setScannedImageFilter(index: Int, filter: com.example.data.pdf.ScanFilter) {
        val current = _scannedImageItems.value.toMutableList()
        if (index in current.indices) {
            current[index] = current[index].copy(filter = filter)
            _scannedImageItems.value = current
        }
    }

    fun applyFilterToAllScannedImages(filter: com.example.data.pdf.ScanFilter) {
        _scannedImageItems.value = _scannedImageItems.value.map { it.copy(filter = filter) }
    }

    fun clearImagesToPdf() {
        _scannedImageItems.value = emptyList()
        _selectedImageUris.value = emptyList()
    }

    fun executeImagesToPdf() {
        val items = _scannedImageItems.value
        if (items.isEmpty()) {
            _userMessage.value = str(R.string.vm_select_image_first)
            return
        }
        val options = _imageToPdfOptions.value
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_converting_scans, items.size)
            try {
                val outputFile = repository.convertImagesToPdf(
                    context = getApplication(),
                    items = items,
                    options = options,
                    outputName = _imageToPdfOutputName.value
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "image_to_pdf",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- PAGE NUMBER STATE & FUNCTIONS ---
    private val _pageNumberSourceUri = MutableStateFlow<Uri?>(null)
    val pageNumberSourceUri: StateFlow<Uri?> = _pageNumberSourceUri.asStateFlow()

    private val _pageNumberSourceFile = MutableStateFlow<File?>(null)
    val pageNumberSourceFile: StateFlow<File?> = _pageNumberSourceFile.asStateFlow()

    private val _pageNumberOptions = MutableStateFlow(com.example.data.pdf.PageNumberOptions())
    val pageNumberOptions: StateFlow<com.example.data.pdf.PageNumberOptions> = _pageNumberOptions.asStateFlow()

    private val _pageNumberOutputName = MutableStateFlow("PDFCraft_Numbered.pdf")
    val pageNumberOutputName: StateFlow<String> = _pageNumberOutputName.asStateFlow()

    fun setPageNumberOutputName(name: String) { _pageNumberOutputName.value = name }

    fun loadPdfForPageNumber(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_analyzing_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                val localUri = Uri.fromFile(file)
                val info = PdfEngine.readPdfMetadata(getApplication(), localUri)
                _pageNumberSourceUri.value = localUri
                _pageNumberSourceFile.value = file
                _pageNumberOutputName.value = "Numbered_${file.name}"

                recordRecentFileAccess(file, info.pageCount)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun updatePageNumberOptions(
        formatPattern: String? = null,
        position: com.example.data.pdf.PageNumberPosition? = null,
        startPageNumber: Int? = null,
        fontSize: Float? = null,
        marginPt: Float? = null
    ) {
        val curr = _pageNumberOptions.value
        _pageNumberOptions.value = curr.copy(
            formatPattern = formatPattern ?: curr.formatPattern,
            position = position ?: curr.position,
            startPageNumber = startPageNumber ?: curr.startPageNumber,
            fontSize = fontSize ?: curr.fontSize,
            marginPt = marginPt ?: curr.marginPt
        )
    }

    fun executeAddPageNumbers() {
        val uri = _pageNumberSourceUri.value ?: return
        val file = _pageNumberSourceFile.value ?: return

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_adding_page_numbers)
            try {
                val outputFile = repository.addPageNumbersToPdf(
                    context = getApplication(),
                    sourceUri = uri,
                    options = _pageNumberOptions.value,
                    outputName = _pageNumberOutputName.value,
                    originalSizeBytes = file.length()
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "page_number",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- TEXT TO PDF STATE & FUNCTIONS ---
    private val _textToPdfContent = MutableStateFlow("")
    val textToPdfContent: StateFlow<String> = _textToPdfContent.asStateFlow()

    private val _textToPdfOptions = MutableStateFlow(com.example.data.pdf.TextToPdfOptions())
    val textToPdfOptions: StateFlow<com.example.data.pdf.TextToPdfOptions> = _textToPdfOptions.asStateFlow()

    private val _textToPdfOutputName = MutableStateFlow("Document.pdf")
    val textToPdfOutputName: StateFlow<String> = _textToPdfOutputName.asStateFlow()

    fun setTextToPdfContent(content: String) { _textToPdfContent.value = content }
    fun setTextToPdfOutputName(name: String) { _textToPdfOutputName.value = name }

    fun updateTextToPdfOptions(
        title: String? = null,
        fontSize: Float? = null,
        lineSpacingMultiplier: Float? = null,
        marginPt: Float? = null,
        fontFamily: com.example.data.pdf.TextFontFamily? = null,
        pageSize: com.example.data.pdf.PageSizeFormat? = null,
        includePageNumbers: Boolean? = null,
        includeHeaderDate: Boolean? = null
    ) {
        val curr = _textToPdfOptions.value
        _textToPdfOptions.value = curr.copy(
            title = title ?: curr.title,
            fontSize = fontSize ?: curr.fontSize,
            lineSpacingMultiplier = lineSpacingMultiplier ?: curr.lineSpacingMultiplier,
            marginPt = marginPt ?: curr.marginPt,
            fontFamily = fontFamily ?: curr.fontFamily,
            pageSize = pageSize ?: curr.pageSize,
            includePageNumbers = includePageNumbers ?: curr.includePageNumbers,
            includeHeaderDate = includeHeaderDate ?: curr.includeHeaderDate
        )
    }

    fun loadTextFromUri(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val text = com.example.data.pdf.PdfTextAndMediaService.readTextFromUri(getApplication(), uri)
                _textToPdfContent.value = text
                val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Document.pdf"
                _textToPdfOutputName.value = "${fileName.substringBeforeLast('.')}.pdf"
                _userMessage.value = str(R.string.vm_imported_text_chars, text.length)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeTextToPdf() {
        val text = _textToPdfContent.value
        if (text.isBlank()) {
            _userMessage.value = str(R.string.vm_enter_text_first)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_converting_text)
            try {
                val outputFile = repository.convertTextToPdf(
                    context = getApplication(),
                    rawText = text,
                    options = _textToPdfOptions.value,
                    outputName = _textToPdfOutputName.value
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "text_to_pdf",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- PDF TO TEXT EXTRACTOR STATE & FUNCTIONS ---
    private val _pdfToTextSourceUri = MutableStateFlow<Uri?>(null)
    val pdfToTextSourceUri: StateFlow<Uri?> = _pdfToTextSourceUri.asStateFlow()

    private val _pdfToTextSourceFile = MutableStateFlow<File?>(null)
    val pdfToTextSourceFile: StateFlow<File?> = _pdfToTextSourceFile.asStateFlow()

    private val _extractedPdfText = MutableStateFlow("")
    val extractedPdfText: StateFlow<String> = _extractedPdfText.asStateFlow()

    fun setExtractedPdfText(text: String) { _extractedPdfText.value = text }

    fun loadPdfForTextExtraction(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_extracting_text)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                val localUri = Uri.fromFile(file)
                val info = PdfEngine.readPdfMetadata(getApplication(), localUri)
                _pdfToTextSourceUri.value = localUri
                _pdfToTextSourceFile.value = file

                val text = repository.extractTextFromPdf(getApplication(), file)
                _extractedPdfText.value = text

                recordRecentFileAccess(file, info.pageCount)
                _userMessage.value = str(R.string.vm_extracted_text_chars, text.length)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun clearPdfToText() {
        _pdfToTextSourceUri.value = null
        _pdfToTextSourceFile.value = null
        _extractedPdfText.value = ""
    }

    // --- PDF TO IMAGES STATE & FUNCTIONS ---
    private val _pdfToImagesSourceUri = MutableStateFlow<Uri?>(null)
    val pdfToImagesSourceUri: StateFlow<Uri?> = _pdfToImagesSourceUri.asStateFlow()

    private val _pdfToImagesSourceFile = MutableStateFlow<File?>(null)
    val pdfToImagesSourceFile: StateFlow<File?> = _pdfToImagesSourceFile.asStateFlow()

    private val _exportedImages = MutableStateFlow<List<File>>(emptyList())
    val exportedImages: StateFlow<List<File>> = _exportedImages.asStateFlow()

    private val _isJpegImageExport = MutableStateFlow(false)
    val isJpegImageExport: StateFlow<Boolean> = _isJpegImageExport.asStateFlow()

    fun setIsJpegImageExport(isJpeg: Boolean) { _isJpegImageExport.value = isJpeg }

    fun clearPdfToImages() {
        _pdfToImagesSourceUri.value = null
        _pdfToImagesSourceFile.value = null
        _exportedImages.value = emptyList()
    }

    fun loadPdfForImageExport(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val file = PdfEngine.convertAnyFileToPdf(getApplication(), uri)
                val localUri = Uri.fromFile(file)
                val info = PdfEngine.readPdfMetadata(getApplication(), localUri)
                _pdfToImagesSourceUri.value = localUri
                _pdfToImagesSourceFile.value = file
                _exportedImages.value = emptyList()

                recordRecentFileAccess(file, info.pageCount)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executePdfToImages() {
        val file = _pdfToImagesSourceFile.value ?: return

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_rendering_images)
            try {
                val outputFiles = repository.renderPdfToImages(
                    context = getApplication(),
                    pdfFile = file,
                    isJpeg = _isJpegImageExport.value
                )
                _exportedImages.value = outputFiles
                _userMessage.value = str(R.string.vm_rendered_images_summary, outputFiles.size)
                onPdfOperationCompleted("pdf_to_images")
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    // --- HTML TO PDF STATE & FUNCTIONS ---
    private val _htmlContent = MutableStateFlow("")
    val htmlContent: StateFlow<String> = _htmlContent.asStateFlow()

    private val _htmlDocTitle = MutableStateFlow("")
    val htmlDocTitle: StateFlow<String> = _htmlDocTitle.asStateFlow()

    private val _htmlOutputName = MutableStateFlow("WebDocument.pdf")
    val htmlOutputName: StateFlow<String> = _htmlOutputName.asStateFlow()

    fun setHtmlContent(content: String) { _htmlContent.value = content }
    fun setHtmlDocTitle(title: String) { _htmlDocTitle.value = title }
    fun setHtmlOutputName(name: String) { _htmlOutputName.value = name }

    fun loadHtmlFromUri(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_reading_pdf)
            try {
                val text = com.example.data.pdf.PdfTextAndMediaService.readTextFromUri(getApplication(), uri)
                _htmlContent.value = text
                val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "WebDocument.pdf"
                _htmlOutputName.value = "${fileName.substringBeforeLast('.')}.pdf"
                _userMessage.value = str(R.string.vm_imported_text_chars, text.length)
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_load_pdf, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun executeHtmlToPdf() {
        val html = _htmlContent.value
        if (html.isBlank()) {
            _userMessage.value = str(R.string.vm_enter_html_first)
            return
        }

        viewModelScope.launch {
            _isProcessing.value = true
            _processingMessage.value = str(R.string.vm_converting_html)
            try {
                val outputFile = repository.convertHtmlToPdf(
                    context = getApplication(),
                    htmlContent = html,
                    title = _htmlDocTitle.value,
                    outputName = _htmlOutputName.value
                )
                publishCompletedPdfOutput(
                    outputFile = outputFile,
                    operationName = "html_to_pdf",
                    summary = str(R.string.vm_export_saved_summary, outputFile.name, PdfEngine.formatFileSize(outputFile.length()))
                )
            } catch (e: Exception) {
                _userMessage.value = str(R.string.vm_error_operation_failed, e.localizedMessage ?: "")
            } finally {
                _isProcessing.value = false
            }
        }
    }

    private suspend fun readPageCountSafely(file: File): Int = PdfEngine.getPageCount(file)

    // Keep init at the bottom of the class so every MutableStateFlow, StateFlow, and controller
    // property is fully initialized before any Dispatchers.IO startup coroutine executes.
    init {
        android.util.Log.d("PDFCraft_Logcat", "MainViewModel init block starting")
        satisfactionManager.onAppLaunch()

        // Increment session count on launch
        val newCount = prefs.getInt("pref_session_count", 0) + 1
        prefs.edit().putInt("pref_session_count", newCount).apply()
        _sessionCount.value = newCount

        try {
            FirebaseConfigManager.initialize(application)
        } catch (t: Throwable) {
            android.util.Log.e("PDFCraft_Logcat", "FirebaseConfigManager init error: ${t.localizedMessage}", t)
        }

        updateTempFilesSize()
        refreshSavedSignaturesAsync()
        android.util.Log.d("PDFCraft_Logcat", "MainViewModel init complete")
    }

    override fun onCleared() {
        super.onCleared()
        watermarkPreviewJob?.cancel()
        metadataJob?.cancel()
        pageOrganizerController.onCleared()
    }
}

