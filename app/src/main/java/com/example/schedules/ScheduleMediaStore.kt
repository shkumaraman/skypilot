package com.example.schedules

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object ScheduleMediaStore {
    const val SCHEDULES_DIR_NAME = "schedules"

    fun schedulesDir(context: Context): File {
        val dir = File(context.filesDir, SCHEDULES_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Immediately copies a user-picked gallery URI into app-private filesDir/schedules/
     * and returns the stored filename (not a transient gallery URI).
     */
    suspend fun copyImageToInternalStorage(context: Context, sourceUri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val mimeType = resolver.getType(sourceUri) ?: "image/jpeg"
                val ext = MimeTypeMap.getSingleton()
                    .getExtensionFromMimeType(mimeType)
                    ?.lowercase()
                    ?.takeIf { it.isNotBlank() }
                    ?: "jpg"
                val fileName = "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$ext"
                val destFile = File(schedulesDir(context), fileName)

                val input = resolver.openInputStream(sourceUri)
                    ?: error("Could not read selected image.")
                input.use { inStream ->
                    FileOutputStream(destFile).use { outStream ->
                        inStream.copyTo(outStream)
                    }
                }
                if (!destFile.exists() || destFile.length() == 0L) {
                    destFile.delete()
                    error("Saved image file is empty.")
                }
                fileName
            }
        }

    fun resolveImageFile(context: Context, storedNameOrPath: String): File {
        val raw = File(storedNameOrPath)
        val fileName = raw.name
        return File(schedulesDir(context), fileName)
    }

    fun fileExists(context: Context, storedNameOrPath: String): Boolean {
        if (storedNameOrPath.isBlank()) return false
        return resolveImageFile(context, storedNameOrPath).isFile
    }

    fun createContentUri(context: Context, storedNameOrPath: String): Uri? {
        val file = resolveImageFile(context, storedNameOrPath)
        if (!file.isFile) return null
        val authority = "${context.packageName}.fileprovider"
        return runCatching {
            FileProvider.getUriForFile(context, authority, file)
        }.getOrNull()
    }

    /**
     * Just-in-time clipboard URI copy invoked ONLY when an IMAGE item's turn arrives.
     * Optionally grants temporary read permission to [targetPackage] if provided.
     */
    fun copyImageUriToClipboard(
        context: Context,
        storedNameOrPath: String,
        targetPackage: String = ""
    ): Uri? {
        val uri = createContentUri(context, storedNameOrPath) ?: return null
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
        if (targetPackage.isNotBlank()) {
            runCatching {
                context.grantUriPermission(
                    targetPackage,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        val clip = ClipData.newUri(context.contentResolver, "SkyPilot Scheduled Image", uri)
        clipboard.setPrimaryClip(clip)
        return uri
    }

    fun deleteFileQuietly(context: Context, storedNameOrPath: String) {
        if (storedNameOrPath.isBlank()) return
        runCatching {
            val file = resolveImageFile(context, storedNameOrPath)
            if (file.exists()) file.delete()
        }
    }

    fun deleteFilesQuietly(context: Context, fileNames: Collection<String>) {
        fileNames.forEach { deleteFileQuietly(context, it) }
    }

    suspend fun loadThumbnail(
        context: Context,
        storedNameOrPath: String,
        targetSizePx: Int = 160
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val file = resolveImageFile(context, storedNameOrPath)
            if (!file.isFile) return@runCatching null
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
            var sampleSize = 1
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            while (maxDim / sampleSize > targetSizePx * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        }.getOrNull()
    }
}
