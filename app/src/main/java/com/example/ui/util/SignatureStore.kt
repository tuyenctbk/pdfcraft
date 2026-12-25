package com.example.ui.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

/**
 * Lightweight local file store for reusable transparent PNG signatures in app-private storage.
 */
class SignatureStore private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: SignatureStore? = null
        private const val DIR_NAME = "saved_signatures"
        private const val MAX_SAVED_SIGNATURES = 10

        fun getInstance(context: Context): SignatureStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SignatureStore(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private fun signaturesDir(): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    fun listSavedSignatures(): List<File> {
        val dir = signaturesDir()
        return dir.listFiles { file ->
            file.isFile && file.extension.equals("png", ignoreCase = true)
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun saveSignature(bitmap: Bitmap): File? {
        return try {
            val dir = signaturesDir()
            val suffix = java.util.UUID.randomUUID().toString().take(8)
            val outFile = File(dir, "sig_${System.currentTimeMillis()}_$suffix.png")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            val all = listSavedSignatures()
            if (all.size > MAX_SAVED_SIGNATURES) {
                all.drop(MAX_SAVED_SIGNATURES).forEach { old ->
                    try { old.delete() } catch (_: Exception) {}
                }
            }
            outFile
        } catch (_: Exception) {
            null
        }
    }

    fun loadSignatureBitmap(file: File, maxDimension: Int = 1200): Bitmap? {
        return try {
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            val safeMax = maxDimension.coerceAtLeast(128)
            while (bounds.outWidth / sampleSize > safeMax || bounds.outHeight / sampleSize > safeMax) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    fun deleteSignature(file: File): Boolean {
        return try {
            file.exists() && file.delete()
        } catch (_: Exception) {
            false
        }
    }
}
