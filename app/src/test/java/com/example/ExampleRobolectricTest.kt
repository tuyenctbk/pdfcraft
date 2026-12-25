package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PdfOperationType
import com.example.data.pdf.ImageToPdfOptions
import com.example.data.pdf.PdfAnnotationType
import com.example.data.pdf.PdfEngine
import com.example.data.pdf.PdfFormAnnotation
import com.example.data.pdf.PdfPageMargin
import com.example.data.pdf.PdfPageOrientation
import com.example.data.pdf.PdfPageSizePreset
import com.example.data.pdf.ScanFilter
import com.example.data.pdf.ScannedImageItem
import com.example.data.pdf.SignOptions
import com.example.ui.util.ReaderProgressStore
import com.example.ui.util.SatisfactionManager
import com.example.ui.util.SignatureStore
import org.junit.Assert.assertNull
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("PDFCraft", appName)
  }

  @Test
  fun `satisfaction manager suppresses popups for new users and respects tenure and caps`() {
    SatisfactionManager.resetForTest()
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = context.getSharedPreferences("pdfcraft_satisfaction_prefs", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()

    val manager = SatisfactionManager.getInstance(context)
    // Fresh user: even after 15 operations on Day 1, neither banner nor auto-donation should trigger
    repeat(15) { manager.onOperationCompleted() }
    repeat(8) { manager.onAppLaunch() }
    assertFalse("Banner should not show on day 1", manager.showHomeDonationBanner.value)
    assertFalse("Auto donation must stay disabled for calm UX", manager.shouldAutoShowDonationDialog())
    assertFalse("Minimum 3-day tenure must fail on day 1", manager.hasMinimumTenure(3L, 3))

    // Even at 25 ops & 15 days (above old thresholds), banner must still wait for calmer thresholds
    val fifteenDaysAgo = System.currentTimeMillis() - (15L * 24L * 3600L * 1000L)
    prefs.edit().putLong("pref_first_install_time", fifteenDaysAgo).commit()
    repeat(10) { manager.onOperationCompleted() }
    manager.updateBannerVisibility()
    assertTrue("Minimum tenure satisfied after 15 days & 8 launches", manager.hasMinimumTenure(3L, 3))
    assertFalse("Banner stays hidden below calm 30-op / 12-launch / 21-day thresholds", manager.showHomeDonationBanner.value)
    assertFalse("Auto donation remains disabled even for returning users", manager.shouldAutoShowDonationDialog())

    // Simulate 22 days since install, 12+ launches, and 30+ total operations -> quiet banner eligible
    val twentyTwoDaysAgo = System.currentTimeMillis() - (22L * 24L * 3600L * 1000L)
    prefs.edit().putLong("pref_first_install_time", twentyTwoDaysAgo).commit()
    repeat(5) { manager.onOperationCompleted() }
    repeat(4) { manager.onAppLaunch() }
    manager.updateBannerVisibility()
    assertTrue("Quiet home banner eligible for long-term satisfied user", manager.showHomeDonationBanner.value)
    assertFalse("Auto donation popup never triggers automatically", manager.shouldAutoShowDonationDialog())

    // Dismissing home banner silences it for 90 days
    manager.dismissHomeBanner()
    assertFalse("Dismissing home banner hides it", manager.showHomeDonationBanner.value)

    val thirtyDaysAgo = System.currentTimeMillis() - (30L * 24L * 3600L * 1000L)
    prefs.edit().putLong("pref_donation_banner_dismissed_time", thirtyDaysAgo).commit()
    manager.updateBannerVisibility()
    assertFalse("Banner stays hidden during 90-day cooldown", manager.showHomeDonationBanner.value)

    val ninetyOneDaysAgo = System.currentTimeMillis() - (91L * 24L * 3600L * 1000L)
    prefs.edit().putLong("pref_donation_banner_dismissed_time", ninetyOneDaysAgo).commit()
    manager.updateBannerVisibility()
    assertTrue("Banner eligible again after 90-day cooldown", manager.showHomeDonationBanner.value)

    // Supporter status permanently silences banner
    manager.markAsSupporter()
    assertTrue(manager.isSupporter.value)
    assertFalse(manager.showHomeDonationBanner.value)
    assertFalse(manager.shouldAutoShowDonationDialog())
  }

  @Test
  fun `reader progress store persists pages bookmarks scroll mode and reading theme`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    context.getSharedPreferences("pdfcraft_reader_progress_prefs", Context.MODE_PRIVATE)
      .edit().clear().commit()

    val store = ReaderProgressStore.getInstance(context)
    val docA = File(context.cacheDir, "report_alpha.pdf").absolutePath
    val docB = File(context.cacheDir, "notes_beta.pdf").absolutePath

    assertEquals(0, store.getLastPageIndex(docA))
    store.saveLastPageIndex(docA, 12)
    store.saveLastPageIndex(docB, 3)

    assertEquals(12, store.getLastPageIndex(docA))
    assertEquals(3, store.getLastPageIndex(docB))

    assertTrue(store.getBookmarks(docA).isEmpty())
    store.toggleBookmark(docA, 7)
    store.toggleBookmark(docA, 2)
    assertEquals(setOf(2, 7), store.getBookmarks(docA))
    store.toggleBookmark(docA, 2)
    assertEquals(setOf(7), store.getBookmarks(docA))

    assertFalse(store.isVerticalScrollMode())
    store.setVerticalScrollMode(true)
    assertTrue(store.isVerticalScrollMode())

    store.saveReadingModeName("SEPIA")
    assertEquals("SEPIA", store.getSavedReadingModeName())
  }

  @Test
  fun `pdf engine inspects lock status and decrypts password and permission protected pdfs`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "unlock_test").apply { mkdirs() }
    val userProtectedFile = File(tempDir, "locked_user.pdf")
    val ownerRestrictedFile = File(tempDir, "restricted_owner.pdf")

    PDDocument().use { doc ->
      doc.addPage(PDPage())
      val ap = AccessPermission().apply { setCanModify(false) }
      val spp = StandardProtectionPolicy("owner123", "secret42", ap).apply {
        encryptionKeyLength = 128
      }
      doc.protect(spp)
      doc.save(userProtectedFile)
    }

    PDDocument().use { doc ->
      doc.addPage(PDPage())
      val ap = AccessPermission().apply {
        setCanPrint(false)
        setCanModify(false)
      }
      val spp = StandardProtectionPolicy("ownerOnly", "", ap).apply {
        encryptionKeyLength = 128
      }
      doc.protect(spp)
      doc.save(ownerRestrictedFile)
    }

    val userLock = PdfEngine.inspectPdfLock(userProtectedFile)
    assertEquals(PdfEngine.PdfLockStatus.PASSWORD_REQUIRED, userLock.lockStatus)

    val ownerLock = PdfEngine.inspectPdfLock(ownerRestrictedFile)
    assertEquals(PdfEngine.PdfLockStatus.RESTRICTED_OWNER_ONLY, ownerLock.lockStatus)
    assertEquals(1, ownerLock.pageCount)

    try {
      PdfEngine.decryptPdf(
        context = context,
        sourceUri = Uri.fromFile(userProtectedFile),
        password = "wrong_password",
        outputFileName = "Should_Fail.pdf"
      )
      fail("Expected InvalidPdfPasswordException for incorrect password")
    } catch (_: PdfEngine.InvalidPdfPasswordException) {
      // Expected
    }

    val unlockedFromUser = PdfEngine.decryptPdf(
      context = context,
      sourceUri = Uri.fromFile(userProtectedFile),
      password = "secret42",
      outputFileName = "Unlocked_User.pdf"
    )
    val verifiedUserUnlock = PdfEngine.inspectPdfLock(unlockedFromUser)
    assertEquals(PdfEngine.PdfLockStatus.UNLOCKED, verifiedUserUnlock.lockStatus)
    assertEquals(1, verifiedUserUnlock.pageCount)

    val unlockedFromOwner = PdfEngine.decryptPdf(
      context = context,
      sourceUri = Uri.fromFile(ownerRestrictedFile),
      password = "",
      outputFileName = "Unlocked_Owner.pdf"
    )
    val verifiedOwnerUnlock = PdfEngine.inspectPdfLock(unlockedFromOwner)
    assertEquals(PdfEngine.PdfLockStatus.UNLOCKED, verifiedOwnerUnlock.lockStatus)
    assertEquals(1, verifiedOwnerUnlock.pageCount)
  }

  @Test
  fun `signature store and pdf engine apply drawn signature at visual coordinates`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "sign_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "contract.pdf")
    PDDocument().use { doc ->
      doc.addPage(PDPage())
      doc.addPage(PDPage().apply { rotation = 90 })
      doc.save(sourcePdf)
    }

    val sigBitmap = Bitmap.createBitmap(180, 60, Bitmap.Config.ARGB_8888).apply {
      val c = Canvas(this)
      c.drawColor(Color.TRANSPARENT)
    }

    val store = SignatureStore.getInstance(context)
    val savedFile = store.saveSignature(sigBitmap)
    assertTrue("Signature PNG should be saved", savedFile != null && savedFile.exists())
    assertTrue("Saved signatures list should not be empty", store.listSavedSignatures().isNotEmpty())
    val reloaded = store.loadSignatureBitmap(savedFile!!)
    assertTrue("Reloaded bitmap should match width", reloaded != null && reloaded.width == 180)
    assertTrue("Delete signature should succeed", store.deleteSignature(savedFile))

    val signedFile = PdfEngine.signPdf(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      options = SignOptions(
        signerName = "Jane Doe",
        reason = "Approved",
        pageIndex = 1,
        normalizedCenterX = 0.65f,
        normalizedCenterY = 0.78f,
        widthFraction = 0.35f,
        signatureBitmap = sigBitmap,
        includeSignerStamp = true,
        includeDate = true
      ),
      outputFileName = "Contract_Signed.pdf"
    )
    assertTrue("Signed PDF must exist and be non-empty", signedFile.exists() && signedFile.length() > sourcePdf.length())
    PDDocument.load(signedFile).use { doc ->
      assertEquals(2, doc.numberOfPages)
    }
  }

  @Test
  fun `scan filters rotation and A4 page sizing produce properly proportioned PDF`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "scan_test").apply { mkdirs() }
    val photoFile = File(tempDir, "receipt_photo.png")
    val srcBitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
      Canvas(this).drawColor(Color.LTGRAY)
    }
    FileOutputStream(photoFile).use { fos ->
      srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
    }

    val filtered = PdfEngine.applyScanFilterAndRotation(srcBitmap, 90, ScanFilter.BLACK_AND_WHITE)
    assertEquals(100, filtered.width)
    assertEquals(200, filtered.height)

    val outPdf = PdfEngine.convertImagesToPdf(
      context = context,
      items = listOf(
        ScannedImageItem(
          uri = Uri.fromFile(photoFile),
          rotationDegrees = 90,
          filter = ScanFilter.DOC_ENHANCED
        )
      ),
      options = ImageToPdfOptions(
        pageSize = PdfPageSizePreset.A4,
        orientation = PdfPageOrientation.PORTRAIT,
        margin = PdfPageMargin.STANDARD
      ),
      outputName = "Scan_A4.pdf"
    )
    assertTrue("Scanned PDF should exist", outPdf.exists())
    PDDocument.load(outPdf).use { doc ->
      assertEquals(1, doc.numberOfPages)
      val box = doc.getPage(0).mediaBox
      assertEquals(595.28f, box.width, 1.0f)
      assertEquals(841.89f, box.height, 1.0f)
    }
  }

  @Test
  fun `pdf engine extracts nested table of contents outline entries`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "outline_test").apply { mkdirs() }
    val bookPdf = File(tempDir, "manual_outline.pdf")

    PDDocument().use { doc ->
      val p0 = PDPage()
      val p1 = PDPage()
      val p2 = PDPage()
      doc.addPage(p0)
      doc.addPage(p1)
      doc.addPage(p2)

      val outline = PDDocumentOutline()
      doc.documentCatalog.documentOutline = outline

      val ch1 = PDOutlineItem().apply {
        title = "Chapter 1: Getting Started"
        destination = PDPageFitWidthDestination().apply { page = p0 }
      }
      val sec11 = PDOutlineItem().apply {
        title = "1.1 Quick Setup"
        destination = PDPageFitWidthDestination().apply { page = p1 }
      }
      val ch2 = PDOutlineItem().apply {
        title = "Chapter 2: Advanced Usage"
        destination = PDPageFitWidthDestination().apply { page = p2 }
      }
      ch1.addLast(sec11)
      outline.addLast(ch1)
      outline.addLast(ch2)

      doc.save(bookPdf)
    }

    val entries = PdfEngine.extractDocumentOutline(bookPdf)
    assertEquals(3, entries.size)
    assertEquals("Chapter 1: Getting Started", entries[0].title)
    assertEquals(0, entries[0].pageIndex)
    assertEquals(0, entries[0].depth)

    assertEquals("1.1 Quick Setup", entries[1].title)
    assertEquals(1, entries[1].pageIndex)
    assertEquals(1, entries[1].depth)

    assertEquals("Chapter 2: Advanced Usage", entries[2].title)
    assertEquals(2, entries[2].pageIndex)
    assertEquals(0, entries[2].depth)
  }

  @Test
  fun `pdf form filler applies text date checkmarks crosses and highlights on normal and rotated pages`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "fill_form_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "blank_form.pdf")

    PDDocument().use { doc ->
      doc.addPage(PDPage())
      val rotatedPage = PDPage().apply { rotation = 90 }
      doc.addPage(rotatedPage)
      doc.save(sourcePdf)
    }

    val annotations = listOf(
      PdfFormAnnotation(
        pageIndex = 0,
        type = PdfAnnotationType.TEXT,
        text = "Jane Doe",
        normalizedX = 0.25f,
        normalizedY = 0.30f,
        fontSizePt = 14f,
        isBold = true
      ),
      PdfFormAnnotation(
        pageIndex = 0,
        type = PdfAnnotationType.DATE,
        text = "2026-12-25",
        normalizedX = 0.65f,
        normalizedY = 0.30f,
        fontSizePt = 12f
      ),
      PdfFormAnnotation(
        pageIndex = 0,
        type = PdfAnnotationType.CHECKMARK,
        normalizedX = 0.20f,
        normalizedY = 0.50f,
        fontSizePt = 16f,
        colorRgb = intArrayOf(5, 150, 105)
      ),
      PdfFormAnnotation(
        pageIndex = 0,
        type = PdfAnnotationType.CROSS,
        normalizedX = 0.40f,
        normalizedY = 0.50f,
        fontSizePt = 16f,
        colorRgb = intArrayOf(220, 38, 38)
      ),
      PdfFormAnnotation(
        pageIndex = 0,
        type = PdfAnnotationType.HIGHLIGHT,
        normalizedX = 0.50f,
        normalizedY = 0.70f,
        fontSizePt = 16f,
        colorRgb = intArrayOf(250, 204, 21)
      ),
      PdfFormAnnotation(
        pageIndex = 1,
        type = PdfAnnotationType.TEXT,
        text = "Approved",
        normalizedX = 0.50f,
        normalizedY = 0.50f,
        fontSizePt = 15f
      )
    )

    val outputPdf = PdfEngine.applyFormAnnotations(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      annotations = annotations,
      outputFileName = "Filled_Form.pdf"
    )

    assertTrue("Filled PDF should exist", outputPdf.exists())
    assertTrue("Filled PDF should be non-empty", outputPdf.length() > 0L)
    val extractedText = PDDocument.load(outputPdf).use { doc ->
      assertEquals(2, doc.numberOfPages)
      assertEquals(90, doc.getPage(1).rotation)
      PDFTextStripper().getText(doc)
    }
    assertTrue("Filled PDF should contain text annotation", extractedText.contains("Jane Doe"))
    assertTrue("Filled PDF should contain date annotation", extractedText.contains("2026-12-25"))
    assertTrue("Filled PDF should contain rotated-page annotation", extractedText.contains("Approved"))
  }

  @Test
  fun `home screen shortcut actions resolve to expected PDFCraft tools`() {
    assertEquals(PdfOperationType.FILL_FORM, MainActivity.resolveShortcutTool(MainActivity.ACTION_SHORTCUT_FILL))
    assertEquals(PdfOperationType.IMAGE_TO_PDF, MainActivity.resolveShortcutTool(MainActivity.ACTION_SHORTCUT_SCAN))
    assertEquals(PdfOperationType.SIGN, MainActivity.resolveShortcutTool(MainActivity.ACTION_SHORTCUT_SIGN))
    assertEquals(PdfOperationType.MERGE, MainActivity.resolveShortcutTool(MainActivity.ACTION_SHORTCUT_MERGE))
    assertNull(MainActivity.resolveShortcutTool("com.example.UNKNOWN_ACTION"))
    assertNull(MainActivity.resolveShortcutTool(null))
  }

  @Test
  fun `privacy redaction permanently flattens redacted page text while keeping unredacted pages intact`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "redact_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "confidential_contract.pdf")

    PDDocument().use { doc ->
      val p0 = PDPage()
      val p1 = PDPage()
      doc.addPage(p0)
      doc.addPage(p1)
      com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, p0).use { cs ->
        cs.beginText()
        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 14f)
        cs.newLineAtOffset(60f, 700f)
        cs.showText("TOP SECRET SSN 123-45-6789")
        cs.endText()
      }
      com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, p1).use { cs ->
        cs.beginText()
        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 14f)
        cs.newLineAtOffset(60f, 700f)
        cs.showText("PUBLIC APPENDIX PAGE TWO")
        cs.endText()
      }
      doc.save(sourcePdf)
    }

    val redactedPdf = PdfEngine.applyRedactions(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      boxes = listOf(
        com.example.data.pdf.PdfRedactionBox(
          pageIndex = 0,
          left = 0.05f,
          top = 0.05f,
          right = 0.90f,
          bottom = 0.25f,
          colorRgb = intArrayOf(0, 0, 0)
        )
      ),
      outputFileName = "Contract_Redacted.pdf"
    )

    assertTrue("Redacted PDF should exist", redactedPdf.exists())
    assertTrue("Redacted PDF should be non-empty", redactedPdf.length() > 0L)
    val extractedText = PDDocument.load(redactedPdf).use { doc ->
      assertEquals(2, doc.numberOfPages)
      PDFTextStripper().getText(doc)
    }
    assertFalse("Redacted page text must be irreversibly removed from text stream", extractedText.contains("123-45-6789"))
    assertTrue("Unredacted page text must remain losslessly preserved", extractedText.contains("PUBLIC APPENDIX PAGE TWO"))
  }

  @Test
  fun `visual page cropping shrinks crop and media boxes on normal and 90-degree rotated pages`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "crop_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "wide_margins.pdf")

    PDDocument().use { doc ->
      val p0 = PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(600f, 800f))
      val p1 = PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(600f, 800f)).apply { rotation = 90 }
      doc.addPage(p0)
      doc.addPage(p1)
      doc.save(sourcePdf)
    }

    val margins = com.example.data.pdf.PdfCropMargins(left = 0.10f, top = 0.20f, right = 0.10f, bottom = 0.05f)
    assertEquals(60, margins.keptAreaPercent)

    // Crop all pages
    val allCropped = PdfEngine.applyCrop(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      pageIndex = 0,
      applyToAllPages = true,
      margins = margins,
      outputFileName = "Cropped_All.pdf"
    )
    assertTrue(allCropped.exists())
    PDDocument.load(allCropped).use { doc ->
      assertEquals(2, doc.numberOfPages)
      // Page 0 (0 deg): width loses left+right (20%) => 480, height loses top+bottom (25%) => 600
      val b0 = doc.getPage(0).cropBox
      assertEquals(480f, b0.width, 1.0f)
      assertEquals(600f, b0.height, 1.0f)

      // Page 1 (90 deg CW): PDF width loses visual top+bottom (25%) => 450, PDF height loses visual left+right (20%) => 640
      val b1 = doc.getPage(1).cropBox
      assertEquals(450f, b1.width, 1.0f)
      assertEquals(640f, b1.height, 1.0f)
    }

    // Crop single page only (page 0)
    val singleCropped = PdfEngine.applyCrop(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      pageIndex = 0,
      applyToAllPages = false,
      margins = margins,
      outputFileName = "Cropped_Single.pdf"
    )
    PDDocument.load(singleCropped).use { doc ->
      assertEquals(480f, doc.getPage(0).cropBox.width, 1.0f)
      assertEquals(600f, doc.getPage(1).cropBox.width, 1.0f)
      assertEquals(800f, doc.getPage(1).cropBox.height, 1.0f)
    }
  }

  @Test
  fun `favorites store persists starred files and customizable pinned hub tools within bounds`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store1 = com.example.ui.util.FavoritesStore.createForTest(context)
    store1.resetPinnedTools()

    val samplePath = "/tmp/important_invoice.pdf"
    assertFalse(store1.isFavoriteFile(samplePath))
    assertTrue(store1.toggleFavoriteFile(samplePath))
    assertTrue(store1.isFavoriteFile(samplePath))

    // Verify persistence across a fresh store instance backed by SharedPreferences
    val store2 = com.example.ui.util.FavoritesStore.createForTest(context)
    assertTrue(store2.isFavoriteFile(samplePath))
    assertFalse(store2.toggleFavoriteFile(samplePath))
    assertFalse(store2.isFavoriteFile(samplePath))

    // Verify pinned tools defaults, toggle, max=8 and min=2 bounds
    assertEquals(com.example.ui.util.FavoritesStore.DEFAULT_PINNED_TOOLS, store2.pinnedTools.value)
    assertTrue(store2.togglePinnedTool(PdfOperationType.SPLIT))
    assertTrue(store2.togglePinnedTool(PdfOperationType.ROTATE))
    assertEquals(8, store2.pinnedTools.value.size)
    // Adding 9th tool must be blocked
    assertFalse(store2.togglePinnedTool(PdfOperationType.UNLOCK))
    assertEquals(8, store2.pinnedTools.value.size)

    // Remove down to MIN_PINNED_TOOLS (2) and verify removing below min is blocked
    while (store2.pinnedTools.value.size > com.example.ui.util.FavoritesStore.MIN_PINNED_TOOLS) {
      assertTrue(store2.togglePinnedTool(store2.pinnedTools.value.last()))
    }
    assertFalse(store2.togglePinnedTool(store2.pinnedTools.value.first()))
    assertEquals(com.example.ui.util.FavoritesStore.MIN_PINNED_TOOLS, store2.pinnedTools.value.size)

    store2.resetPinnedTools()
    assertEquals(com.example.ui.util.FavoritesStore.DEFAULT_PINNED_TOOLS, store2.pinnedTools.value)
  }

  @Test
  fun `page numbering stamps formatted page labels across all pages`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "page_num_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "report.pdf")
    PDDocument().use { doc ->
      doc.addPage(PDPage())
      doc.addPage(PDPage())
      doc.save(sourcePdf)
    }

    val numbered = PdfEngine.addPageNumbersToPdf(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      options = com.example.data.pdf.PageNumberOptions(
        formatPattern = "Page {P} of {N}",
        position = com.example.data.pdf.PageNumberPosition.FOOTER_CENTER,
        startPageNumber = 1
      ),
      outputName = "Report_Numbered.pdf"
    )
    assertTrue(numbered.exists())
    val text = PDDocument.load(numbered).use { doc ->
      assertEquals(2, doc.numberOfPages)
      PDFTextStripper().getText(doc)
    }
    assertTrue("Page 1 label should be stamped", text.contains("Page 1 of 2"))
    assertTrue("Page 2 label should be stamped", text.contains("Page 2 of 2"))
  }

  @Test
  fun `page organizer reorders duplicates rotates appends and inserts blank lined and grid pages`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "organizer_test").apply { mkdirs() }
    val pdfA = File(tempDir, "doc_a.pdf")
    val pdfB = File(tempDir, "doc_b.pdf")

    PDDocument().use { doc ->
      val p0 = PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(500f, 700f))
      val p1 = PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(500f, 700f))
      doc.addPage(p0)
      doc.addPage(p1)
      com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, p0).use { cs ->
        cs.beginText()
        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 14f)
        cs.newLineAtOffset(40f, 620f)
        cs.showText("DOC_A_PAGE_ONE")
        cs.endText()
      }
      com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, p1).use { cs ->
        cs.beginText()
        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 14f)
        cs.newLineAtOffset(40f, 620f)
        cs.showText("DOC_A_PAGE_TWO")
        cs.endText()
      }
      doc.save(pdfA)
    }

    PDDocument().use { doc ->
      val p0 = PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(500f, 700f))
      doc.addPage(p0)
      com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, p0).use { cs ->
        cs.beginText()
        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 14f)
        cs.newLineAtOffset(40f, 620f)
        cs.showText("DOC_B_APPENDED")
        cs.endText()
      }
      doc.save(pdfB)
    }

    val items = listOf(
      com.example.data.pdf.OrganizerPageItem(
        sourceFile = pdfA,
        sourcePageIndex = 1,
        rotationDegrees = 0
      ),
      com.example.data.pdf.OrganizerPageItem(
        sourceFile = pdfA,
        sourcePageIndex = 0,
        rotationDegrees = 0
      ),
      // Duplicate of Doc A page 0 with independent 90° rotation
      com.example.data.pdf.OrganizerPageItem(
        sourceFile = pdfA,
        sourcePageIndex = 0,
        rotationDegrees = 90
      ),
      com.example.data.pdf.OrganizerPageItem(
        isBlankPage = true,
        blankStyle = com.example.data.pdf.BlankPageStyle.BLANK
      ),
      com.example.data.pdf.OrganizerPageItem(
        isBlankPage = true,
        blankStyle = com.example.data.pdf.BlankPageStyle.LINED
      ),
      com.example.data.pdf.OrganizerPageItem(
        isBlankPage = true,
        blankStyle = com.example.data.pdf.BlankPageStyle.GRID
      ),
      com.example.data.pdf.OrganizerPageItem(
        sourceFile = pdfB,
        sourcePageIndex = 0,
        rotationDegrees = 180
      )
    )

    val organized = PdfEngine.organizePages(
      context = context,
      items = items,
      outputFileName = "Organized_Studio.pdf"
    )
    assertTrue("Organized PDF should exist", organized.exists())

    PDDocument.load(organized).use { doc ->
      assertEquals(7, doc.numberOfPages)
      assertEquals(0, doc.getPage(0).rotation)
      assertEquals(0, doc.getPage(1).rotation)
      assertEquals(90, doc.getPage(2).rotation)
      assertEquals(180, doc.getPage(6).rotation)

      // Inserted blank/lined/grid pages should match the reference page dimensions (500x700)
      for (blankIdx in 3..5) {
        val box = doc.getPage(blankIdx).mediaBox
        assertEquals(500f, box.width, 1.0f)
        assertEquals(700f, box.height, 1.0f)
      }

      // Verify LINED and GRID pages have non-empty vector content streams
      assertTrue("LINED page should contain drawing commands", doc.getPage(4).hasContents())
      assertTrue("GRID page should contain drawing commands", doc.getPage(5).hasContents())

      val stripper = PDFTextStripper()
      stripper.startPage = 1
      stripper.endPage = 1
      val p1Text = stripper.getText(doc)
      assertTrue("Page 1 got: '$p1Text'", p1Text.contains("DOC_A_PAGE_TWO"))

      stripper.startPage = 2
      stripper.endPage = 2
      val p2Text = stripper.getText(doc)
      assertTrue("Page 2 got: '$p2Text'", p2Text.contains("DOC_A_PAGE_ONE"))

      stripper.startPage = 3
      stripper.endPage = 3
      // 90-degree rotated text may be extracted vertically line-by-line by PDFTextStripper
      val p3Text = stripper.getText(doc).replace(Regex("\\s+"), "")
      assertTrue("Page 3 normalized got: '$p3Text'", p3Text.contains("DOC_A_PAGE_ONE"))

      stripper.startPage = 7
      stripper.endPage = 7
      val p7Text = stripper.getText(doc)
      assertTrue("Page 7 got: '$p7Text'", p7Text.contains("DOC_B_APPENDED"))
    }
  }

  @Test
  fun `library organization store persists folders tags bulk assignments and syncs rename and delete`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store1 = com.example.ui.util.LibraryOrganizationStore.createForTest(context)
    store1.clearAllForTest()

    // Starter tags should be pre-populated
    assertEquals(4, store1.tags.value.size)

    // Create, prevent duplicate (case-insensitive), rename, and verify folder CRUD
    val contracts = store1.createFolder("Contracts", 0xFF10B981L)
    assertTrue(contracts != null)
    assertNull(store1.createFolder("contracts", 0xFF3B82F6L))
    assertTrue(store1.renameFolder(contracts!!.id, "Signed Contracts", 0xFF3B82F6L))
    assertEquals("Signed Contracts", store1.folders.value.first().name)
    assertEquals(0xFF3B82F6L, store1.folders.value.first().colorHex)

    val taxes = store1.createFolder("Taxes", 0xFFF59E0BL)!!

    // Create tag and prevent case-insensitive duplicate
    val urgentTag = store1.createTag("Urgent", 0xFFEF4444L)
    assertTrue(urgentTag != null)
    assertNull(store1.createTag("URGENT", 0xFF10B981L))

    val fileA = "/tmp/lib/lease_2026.pdf"
    val fileB = "/tmp/lib/invoice_101.pdf"
    val fileC = "/tmp/lib/tax_return.pdf"

    // Assign single & bulk folders and tags
    store1.assignFileToFolder(fileA, contracts.id)
    store1.assignFilesToFolder(listOf(fileB, fileC), taxes.id)
    assertTrue(store1.toggleTagForFile(fileA, urgentTag!!.id))
    store1.addTagToFiles(listOf(fileB, fileC), urgentTag.id)

    // Rename sync keeps folder and tag associations on the new path
    val fileARenamed = "/tmp/lib/lease_2026_final.pdf"
    store1.onFileRenamed(fileA, fileARenamed)
    assertNull(store1.fileFolderMap.value[fileA])
    assertEquals(contracts.id, store1.fileFolderMap.value[fileARenamed])
    assertTrue(store1.fileTagsMap.value[fileARenamed].orEmpty().contains(urgentTag.id))

    // Delete sync removes orphaned mappings
    store1.onFileDeleted(fileB)
    assertNull(store1.fileFolderMap.value[fileB])
    assertNull(store1.fileTagsMap.value[fileB])

    // Verify persistence across a fresh store instance
    val store2 = com.example.ui.util.LibraryOrganizationStore.createForTest(context)
    assertEquals(2, store2.folders.value.size)
    assertEquals(5, store2.tags.value.size)
    assertEquals(contracts.id, store2.fileFolderMap.value[fileARenamed])
    assertEquals(taxes.id, store2.fileFolderMap.value[fileC])
    assertTrue(store2.fileTagsMap.value[fileARenamed].orEmpty().contains(urgentTag.id))

    // Deleting a folder/tag cleans up mappings while preserving other assignments
    store2.deleteFolder(taxes.id)
    assertNull(store2.fileFolderMap.value[fileC])
    assertEquals(contracts.id, store2.fileFolderMap.value[fileARenamed])

    store2.deleteTag(urgentTag.id)
    assertTrue(store2.fileTagsMap.value[fileARenamed].isNullOrEmpty())
    assertTrue(store2.fileTagsMap.value[fileC].isNullOrEmpty())

    store2.clearAllForTest()
  }

  @Test
  fun `markup studio applies pen dot highlighter arrow box and ellipse on normal and rotated pages`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "markup_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "clean_canvas.pdf")

    PDDocument().use { doc ->
      doc.addPage(PDPage())
      doc.addPage(PDPage().apply { rotation = 90 })
      doc.save(sourcePdf)
    }

    val strokes = listOf(
      // Single-point pen dot
      com.example.data.pdf.MarkupStroke(
        pageIndex = 0,
        tool = com.example.data.pdf.MarkupTool.PEN,
        points = listOf(0.15f to 0.15f),
        colorRgb = intArrayOf(15, 23, 42),
        strokeWidthPt = 4f,
        opacity = 1f
      ),
      // Multi-point freehand pen curve
      com.example.data.pdf.MarkupStroke(
        pageIndex = 0,
        tool = com.example.data.pdf.MarkupTool.PEN,
        points = listOf(0.10f to 0.25f, 0.25f to 0.30f, 0.40f to 0.22f),
        colorRgb = intArrayOf(239, 68, 68),
        strokeWidthPt = 3f,
        opacity = 1f
      ),
      // Translucent highlighter
      com.example.data.pdf.MarkupStroke(
        pageIndex = 0,
        tool = com.example.data.pdf.MarkupTool.HIGHLIGHTER,
        points = listOf(0.10f to 0.45f, 0.70f to 0.45f),
        colorRgb = intArrayOf(250, 204, 21),
        strokeWidthPt = 16f,
        opacity = 0.35f
      ),
      // Directional arrow
      com.example.data.pdf.MarkupStroke(
        pageIndex = 0,
        tool = com.example.data.pdf.MarkupTool.ARROW,
        points = listOf(0.20f to 0.60f, 0.75f to 0.72f),
        colorRgb = intArrayOf(37, 99, 235),
        strokeWidthPt = 3.5f,
        opacity = 1f
      ),
      // Box on 90-degree rotated page
      com.example.data.pdf.MarkupStroke(
        pageIndex = 1,
        tool = com.example.data.pdf.MarkupTool.BOX,
        points = listOf(0.15f to 0.20f, 0.55f to 0.50f),
        colorRgb = intArrayOf(16, 185, 129),
        strokeWidthPt = 3f,
        opacity = 1f
      ),
      // Ellipse on 90-degree rotated page
      com.example.data.pdf.MarkupStroke(
        pageIndex = 1,
        tool = com.example.data.pdf.MarkupTool.ELLIPSE,
        points = listOf(0.40f to 0.55f, 0.85f to 0.85f),
        colorRgb = intArrayOf(124, 58, 237),
        strokeWidthPt = 3f,
        opacity = 1f
      )
    )

    val outputPdf = PdfEngine.applyMarkups(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      strokes = strokes,
      outputFileName = "Marked_Up.pdf"
    )

    assertTrue("Marked PDF should exist", outputPdf.exists())
    assertTrue("Marked PDF should be larger than blank source PDF", outputPdf.length() > sourcePdf.length())

    PDDocument.load(outputPdf).use { doc ->
      assertEquals(2, doc.numberOfPages)
      assertEquals(90, doc.getPage(1).rotation)
      assertTrue("Page 0 must contain markup content stream", doc.getPage(0).hasContents())
      assertTrue("Rotated page 1 must contain markup content stream", doc.getPage(1).hasContents())
    }
  }

  @Test
  fun `reader progress store persists dual page mode and clamps auto scroll speed presets`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = com.example.ui.util.ReaderProgressStore.getInstance(context)

    store.setDualPageMode(false)
    assertFalse(store.isDualPageMode())
    store.setDualPageMode(true)
    assertTrue(store.isDualPageMode())
    store.setDualPageMode(false)

    store.setAutoScrollSpeedIndex(0)
    assertEquals(0, store.getAutoScrollSpeedIndex())
    store.setAutoScrollSpeedIndex(2)
    assertEquals(2, store.getAutoScrollSpeedIndex())
    store.setAutoScrollSpeedIndex(99)
    assertEquals(2, store.getAutoScrollSpeedIndex())
    store.setAutoScrollSpeedIndex(-5)
    assertEquals(0, store.getAutoScrollSpeedIndex())
    store.setAutoScrollSpeedIndex(1)
    assertEquals(1, store.getAutoScrollSpeedIndex())
  }

  @Test
  fun `encryptPdf uses 128-bit AES with owner restrictions and failed decrypt preserves existing output file`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "aes_security_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "secret_doc.pdf")
    PDDocument().use { doc ->
      doc.addPage(PDPage())
      doc.save(sourcePdf)
    }

    val encrypted = PdfEngine.encryptPdf(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      userPassword = "user123",
      ownerPassword = "owner456",
      outputFileName = "Encrypted_AES_Test.pdf"
    )
    assertTrue(encrypted.exists())

    // Verify AES-128 encryption (PDF encryption version >= 4) & restricted user permissions
    PDDocument.load(encrypted, "user123").use { doc ->
      assertTrue("Expected encrypted document", doc.isEncrypted)
      assertTrue("Expected AES-128 (version >= 4), got ${doc.encryption.version}", doc.encryption.version >= 4)
      assertFalse("User password should not have modify permission when owner password differs", doc.currentAccessPermission.canModify())
    }

    // Create a pre-existing file at the target decrypt output path
    val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
    val preExistingOutput = File(exportDir, "DoNotDestroy_Target.pdf")
    preExistingOutput.writeText("ORIGINAL_SAFE_CONTENT")

    // Attempting to decrypt with the wrong password must throw AND NOT delete/overwrite preExistingOutput
    var threw = false
    try {
      PdfEngine.decryptPdf(
        context = context,
        sourceUri = Uri.fromFile(encrypted),
        password = "wrong_password",
        outputFileName = "DoNotDestroy_Target.pdf"
      )
    } catch (_: Exception) {
      threw = true
    }
    assertTrue("Wrong password must throw", threw)
    assertTrue("Pre-existing file must survive failed decrypt", preExistingOutput.exists())
    assertEquals("ORIGINAL_SAFE_CONTENT", preExistingOutput.readText())
  }

  @Test
  fun `atomic in-place metadata overwrite succeeds without corrupting pdf`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
    val inPlacePdf = File(exportDir, "InPlace_Atomic_Test.pdf")
    PDDocument().use { doc ->
      doc.addPage(PDPage())
      doc.documentInformation.title = "Old Title"
      doc.save(inPlacePdf)
    }

    val existingMeta = PdfEngine.extractMetadata(inPlacePdf)
    val updated = PdfEngine.updatePdfMetadata(
      context = context,
      sourceUri = Uri.fromFile(inPlacePdf),
      metadata = existingMeta.copy(title = "Updated Atomic Title", author = "PDFCraft QA"),
      outputFileName = "InPlace_Atomic_Test.pdf"
    )

    assertEquals(inPlacePdf.canonicalPath, updated.canonicalPath)
    assertTrue("In-place overwritten PDF must exist and be non-empty", updated.exists() && updated.length() > 100)
    PDDocument.load(updated).use { doc ->
      assertEquals(1, doc.numberOfPages)
      assertEquals("Updated Atomic Title", doc.documentInformation.title)
      assertEquals("PDFCraft QA", doc.documentInformation.author)
    }
  }

  @Test
  fun `applyRedactions strips interactive AcroForm fields while preserving unredacted pages`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "redact_acroform_test").apply { mkdirs() }
    val sourcePdf = File(tempDir, "with_acroform.pdf")

    PDDocument().use { doc ->
      val p0 = PDPage()
      val p1 = PDPage()
      doc.addPage(p0)
      doc.addPage(p1)

      com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, p0).use { cs ->
        cs.beginText()
        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 14f)
        cs.newLineAtOffset(50f, 700f)
        cs.showText("CONFIDENTIAL_PAGE_ONE")
        cs.endText()
      }
      com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, p1).use { cs ->
        cs.beginText()
        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 14f)
        cs.newLineAtOffset(50f, 700f)
        cs.showText("KEEP_PAGE_TWO_TEXT")
        cs.endText()
      }

      val acroForm = com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm(doc)
      val field = com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField(acroForm).apply {
        partialName = "ssn_field"
      }
      acroForm.fields = listOf(field)
      doc.documentCatalog.acroForm = acroForm
      doc.save(sourcePdf)
    }

    val redacted = PdfEngine.applyRedactions(
      context = context,
      sourceUri = Uri.fromFile(sourcePdf),
      boxes = listOf(
        com.example.data.pdf.PdfRedactionBox(
          pageIndex = 0,
          left = 0.05f,
          top = 0.05f,
          right = 0.65f,
          bottom = 0.25f
        )
      ),
      outputFileName = "Redacted_Clean.pdf"
    )

    PDDocument.load(redacted).use { doc ->
      assertEquals(2, doc.numberOfPages)
      assertNull("AcroForm must be stripped from redacted output", doc.documentCatalog.acroForm)
      val stripper = PDFTextStripper()
      stripper.startPage = 1
      stripper.endPage = 1
      assertFalse("Page 1 text must be flattened", stripper.getText(doc).contains("CONFIDENTIAL_PAGE_ONE"))
      stripper.startPage = 2
      stripper.endPage = 2
      assertTrue("Page 2 text must remain intact", stripper.getText(doc).contains("KEEP_PAGE_TWO_TEXT"))
    }
  }

  @Test
  fun `extractDocumentOutline terminates cleanly on cyclic outline references`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val tempDir = File(context.cacheDir, "cyclic_outline_test").apply { mkdirs() }
    val cyclicPdf = File(tempDir, "cyclic_outline.pdf")

    PDDocument().use { doc ->
      val p0 = PDPage()
      doc.addPage(p0)
      val outline = PDDocumentOutline()
      val item1 = PDOutlineItem().apply {
        title = "Chapter 1"
        destination = PDPageFitWidthDestination().apply { page = p0 }
      }
      outline.addLast(item1)
      // Introduce self-cycle on Next sibling
      item1.cosObject.setItem(com.tom_roush.pdfbox.cos.COSName.NEXT, item1.cosObject)
      doc.documentCatalog.documentOutline = outline
      doc.save(cyclicPdf)
    }

    val entries = PdfEngine.extractDocumentOutline(cyclicPdf)
    assertEquals(1, entries.size)
    assertEquals("Chapter 1", entries.first().title)
  }

  @Test
  fun `toWinAnsiSafeText preserves WinAnsi characters and transliterates extended Latin safely`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    PDFBoxResourceLoader.init(context)

    val font = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA
    val result = PdfEngine.toWinAnsiSafeText("Café €100 — Łukasz Đorđe\r\nLine\t2", font)
    assertTrue("Should keep accented é: $result", result.contains("Café"))
    assertTrue("Should keep Euro sign: $result", result.contains("€100"))
    assertTrue("Should transliterate Ł: $result", result.contains("Lukasz"))
    assertTrue("Should transliterate Đ/đ: $result", result.contains("Dorde"))
    assertFalse("Should not contain raw carriage returns", result.contains("\r"))
    // Must encode cleanly with Type1 Helvetica without throwing IllegalArgumentException
    val encoded = font.encode(result)
    assertTrue(encoded.isNotEmpty())
  }

  @Test
  fun `favorites and reader progress stores sync cleanly on rename and delete`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val favStore = com.example.ui.util.FavoritesStore.getInstance(context)
    val progressStore = ReaderProgressStore.getInstance(context)

    val oldPath = "/tmp/sync_test/report_v1.pdf"
    val newPath = "/tmp/sync_test/report_final.pdf"

    favStore.removeFavoriteFile(oldPath)
    favStore.removeFavoriteFile(newPath)
    progressStore.onFileDeleted(oldPath)
    progressStore.onFileDeleted(newPath)

    favStore.toggleFavoriteFile(oldPath)
    progressStore.saveLastPageIndex(oldPath, 4)
    progressStore.toggleBookmark(oldPath, 2)

    assertTrue(favStore.isFavoriteFile(oldPath))
    assertEquals(4, progressStore.getLastPageIndex(oldPath))
    assertTrue(progressStore.getBookmarks(oldPath).contains(2))

    // Rename sync
    favStore.onFileRenamed(oldPath, newPath)
    progressStore.onFileRenamed(oldPath, newPath)

    assertFalse(favStore.isFavoriteFile(oldPath))
    assertTrue(favStore.isFavoriteFile(newPath))
    assertEquals(0, progressStore.getLastPageIndex(oldPath))
    assertEquals(4, progressStore.getLastPageIndex(newPath))
    assertTrue(progressStore.getBookmarks(newPath).contains(2))

    // Delete sync
    favStore.removeFavoriteFile(newPath)
    progressStore.onFileDeleted(newPath)

    assertFalse(favStore.isFavoriteFile(newPath))
    assertEquals(0, progressStore.getLastPageIndex(newPath))
    assertTrue(progressStore.getBookmarks(newPath).isEmpty())
  }

  @Test
  fun `MainViewModel init completes safely without property initialization race`() = runBlocking {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    try {
      val vm = com.example.ui.MainViewModel(app)
      // Allow Dispatchers.IO startup coroutines (updateTempFilesSize, refreshSavedSignaturesAsync) to settle
      kotlinx.coroutines.delay(250)
      assertTrue("savedSignatureFiles StateFlow must be initialized", vm.savedSignatureFiles.value.size >= 0)
      assertTrue("tempFilesSize StateFlow must be initialized", vm.tempFilesSize.value.isNotEmpty())
    } finally {
      SatisfactionManager.resetForTest()
    }
  }
}

